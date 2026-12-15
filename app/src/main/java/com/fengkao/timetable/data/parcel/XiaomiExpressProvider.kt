package com.fengkao.timetable.data.parcel

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 本地加密保存的小米智能助理登录会话凭据（经 ParcelStore -> Crypto.kt AES-GCM 加密）。
 */
@Serializable
data class XiaomiSessionCredential(
    val userId: String,
    val cUserId: String = "",
    val serviceToken: String,
    val passToken: String = "",
    val ssecurity: String = "",
    val deviceId: String = generateLocalPseudoDeviceId(),
    val nickname: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun maskedDisplayName(): String {
        if (nickname.isNotBlank()) return nickname
        if (userId.length <= 4) return "小米账号 $userId"
        return "小米ID ${userId.take(3)}***${userId.takeLast(2)}"
    }

    companion object {
        fun generateLocalPseudoDeviceId(): String =
            "wb_" + UUID.randomUUID().toString().replace("-", "").take(16)
    }
}

/**
 * 小米账号扫码登录初始化会话。
 */
data class XiaomiQrLoginTicket(
    val qrUrl: String,
    val pollingUrl: String,
    val qrImageBytes: ByteArray? = null,
    val timeoutSeconds: Int = 180,
    val loginUrl: String = qrUrl,
)

/**
 * 小米扫码轮询状态。
 */
sealed interface XiaomiQrPollState {
    data object Waiting : XiaomiQrPollState
    data class Authorized(
        val account: ParcelAccount,
    ) : XiaomiQrPollState
    data class Expired(val message: String = "二维码已过期，请点击刷新") : XiaomiQrPollState
    data object Failure : XiaomiQrPollState
}

/**
 * 单条物流轨迹节点。
 */
@Serializable
data class ParcelTraceNode(
    val timeText: String,
    val description: String,
)

/**
 * 小米智能助理全网快递同步器（Phase 2）。
 *
 * 架构与合规保证：
 * - 100% 本地直连小米官方 Passport 与智能助理接口，不经过任何自建或第三方中转服务器；
 * - 所有 Token 与收件手机号全部经 `ParcelStore`（底层 `Crypto.kt` AES-GCM）加密存储于设备本地；
 * - 输出标准 `ParcelRecord(sources = setOf(ParcelSource.XIAOMI))`，由 `ParcelMerger` 与通知源自动去重融合。
 */
class XiaomiExpressProvider(
    private val store: ParcelStore,
    private val appContext: Context? = null,
    private val passportBase: String = DEFAULT_PASSPORT_BASE,
    private val assistantBase: String = DEFAULT_EXPRESS_API_BASE,
    private val stsBase: String = DEFAULT_STS_BASE,
    private val sid: String = DEFAULT_SID,
    private val client: OkHttpClient? = null,
    private val longPollClient: OkHttpClient? = null,
    private val nowProvider: () -> Long = System::currentTimeMillis,
) : ParcelSyncProvider {

    private val httpClient: OkHttpClient by lazy { client ?: defaultShortClient() }
    private val longPollHttpClient: OkHttpClient by lazy { longPollClient ?: defaultLongPollClient() }

    override val source: ParcelSource = ParcelSource.XIAOMI
    override val displayName: String = "小米智能助理"

    override suspend fun isConfigured(): Boolean {
        val account = currentAccount() ?: return false
        if (!account.enabled || account.sessionExpired) return false
        val cred = loadSessionCredential() ?: return false
        return cred.serviceToken.isNotBlank() && cred.userId.isNotBlank()
    }

    suspend fun currentAccount(): ParcelAccount? =
        store.accounts().firstOrNull { it.id == ACCOUNT_ID && it.source == ParcelSource.XIAOMI }

    suspend fun loadSessionCredential(): XiaomiSessionCredential? {
        val raw = store.loadCredential(ACCOUNT_ID) ?: return null
        return runCatching { json.decodeFromString(XiaomiSessionCredential.serializer(), raw) }.getOrNull()
    }

    // ---------------------------------------------------------------- 1. 扫码登录与本机网页登录

    /**
     * 向小米官方统一认证请求扫码登录票据与轮询地址。
     */
    suspend fun startQrLogin(): Result<XiaomiQrLoginTicket> = withContext(Dispatchers.IO) {
        runCatching {
            val callbackUrl = "$stsBase/sts"
            val encodedCallback = URLEncoder.encode(callbackUrl, "UTF-8")
            val encodedQs = URLEncoder.encode("?_json=true&sid=$sid", "UTF-8")
            val ts = System.currentTimeMillis()
            val url = "$passportBase/longPolling/loginUrl" +
                "?_group=DEFAULT&_qrsize=240&qs=$encodedQs&bizDeviceType=" +
                "&callback=$encodedCallback&_hasLogo=false&sid=$sid&_locale=zh_CN&_dc=$ts"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .get()
                .build()

            val bodyText = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("获取小米登录二维码失败（HTTP ${resp.code}）")
                }
                resp.body?.string().orEmpty()
            }

            val root = JSONObject(stripSecurityPrefix(bodyText))
            val code = root.optInt("code", -1)
            if (code != 0) {
                val desc = root.optString("desc").ifBlank { "二维码初始化失败（code=$code）" }
                throw IOException(desc)
            }

            val qrUrl = root.optString("qr").takeIf { it.isNotBlank() }
                ?: throw IOException("未返回有效二维码地址")
            val scanLoginUrl = root.optString("loginUrl").ifBlank { qrUrl }
            val lpUrl = root.optString("lp")
                .ifBlank { root.optString("loginUrl") }
                .takeIf { it.isNotBlank() }
                ?: throw IOException("未返回扫码状态轮询地址")
            val timeoutSec = root.optInt("timeout", 180).coerceIn(30, 600)

            // 尝试预取官方二维码图片字节；即便失败，UI 层也可直接用 ZXing 对 loginUrl 本地编码渲染
            val qrBytes = runCatching {
                val imgReq = Request.Builder().url(qrUrl).header("User-Agent", USER_AGENT).get().build()
                httpClient.newCall(imgReq).execute().use { r ->
                    if (r.isSuccessful) r.body?.bytes() else null
                }
            }.getOrNull()

            XiaomiQrLoginTicket(
                qrUrl = qrUrl,
                pollingUrl = lpUrl,
                qrImageBytes = qrBytes,
                timeoutSeconds = timeoutSec,
                loginUrl = scanLoginUrl,
            )
        }
    }

    /**
     * 轮询一次扫码结果：
     * - 长轮询自然超时返回 [XiaomiQrPollState.Waiting]；
     * - 扫码确认后自动校验 STS 回调提取 `serviceToken` 并加密落盘。
     */
    suspend fun pollQrLogin(ticket: XiaomiQrLoginTicket): XiaomiQrPollState =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(ticket.pollingUrl)
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()

                val bodyText = longPollHttpClient.newCall(request).execute().use { resp ->
                    if (resp.code == 408 || resp.code == 504) {
                        return@withContext XiaomiQrPollState.Waiting
                    }
                    if (!resp.isSuccessful) {
                        return@withContext XiaomiQrPollState.Failure
                    }
                    resp.body?.string().orEmpty()
                }
                if (bodyText.isBlank()) return@withContext XiaomiQrPollState.Waiting

                val jsonObj = JSONObject(stripSecurityPrefix(bodyText))
                when (val code = jsonObj.optInt("code", -1)) {
                    0 -> completeStsCallbackAndPersist(jsonObj)
                    70016, 70002, 70008 -> XiaomiQrPollState.Expired(
                        jsonObj.optString("desc").ifBlank { "二维码已失效，请点击刷新重试" }
                    )
                    70014, 70015 -> XiaomiQrPollState.Waiting
                    else -> {
                        val statusStr = jsonObj.optString("status").lowercase()
                        if (statusStr.contains("wait") || statusStr.contains("scan")) {
                            XiaomiQrPollState.Waiting
                        } else if (statusStr.contains("expire") || statusStr.contains("timeout")) {
                            XiaomiQrPollState.Expired()
                        } else {
                            XiaomiQrPollState.Failure
                        }
                    }
                }
            } catch (_: SocketTimeoutException) {
                XiaomiQrPollState.Waiting
            } catch (_: IOException) {
                XiaomiQrPollState.Failure
            } catch (_: Exception) {
                XiaomiQrPollState.Failure
            }
        }

    /**
     * 支持单手机本机 WebView 完成小米官方认证后直接导入 Cookie 会话并加密落盘。
     */
    suspend fun saveSessionFromWebCookies(
        rawCookies: String,
    ): Result<ParcelAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val cookieMap = parseCookieHeaderMap(rawCookies)
            val serviceToken = cookieMap["serviceToken"]
                ?: cookieMap["${sid}_serviceToken"]
                ?: cookieMap["assistant_serviceToken"]
                ?: throw IOException("尚未检测到有效 serviceToken，请先完成小米账号登录")
            val userId = cookieMap["userId"]
                ?: cookieMap["cUserId"]
                ?: throw IOException("未识别到小米账号 ID，请重试")
            val cUserId = cookieMap["cUserId"]?.takeIf { it.isNotBlank() } ?: userId
            val passToken = cookieMap["passToken"].orEmpty()
            val deviceId = cookieMap["deviceId"]?.takeIf { it.isNotBlank() }
                ?: XiaomiSessionCredential.generateLocalPseudoDeviceId()

            val credential = XiaomiSessionCredential(
                userId = userId,
                cUserId = cUserId,
                serviceToken = serviceToken,
                passToken = passToken,
                deviceId = deviceId,
            )
            persistAuthorizedSession(credential)
        }
    }

    private suspend fun completeStsCallbackAndPersist(authJson: JSONObject): XiaomiQrPollState {
        val userId = authJson.optString("userId").takeIf { it.isNotBlank() }
            ?: return XiaomiQrPollState.Failure
        val cUserId = authJson.optString("cUserId")
        val passToken = authJson.optString("passToken")
        val ssecurity = authJson.optString("ssecurity")
        val nonce = authJson.optString("nonce")
        val nickname = authJson.optString("nickname")
        val rawLocation = authJson.optString("location").takeIf { it.isNotBlank() }
            ?: return XiaomiQrPollState.Failure

        val finalLocation = appendClientSignIfNeeded(rawLocation, nonce, ssecurity)
        val callbackCookies = LinkedHashMap<String, String>()

        val noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        var nextUrl: String? = finalLocation
        var hops = 0
        while (nextUrl != null && hops < 4) {
            hops++
            val req = Request.Builder()
                .url(nextUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            nextUrl = noRedirectClient.newCall(req).execute().use { resp ->
                val httpUrl = req.url
                resp.headers("Set-Cookie").forEach { header ->
                    Cookie.parse(httpUrl, header)?.let { c ->
                        if (c.value.isNotBlank()) callbackCookies[c.name] = c.value
                    }
                }
                val hasToken = !callbackCookies["serviceToken"].isNullOrBlank() ||
                    !callbackCookies["${sid}_serviceToken"].isNullOrBlank()
                if (hasToken) {
                    // STS 已下发有效 serviceToken，无需继续跟随可能返回 404 的默认根路径落地页
                    null
                } else if (resp.code in 301..308) {
                    resp.header("Location")?.let { loc -> httpUrl.resolve(loc)?.toString() }
                } else {
                    if (resp.code >= 400) {
                        throw IOException("小米服务令牌换取失败（HTTP ${resp.code}）")
                    }
                    null
                }
            }
        }

        val serviceToken = callbackCookies["serviceToken"]
            ?: callbackCookies["${sid}_serviceToken"]
            ?: authJson.optString("serviceToken").takeIf { it.isNotBlank() }
            ?: return XiaomiQrPollState.Failure

        val credential = XiaomiSessionCredential(
            userId = userId,
            cUserId = callbackCookies["cUserId"] ?: cUserId,
            serviceToken = serviceToken,
            passToken = passToken,
            ssecurity = ssecurity,
            nickname = nickname,
        )
        val savedAccount = persistAuthorizedSession(credential)
        return XiaomiQrPollState.Authorized(savedAccount)
    }

    private suspend fun persistAuthorizedSession(credential: XiaomiSessionCredential): ParcelAccount {
        val existingAccount = currentAccount()
        val existingPhones = existingAccount?.let(store::decryptAccountPhones).orEmpty()
        val mergedPhones = existingPhones
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()

        val account = ParcelAccount(
            id = ACCOUNT_ID,
            source = ParcelSource.XIAOMI,
            displayName = credential.maskedDisplayName(),
            enabled = true,
            sessionExpired = false,
            lastSyncAt = existingAccount?.lastSyncAt ?: 0L,
        )
        store.saveAccount(
            account = account,
            plainPhones = mergedPhones,
            credentialSecret = json.encodeToString(XiaomiSessionCredential.serializer(), credential),
        )
        return currentAccount() ?: account
    }

    suspend fun logout() {
        store.removeAccount(ACCOUNT_ID)
        store.setXiaomiBaselineDone(false)
    }

    // ---------------------------------------------------------------- 2. 多收件手机号查询与绑定管理

    /**
     * 读取本机加密保存的收件手机号列表（小米 CPA 快递接口按本地维护的 `phones` 列表配合 `/cpa/express/phone/bind` 同步）。
     */
    suspend fun refreshBoundPhones(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            loadSessionCredential() ?: throw IOException("请先登录小米账号")
            val currentAcc = currentAccount() ?: throw IOException("小米账号信息不存在")
            store.decryptAccountPhones(currentAcc)
        }
    }

    /**
     * 请求向新收件手机号发送绑定短信验证码（`POST https://verca.xpa.assistant.miui.com/cpa/express/phone/sendVerificationCode`）。
     */
    suspend fun sendBindPhoneCode(phone: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = normalizePhone(phone)
            val cred = loadSessionCredential() ?: throw IOException("请先登录小米账号")
            val eventSignal = JSONObject().put("info", JSONObject().put("phone", clean))
            postCpaWithAutoRelogin(
                path = PATH_SEND_VERIFICATION_CODE,
                eventSignal = eventSignal,
                initialCred = cred,
                fallbackError = "发送短信验证码失败",
            )
            Unit
        }
    }

    /**
     * 绑定收件手机号：
     * - 传入 `smsCode` 非空时，依次调用 `/cpa/express/phone/checkVerificationCode` 校验验证码与
     *   `/cpa/express/phone/bind`（`type=1`）完成小米云端手机号绑定；
     * - 传入 `smsCode` 为空时，支持直接记录已在小米系统负一屏验证过的关联手机号并加密保存。
     */
    suspend fun bindPhone(phone: String, smsCode: String = ""): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanPhone = normalizePhone(phone)
                val cred = loadSessionCredential() ?: throw IOException("请先登录小米账号")
                val acc = currentAccount() ?: throw IOException("小米账号未绑定")
                val updatedPhones = (store.decryptAccountPhones(acc) + cleanPhone).distinct()

                if (smsCode.isNotBlank()) {
                    val checkSignal = JSONObject().put(
                        "info",
                        JSONObject()
                            .put("phone", cleanPhone)
                            .put("verificationCode", smsCode.trim()),
                    )
                    postCpaWithAutoRelogin(
                        path = PATH_CHECK_VERIFICATION_CODE,
                        eventSignal = checkSignal,
                        initialCred = cred,
                        fallbackError = "短信验证码错误或已失效",
                    )

                    val latestCred = loadSessionCredential() ?: cred
                    val bindSignal = JSONObject()
                        .put("cardId", 3)
                        .put("serviceKey", "express")
                        .put(
                            "info",
                            JSONObject()
                                .put("type", 1)
                                .put("phone", cleanPhone)
                                .put("phoneList", JSONArray(updatedPhones)),
                        )
                    postCpaWithAutoRelogin(
                        path = PATH_BIND_PHONE,
                        eventSignal = bindSignal,
                        initialCred = latestCred,
                        fallbackError = "收件手机号云端绑定失败",
                    )
                }

                store.saveAccount(account = acc, plainPhones = updatedPhones)
                updatedPhones
            }
        }

    /**
     * 解绑指定收件手机号（调用 `/cpa/express/phone/bind` `type=2` 云端解绑 + 本地加密列表移除）。
     */
    suspend fun unbindPhone(phone: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPhone = phone.trim()
            val acc = currentAccount() ?: throw IOException("小米账号未绑定")
            val nextPhones = store.decryptAccountPhones(acc).filterNot { it == cleanPhone }
            val cred = loadSessionCredential()
            if (cred != null) {
                runCatching {
                    val unbindSignal = JSONObject()
                        .put("cardId", 3)
                        .put("serviceKey", "express")
                        .put(
                            "info",
                            JSONObject()
                                .put("type", 2)
                                .put("phone", cleanPhone)
                                .put("phoneList", JSONArray(nextPhones)),
                        )
                    postCpaEncrypted(
                        path = PATH_BIND_PHONE,
                        eventSignal = unbindSignal,
                        credential = cred,
                        fallbackError = "解绑失败",
                    )
                }
            }
            store.saveAccount(account = acc, plainPhones = nextPhones)
            nextPhones
        }
    }

    // ---------------------------------------------------------------- 3. 拉取全网快递与物流轨迹

    override suspend fun sync(): ProviderSyncResult = withContext(Dispatchers.IO) {
        val credential = loadSessionCredential()
            ?: return@withContext ProviderSyncResult.NeedLogin("尚未登录小米账号")
        val account = currentAccount()
            ?: return@withContext ProviderSyncResult.NeedLogin("尚未配置小米账号")

        val phones = store.decryptAccountPhones(account)
        if (phones.isEmpty()) {
            return@withContext ProviderSyncResult.Success(
                parcels = emptyList(),
                summary = "小米账号已连接，请先在「账号管理 → 收件手机号」添加手机号",
            )
        }
        try {
            val nowMillis = nowProvider()
            val maxActiveAgeMs = PARCEL_ACTIVE_WINDOW_MS
            val activeLocal = store.parcels().filter { it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp }
            val activeLocalTrackings = activeLocal.mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }.toHashSet()
            val activeLocalBareTails = activeLocal.filter { it.trackingNo == null }.mapNotNull { it.trackingTail }.toHashSet()

            val allRecords = fetchPackagesWithAutoRelogin(credential, phones)
            val filtered = allRecords.filter { rec ->
                val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                val tail = ParcelNormalizer.extractTrackingTail(normNo, rec.trackingTail)
                val isTrackedLocally = (normNo != null && normNo in activeLocalTrackings) ||
                    (normNo != null && tail != null && tail in activeLocalBareTails)
                if (rec.status == ParcelStatus.PICKED_UP) {
                    return@filter isTrackedLocally
                }
                // 超过 45 天未更新且本地未在追踪的陈旧运单，不作为活跃在途单灌入
                val isStale = rec.updatedAt > 0L && (nowMillis - rec.updatedAt) > maxActiveAgeMs
                !isStale || isTrackedLocally
            }
            store.saveAccount(
                account = account.copy(
                    sessionExpired = false,
                    lastSyncAt = System.currentTimeMillis(),
                )
            )
            val activeCount = filtered.count { it.status != ParcelStatus.PICKED_UP }
            val transitionedCount = filtered.size - activeCount
            val summary = when {
                filtered.isEmpty() -> "小米智能助理同步完成（当前无在途或待取包裹）"
                transitionedCount > 0 -> "小米智能助理同步成功（在途/待取 $activeCount 笔，更新签收 $transitionedCount 笔）"
                else -> "小米智能助理同步成功（共 $activeCount 笔在途/待取包裹）"
            }
            ProviderSyncResult.Success(
                parcels = filtered,
                summary = summary,
            )
        } catch (expired: XiaomiAuthExpiredException) {
            store.markAccountSessionExpired(ParcelSource.XIAOMI, true)
            ProviderSyncResult.NeedLogin(expired.message ?: "小米账号登录已过期，请重新扫码登录")
        } catch (e: Exception) {
            ProviderSyncResult.Failure(
                summary = "小米快递同步失败：${e.message ?: "网络请求异常"}",
            )
        }
    }

    private suspend fun fetchPackagesWithAutoRelogin(
        initialCred: XiaomiSessionCredential,
        phones: List<String>,
    ): List<ParcelRecord> {
        return try {
            fetchPackagesInternal(initialCred, phones)
        } catch (firstExpired: XiaomiAuthExpiredException) {
            val refreshed = trySilentRefreshServiceToken(initialCred) ?: throw firstExpired
            fetchPackagesInternal(refreshed, phones)
        }
    }

    private data class XiaomiParcelDetailMeta(
        val cpCode: String?,
        val companyName: String?,
        val provider: String?,
        val stateNum: Int,
        val logisticsUpdateTime: String?,
        val phone: String?,
        val queryChannel: String?,
    )

    private fun fetchPackagesInternal(
        credential: XiaomiSessionCredential,
        phones: List<String>,
    ): List<ParcelRecord> {
        val eventSignal = JSONObject().put(
            "info",
            JSONObject()
                .put("limit", 29)
                .put("phones", JSONArray(phones))
                .put("deletedMailNos", JSONArray())
                .put("modifiedMailNos", JSONArray()),
        )
        val decryptedRoot = postCpaEncrypted(
            path = PATH_EXPRESS_GET_LIST,
            eventSignal = eventSignal,
            credential = credential,
            fallbackError = "拉取快递列表失败",
        )

        val parsedPairs = parsePackagesWithMeta(decryptedRoot.toString())
        return parsedPairs.map { (item, meta) ->
            // 对在途/待取包裹若列表未内联轨迹，按需调用 /cpa/express/v2/query 补全最新物流轨迹
            if (item.latestTrace.isNullOrBlank() &&
                item.status != ParcelStatus.PICKED_UP &&
                !item.trackingNo.isNullOrBlank()
            ) {
                enrichWithPackageDetail(credential, phones, item, meta)
            } else {
                item
            }
        }
    }

    private fun enrichWithPackageDetail(
        credential: XiaomiSessionCredential,
        phones: List<String>,
        record: ParcelRecord,
        meta: XiaomiParcelDetailMeta,
    ): ParcelRecord {
        val mailNo = record.trackingNo ?: return record
        val info = JSONObject()
            .put("phones", JSONArray(phones))
            .put("cpCode", meta.cpCode ?: JSONObject.NULL)
            .put("mailNo", mailNo)
            .put("name", meta.companyName ?: record.carrier ?: JSONObject.NULL)
            .put("provider", meta.provider ?: JSONObject.NULL)
            .put("stateNum", meta.stateNum)
            .put("logisticsUpdateTime", meta.logisticsUpdateTime ?: record.updatedAt.toString())
            .put("channel", "1")
        if (!meta.phone.isNullOrBlank()) info.put("phone", meta.phone)
        if (!meta.queryChannel.isNullOrBlank()) info.put("queryChannel", meta.queryChannel)

        return runCatching {
            val detailRoot = postCpaEncrypted(
                path = PATH_EXPRESS_QUERY_DETAIL,
                eventSignal = JSONObject().put("info", info),
                credential = credential,
                fallbackError = "查询物流详情失败",
            )
            mergeDetailPayloadIntoRecord(record, detailRoot.toString())
        }.getOrDefault(record)
    }

    private suspend fun postCpaWithAutoRelogin(
        path: String,
        eventSignal: JSONObject,
        initialCred: XiaomiSessionCredential,
        fallbackError: String,
    ): JSONObject {
        return try {
            postCpaEncrypted(path, eventSignal, initialCred, fallbackError)
        } catch (firstExpired: XiaomiAuthExpiredException) {
            val refreshed = trySilentRefreshServiceToken(initialCred) ?: throw firstExpired
            postCpaEncrypted(path, eventSignal, refreshed, fallbackError)
        }
    }

    private fun postCpaEncrypted(
        path: String,
        eventSignal: JSONObject,
        credential: XiaomiSessionCredential,
        fallbackError: String,
    ): JSONObject {
        val paVersion = resolvePaVersionCode()
        val url = buildCpaSignedUrl(
            baseUrl = assistantBase,
            path = path,
            paVersionCode = paVersion,
        )
        val wrapped = wrapCpaEnvelope(
            eventSignal = eventSignal,
            credential = credential,
            paVersionCode = paVersion,
        )
        val encryptedBody = aesCbcEncryptBase64(wrapped)
        val cUser = credential.cUserId.ifBlank { credential.userId }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("Cookie", "serviceToken=${credential.serviceToken}; cUserId=$cUser")
            .post(encryptedBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val rawRespText = httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                throw XiaomiAuthExpiredException("小米账号登录已过期，请重新登录")
            }
            if (!resp.isSuccessful) {
                throw IOException("$fallbackError（HTTP ${resp.code}）")
            }
            body
        }
        if (rawRespText.isBlank()) {
            return JSONObject().put("code", 0)
        }
        val root = JSONObject(stripSecurityPrefix(rawRespText))
        val code = root.optInt("code", 0)
        val message = root.optString("message").ifBlank { root.optString("description") }
        val rawData = if (root.has("data") && !root.isNull("data")) root.opt("data") else null
        val rawDataStr = rawData as? String

        if (rawDataStr == "MISMATCH_PARAM") {
            throw IOException("$fallbackError（参数签名校验失败，请重试）")
        }
        if (code in setOf(401, 403, 1001, 10004) ||
            root.optString("result").equals("auth_fail", ignoreCase = true) ||
            message.contains("verify failed", ignoreCase = true) ||
            message.contains("not login", ignoreCase = true) ||
            message.contains("unauthorized", ignoreCase = true)
        ) {
            throw XiaomiAuthExpiredException(message.ifBlank { "小米账号登录态已失效，请重新登录" })
        }
        if (code != 0) {
            throw IOException(message.ifBlank { "$fallbackError（code=$code）" })
        }

        if (!rawDataStr.isNullOrBlank() && rawDataStr != "null") {
            val trimmed = rawDataStr.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                val decrypted = runCatching { aesCbcDecryptBase64(trimmed) }.getOrNull()
                if (!decrypted.isNullOrBlank()) {
                    root.put("data", decrypted)
                }
            }
        }
        return root
    }

    private fun wrapCpaEnvelope(
        eventSignal: JSONObject,
        credential: XiaomiSessionCredential,
        paVersionCode: Int,
    ): String {
        val tzName = runCatching { TimeZone.getDefault().getDisplayName(false, 0) }.getOrDefault("GMT+08:00")
        val locale = Locale.getDefault()
        val userSignal = JSONObject()
            .put("oaid", probeDeviceIdentifier("getOAID"))
            .put("vaid", probeDeviceIdentifier("getVAID"))
            .put("userId", credential.userId)
        val env = JSONObject()
            .put("terminal", "phone")
            .put("assistantVersion", paVersionCode)
            .put("launchVersion", resolvePackageVersionCode("com.miui.home"))
            .put("androidVersion", safeBuildField { Build.VERSION.RELEASE }.ifBlank { "14" })
            .put("androidSdkVersion", runCatching { Build.VERSION.SDK_INT }.getOrDefault(34))
            .put("miuiType", resolveMiuiType())
            .put("phoneModel", safeBuildField { Build.MODEL })
            .put("phoneDevice", safeBuildField { Build.DEVICE })
            .put("connectionType", resolveConnectionType())
            .put("miuiVersionName", readSystemProp("ro.miui.ui.version.name") ?: "V8")
            .put("miuiVersion", readSystemProp("ro.miui.ui.version.code") ?: "")
            .put("osVersionName", readSystemProp("ro.mi.os.version.name") ?: "-1.0")
            .put("osVersion", readSystemProp("ro.mi.os.version.code") ?: "")
            .put("miSettingsVersionName", resolvePackageVersionName("com.xiaomi.misettings"))
            .put("miSettingsVersionCode", resolvePackageVersionCode("com.xiaomi.misettings"))
            .put("timeZone", tzName)
            .put("language", locale.language.ifBlank { "zh" })
            .put("country", locale.country.ifBlank { "CN" })
            .put("screen", 1)
            .put("coordinate", "")
            .put("reqId", UUID.randomUUID().toString().replace("-", ""))
            .put("ip", resolveLocalIpv4())
            .put("cpuArchitecture", runCatching { Build.SUPPORTED_ABIS?.firstOrNull().orEmpty() }.getOrDefault(""))
            .put("marketVersion", resolvePackageVersionCode("com.xiaomi.market"))
            .put("os", safeBuildField { Build.VERSION.INCREMENTAL })
            .put("clientFlag", 0)
            .put("hwVersion", readSystemProp("ro.boot.hwversion") ?: "")
        val timeSignal = JSONObject()
            .put("clientTs", System.currentTimeMillis().toString())
            .put("timeZone", tzName)
        return JSONObject()
            .put("userSignal", userSignal)
            .put("environmentSignal", env)
            .put("timeSignal", timeSignal)
            .put("eventSignal", eventSignal)
            .toString()
    }

    private fun resolvePaVersionCode(): Int =
        resolvePackageVersionCode("com.miui.personalassistant").takeIf { it > 0 } ?: DEFAULT_PA_VERSION_CODE

    @Suppress("DEPRECATION")
    private fun resolvePackageVersionCode(pkg: String): Int {
        val ctx = appContext ?: return 0
        return runCatching {
            val info = ctx.packageManager.getPackageInfo(pkg, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else info.versionCode
        }.getOrDefault(0)
    }

    private fun resolvePackageVersionName(pkg: String): String {
        val ctx = appContext ?: return ""
        return runCatching { ctx.packageManager.getPackageInfo(pkg, 0).versionName.orEmpty() }.getOrDefault("")
    }

    private fun probeDeviceIdentifier(methodName: String): String {
        val ctx = appContext ?: return ""
        return runCatching {
            val cls = Class.forName("com.android.id.impl.IdProviderImpl")
            val inst = cls.getDeclaredConstructor().newInstance()
            val method = cls.getMethod(methodName, Context::class.java)
            (method.invoke(inst, ctx) as? String).orEmpty()
        }.getOrDefault("")
    }

    private fun resolveMiuiType(): String = runCatching {
        val cls = Class.forName("miui.os.Build")
        when {
            cls.getField("IS_ALPHA_BUILD").getBoolean(null) -> "alpha"
            cls.getField("IS_DEVELOPMENT_VERSION").getBoolean(null) -> "dev"
            cls.getField("IS_STABLE_VERSION").getBoolean(null) -> "stable"
            else -> "custom"
        }
    }.getOrDefault("stable")

    @Suppress("DEPRECATION")
    private fun resolveConnectionType(): String {
        val ctx = appContext ?: return "WIFI"
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            when (cm?.activeNetworkInfo?.type) {
                ConnectivityManager.TYPE_WIFI -> "WIFI"
                ConnectivityManager.TYPE_MOBILE -> "MOBILE"
                else -> "NONE"
            }
        }.getOrDefault("WIFI")
    }

    private fun resolveLocalIpv4(): String = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching ""
        while (interfaces.hasMoreElements()) {
            val netIf = interfaces.nextElement()
            val addrs = netIf.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    return@runCatching addr.hostAddress.orEmpty()
                }
            }
        }
        ""
    }.getOrDefault("")

    private fun readSystemProp(key: String): String? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        (cls.getMethod("get", String::class.java).invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private inline fun safeBuildField(getter: () -> String?): String =
        runCatching { getter().orEmpty() }.getOrDefault("")

    private suspend fun trySilentRefreshServiceToken(old: XiaomiSessionCredential): XiaomiSessionCredential? {
        if (old.passToken.isBlank() || old.userId.isBlank()) return null
        return runCatching {
            val loginUrl = "$passportBase/pass/serviceLogin?_json=true&sid=$sid&_appName=com.miui.personalassistant&_locale=zh_CN"
            val req = Request.Builder()
                .url(loginUrl)
                .header("User-Agent", USER_AGENT)
                .header("Cookie", "userId=${old.userId}; passToken=${old.passToken}; deviceId=${old.deviceId}")
                .get()
                .build()
            val text = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                resp.body?.string().orEmpty()
            }
            if (text.isBlank()) return@runCatching null
            val obj = JSONObject(stripSecurityPrefix(text))
            if (obj.optInt("code", -1) != 0) return@runCatching null
            obj.put("userId", obj.optString("userId").ifBlank { old.userId })
            obj.put("passToken", obj.optString("passToken").ifBlank { old.passToken })
            when (completeStsCallbackAndPersist(obj)) {
                is XiaomiQrPollState.Authorized -> loadSessionCredential()
                else -> null
            }
        }.getOrNull()
    }

    companion object {
        const val ACCOUNT_ID = "xiaomi_express_primary"
        const val DEFAULT_PASSPORT_BASE = "https://account.xiaomi.com"
        const val DEFAULT_STS_BASE = "https://api.assistant.miui.com"
        const val DEFAULT_EXPRESS_API_BASE = "https://verca.xpa.assistant.miui.com"
        const val DEFAULT_SID = "assistant"
        const val DEFAULT_PA_VERSION_CODE = 25000031

        const val PATH_SEND_VERIFICATION_CODE = "/cpa/express/phone/sendVerificationCode"
        const val PATH_CHECK_VERIFICATION_CODE = "/cpa/express/phone/checkVerificationCode"
        const val PATH_BIND_PHONE = "/cpa/express/phone/bind"
        const val PATH_EXPRESS_GET_LIST = "/cpa/express/v2/getList"
        const val PATH_EXPRESS_QUERY_DETAIL = "/cpa/express/v2/query"

        const val WEB_SERVICE_LOGIN_URL =
            "https://account.xiaomi.com/pass/serviceLogin?sid=assistant"

        const val TAOBAO_PRIVACY_NUMBER_HINT_TITLE = "部分淘宝快递未自动出现？"
        const val TAOBAO_PRIVACY_NUMBER_HINT_BODY =
            "若您的淘宝包裹未出现在小米智能助理聚合列表中，通常是因为开启了淘宝「订单号码保护」（使用虚拟隐私号收件，未关联真实手机号）。可前往「淘宝 App → 设置 → 隐私 → 订单号码保护」按需检查，或在「账号管理」绑定淘宝/天猫账号直接同步。"

        private const val CPA_AES_KEY = "d101b17c77ff93cs"
        private const val CPA_AES_IV = "0102030405060708"
        private const val CPA_SIGN_SALT = "77eb2e8a5755abd016c0d69ba74b219c"

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Xiaomi) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val ARRIVED_TRACE_REGEX = Regex("已到站|已到达.*?驿站|已存入.*?柜|已放入.*?柜|待取件|请凭.*?取")
        // 严禁把「您的订单已完成出库 / 已完成拣货 / 已完成打包 / 已完成分拣 / 已完成支付」误判为签收：
        // 「订单已完成」后紧跟汉字动词/名词时属于中间履约节点，仅在结尾或标点前（如「您的订单已完成，感谢您在京东购物」）才算签收完结
        private val SIGNED_TRACE_REGEX = Regex(
            "已签收|本人签收|签收人|已取件|已取出|妥投|(?:订单|交易|配送)已完成(?![\\u4e00-\\u9fa5])|已完成(?:签收|收货|自提)|感谢您在京东购物|\\b(?:accomplish|completed|finished|delivered|signed)\\b",
            RegexOption.IGNORE_CASE,
        )

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        internal fun aesEcbEncryptBase64(plain: String): String {
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(CPA_AES_KEY.toByteArray(Charsets.UTF_8), "AES"))
            return Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }

        internal fun aesCbcEncryptBase64(plain: String): String {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(CPA_AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(CPA_AES_IV.toByteArray(Charsets.UTF_8)),
            )
            return Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }

        internal fun aesCbcDecryptBase64(cipherBase64: String): String {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(CPA_AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(CPA_AES_IV.toByteArray(Charsets.UTF_8)),
            )
            val decoded = Base64.getDecoder().decode(cipherBase64.trim())
            return String(cipher.doFinal(decoded), Charsets.UTF_8)
        }

        internal fun buildCpaSignedUrl(
            baseUrl: String,
            path: String,
            paVersionCode: Int = DEFAULT_PA_VERSION_CODE,
        ): String {
            val enc = aesEcbEncryptBase64(path)
            val sign = sha1Hex("yellowpage_encparam$enc$CPA_SIGN_SALT").uppercase(Locale.US)
            val qEnc = URLEncoder.encode(enc, "UTF-8")
            val cleanBase = baseUrl.trimEnd('/')
            return "$cleanBase$path?version=$paVersionCode&appkey=yellowpage&yellowpage_encparam=$qEnc&sign=$sign&_encparam=$qEnc"
        }

        private fun sha1Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun defaultShortClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        private fun defaultLongPollClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(38, TimeUnit.SECONDS)
            .build()

        fun maskPhoneNumber(phone: String): String {
            val trimmed = phone.trim()
            if (trimmed.length == 11) {
                return "${trimmed.substring(0, 3)}****${trimmed.substring(7)}"
            }
            return trimmed
        }

        internal fun stripSecurityPrefix(raw: String): String {
            val trimmed = raw.trim()
            return if (trimmed.startsWith("&&&START&&&")) {
                trimmed.removePrefix("&&&START&&&").trim()
            } else {
                trimmed
            }
        }

        /**
         * 计算小米 STS 回调签名：`Base64(SHA-1("nonce=$nonce&$ssecurity"))`。
         */
        internal fun computeXiaomiClientSign(nonce: String, ssecurity: String): String {
            val raw = "nonce=$nonce&$ssecurity"
            val sha1 = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
            return Base64.getEncoder().encodeToString(sha1)
        }

        internal fun appendClientSignIfNeeded(
            locationUrl: String,
            nonce: String,
            ssecurity: String,
        ): String {
            if (nonce.isBlank() || ssecurity.isBlank() || locationUrl.contains("clientSign=")) {
                return locationUrl
            }
            val sign = URLEncoder.encode(computeXiaomiClientSign(nonce, ssecurity), "UTF-8")
            val sep = if (locationUrl.contains('?')) '&' else '?'
            return "${locationUrl}${sep}_userIdNeedEncrypt=true&clientSign=$sign"
        }

        private fun parsePackagesWithMeta(
            rawJson: String,
            nowMillis: Long = System.currentTimeMillis(),
        ): List<Pair<ParcelRecord, XiaomiParcelDetailMeta>> {
            val cleaned = stripSecurityPrefix(rawJson)
            if (cleaned.isBlank()) return emptyList()
            val root = JSONObject(cleaned)

            val code = root.optInt("code", 0)
            if (code == 401 || code == 1001 || code == 10004 || root.optString("result").equals("auth_fail", ignoreCase = true)) {
                throw XiaomiAuthExpiredException(
                    root.optString("message").ifBlank { root.optString("description") }.ifBlank { "小米账号认证已过期" }
                )
            }
            if (code != 0 && !root.has("packages") && !root.has("data") && !root.has("list")) {
                throw IOException(root.optString("message").ifBlank { "快递服务返回错误（code=$code）" })
            }

            val dataObj = extractDataObject(root)
            val packageArray = dataObj?.optJSONArray("expressList")
                ?: dataObj?.optJSONArray("packages")
                ?: dataObj?.optJSONArray("list")
                ?: root.optJSONArray("expressList")
                ?: root.optJSONArray("packages")
                ?: root.optJSONArray("list")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("result")?.optJSONArray("packages")
                ?: JSONArray()

            val records = ArrayList<Pair<ParcelRecord, XiaomiParcelDetailMeta>>(packageArray.length())
            for (i in 0 until packageArray.length()) {
                val item = packageArray.optJSONObject(i) ?: continue
                parseSinglePackageWithMeta(item, nowMillis)?.let(records::add)
            }
            return records
        }

        private fun parseSinglePackageWithMeta(
            item: JSONObject,
            fallbackNow: Long,
        ): Pair<ParcelRecord, XiaomiParcelDetailMeta>? {
            val rawTrackingNo = item.optFirstString("mailNo", "trackingNo", "waybillNo", "expressNo", "nu")
            val trackingNo = ParcelNormalizer.normalizeTrackingNo(rawTrackingNo)
            val hasCpCode = !item.optFirstString("cpCode").isNullOrBlank()
            val carrierRaw = item.optFirstString("cpName", "companyName", "carrierName", "expressName", "com")
                ?: if (hasCpCode) item.optFirstString("name") else null
            val carrier = ParcelNormalizer.normalizeCarrier(carrierRaw)
            // 小米 /cpa/express/v2/getList 中 name 字段为快递公司名（与 cpCode 成对），不含商品名，避免误填 title
            val goodsTitle = item.optFirstString("itemName", "goodsName", "productName", "title")
                ?: if (!hasCpCode) item.optFirstString("name") else null
            val explicitPickup = ParcelNormalizer.normalizePickupCode(
                item.optFirstString("pickCode", "pickupCode", "fetchCode", "verifyCode")
            )
            val explicitStation = item.optFirstString("stationName", "cabinetName", "addressName", "pickStation")
            val eta = item.optFirstString("eta", "etaText", "expectedDeliveryTime", "estimatedArrival", "promiseTime")

            val traces = extractTraces(item)
            val latestTraceNode = pickLatestTrace(traces)
            val latestTraceText = item.optFirstString("latestTrace", "lastTrace", "latestContext", "statusText")
                ?: latestTraceNode?.description

            // 若小米物流轨迹中包含驿站取件码文案（解决无短信漏采），用 NotificationParser 自动补提驿站与取件码
            val parsedFromTrace = latestTraceText?.let { NotificationParser.parseNotification(it) }
                ?: traces.asReversed().firstNotNullOfOrNull { node ->
                    NotificationParser.parseNotification(node.description)?.takeIf { it.pickupCode != null }
                }
            val finalPickupCode = explicitPickup ?: parsedFromTrace?.pickupCode
            val finalStation = explicitStation ?: parsedFromTrace?.station

            if (trackingNo == null && finalPickupCode == null) return null

            val stateNum = item.optInt("stateNum", -1)
            val rawStateCode = when {
                stateNum > 0 -> stateNum.toString()
                item.optString("status").isNotBlank() -> item.optString("status")
                else -> item.optString("state")
            }
            val rawStateDesc = item.optFirstString("statusDesc", "stateDesc", "stageName", "state").orEmpty()
            val (parcelStatus, deliveryStage) = mapXiaomiStatusAndStage(
                rawStateCode = rawStateCode,
                rawStateDesc = rawStateDesc,
                latestTrace = latestTraceText,
                hasPickupCode = finalPickupCode != null,
            )

            val rawTime = item.optLong("updateTime", 0L)
                .takeIf { it > 0L }
                ?: item.optLong("lastUpdateTime", 0L).takeIf { it > 0L }
                ?: parseFlexibleTimestamp(latestTraceNode?.timeText, fallbackNow)
                ?: fallbackNow
            // 兼容秒级与毫秒级时间戳
            val normalizedUpdatedAt = if (rawTime in 1_000_000_000L..9_999_999_999L) {
                rawTime * 1000L
            } else {
                rawTime
            }

            val stableId = if (trackingNo != null) {
                "xm_$trackingNo"
            } else {
                "xm_${finalStation.orEmpty()}_${finalPickupCode.orEmpty()}"
            }

            val record = ParcelRecord(
                id = stableId,
                trackingNo = trackingNo,
                trackingTail = ParcelNormalizer.extractTrackingTail(trackingNo, parsedFromTrace?.trackingTail),
                pickupCode = finalPickupCode,
                station = finalStation,
                title = goodsTitle,
                carrier = carrier ?: parsedFromTrace?.carrier,
                status = parcelStatus,
                sources = setOf(ParcelSource.XIAOMI),
                latestTrace = latestTraceText,
                etaText = eta,
                updatedAt = normalizedUpdatedAt,
                titleSource = if (goodsTitle != null) ParcelSource.XIAOMI else null,
                pickupSource = if (finalPickupCode != null || finalStation != null) ParcelSource.XIAOMI else null,
                deliveryStage = deliveryStage,
            )
            val meta = XiaomiParcelDetailMeta(
                cpCode = item.optFirstString("cpCode"),
                companyName = item.optFirstString("name", "cpName"),
                provider = item.optFirstString("provider"),
                stateNum = if (stateNum > 0) stateNum else 0,
                logisticsUpdateTime = normalizedUpdatedAt.toString(),
                phone = item.optFirstString("phone"),
                queryChannel = item.optFirstString("queryChannel"),
            )
            return record to meta
        }

        internal fun mergeDetailPayloadIntoRecord(record: ParcelRecord, rawDetailJson: String): ParcelRecord {
            val root = JSONObject(stripSecurityPrefix(rawDetailJson))
            val detailObj = extractDataObject(root)
                ?: root.optJSONObject("package")
                ?: root
            val traces = extractTraces(detailObj)
            val latestNode = pickLatestTrace(traces)
            val latestTrace = detailObj.optFirstString("latestTrace", "lastTrace")
                ?: latestNode?.description
                ?: record.latestTrace
            val eta = detailObj.optFirstString("eta", "etaText", "expectedDeliveryTime")
                ?: record.etaText
            val parsedFromTrace = latestTrace?.let { NotificationParser.parseNotification(it) }
            val pickup = record.pickupCode ?: parsedFromTrace?.pickupCode
            val station = record.station ?: parsedFromTrace?.station
            val detailStateNum = detailObj.optInt("stateNum", -1)
            val rawStateCode = when {
                detailStateNum > 0 -> detailStateNum.toString()
                detailObj.optString("status").isNotBlank() -> detailObj.optString("status")
                else -> detailObj.optString("state")
            }
            val (status, stage) = mapXiaomiStatusAndStage(
                rawStateCode = rawStateCode,
                rawStateDesc = detailObj.optFirstString("statusDesc", "stateDesc", "state").orEmpty(),
                latestTrace = latestTrace,
                hasPickupCode = pickup != null,
            )

            val resolvedStatus = if (status.stage > record.status.stage) status else record.status
            val resolvedStage = when {
                record.deliveryStage == null -> stage
                stage.rank >= record.deliveryStage.rank -> stage
                else -> record.deliveryStage
            }

            return record.copy(
                pickupCode = pickup,
                station = station,
                status = resolvedStatus,
                latestTrace = latestTrace,
                etaText = eta,
                deliveryStage = resolvedStage,
            )
        }

        internal fun mapXiaomiStatusAndStage(
            rawStateCode: String,
            rawStateDesc: String,
            latestTrace: String?,
            hasPickupCode: Boolean,
        ): Pair<ParcelStatus, DeliveryStage> {
            val codeUpper = rawStateCode.trim().uppercase()
            val combinedText = "$rawStateDesc ${latestTrace.orEmpty()}"

            // 1. 已签收 / 已取件（小米 stateNum=107 明确签收；stateNum=106 在小米体系中通常表示已完成/代签收，仅当明确含未取件码/待取文案时按待取件处理）
            val stateDescTrim = rawStateDesc.trim()
            if (codeUpper == "107" ||
                stateDescTrim.contains("已签收") ||
                stateDescTrim.contains("已取件") ||
                stateDescTrim in setOf("已完成", "订单完成", "交易完成", "交易成功", "已完结")
            ) {
                return ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            }
            if (codeUpper == "106") {
                val explicitPendingStation = (hasPickupCode || ARRIVED_TRACE_REGEX.containsMatchIn(combinedText)) &&
                    !SIGNED_TRACE_REGEX.containsMatchIn(combinedText)
                return if (explicitPendingStation) {
                    ParcelStatus.PENDING_PICKUP to DeliveryStage.ARRIVED_STATION
                } else {
                    ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
                }
            }
            if (codeUpper in setOf("SIGNED", "DELIVERED", "PICKED", "PICKED_UP", "ACCOMPLISH", "COMPLETED", "COMPLETE", "FINISHED", "FINISH", "5", "6") && !hasPickupCode) {
                return ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            }
            if (!hasPickupCode && SIGNED_TRACE_REGEX.containsMatchIn(combinedText)) {
                return ParcelStatus.PICKED_UP to DeliveryStage.SIGNED
            }

            // 2. 待取件 / 已入柜到站
            if (hasPickupCode ||
                codeUpper in setOf("PENDING_PICKUP", "WAIT_PICKUP", "CABINET", "STATION", "4") ||
                ARRIVED_TRACE_REGEX.containsMatchIn(combinedText)
            ) {
                return ParcelStatus.PENDING_PICKUP to DeliveryStage.ARRIVED_STATION
            }

            // 3. 派送中（小米 stateNum=105）
            if (codeUpper in setOf("DELIVERING", "DISPATCHING", "OUT_FOR_DELIVERY", "3", "105") ||
                DELIVERING_TRACE_HINT_REGEX.containsMatchIn(combinedText)
            ) {
                return ParcelStatus.IN_TRANSIT to DeliveryStage.DELIVERING
            }

            // 4. 未发货
            if (codeUpper in setOf("UNSHIPPED", "WAIT_SEND", "ORDERED", "0") ||
                rawStateDesc.contains("未发货") || rawStateDesc.contains("待揽收")
            ) {
                return ParcelStatus.IN_TRANSIT to DeliveryStage.UNSHIPPED
            }

            // 5. 已发货 / 揽收（小米 stateNum=103）
            if (codeUpper in setOf("SHIPPED", "COLLECTED", "1", "103") ||
                rawStateDesc.contains("已发货") || rawStateDesc.contains("已揽收") || rawStateDesc.contains("揽收")
            ) {
                return ParcelStatus.IN_TRANSIT to DeliveryStage.SHIPPED
            }

            return ParcelStatus.IN_TRANSIT to DeliveryStage.IN_TRANSIT
        }

        private fun extractDataObject(root: JSONObject): JSONObject? {
            if (!root.has("data") || root.isNull("data")) return null
            val raw: Any = root.opt("data") ?: return null
            return when (raw) {
                is JSONObject -> raw
                is String -> {
                    val trimmed = raw.trim()
                    if (trimmed.isEmpty() || trimmed == "null") return null
                    if (trimmed.startsWith("{")) {
                        runCatching { JSONObject(trimmed) }.getOrNull()
                    } else {
                        runCatching { JSONObject(aesCbcDecryptBase64(trimmed)) }.getOrNull()
                    }
                }
                else -> null
            }
        }

        private fun pickLatestTrace(traces: List<ParcelTraceNode>): ParcelTraceNode? {
            if (traces.isEmpty()) return null
            if (traces.size == 1) return traces.first()
            return pickNewerTraceEndpoint(
                first = traces.first(),
                firstTime = traces.first().timeText,
                last = traces.last(),
                lastTime = traces.last().timeText,
            )
        }

        private fun extractTraces(obj: JSONObject): List<ParcelTraceNode> {
            val traceArr = obj.optJSONArray("traces")
                ?: obj.optJSONArray("traceList")
                ?: obj.optJSONArray("details")
                ?: obj.optJSONArray("logisticsTrace")
                ?: return emptyList()

            val nodes = ArrayList<ParcelTraceNode>(traceArr.length())
            for (i in 0 until traceArr.length()) {
                val t = traceArr.optJSONObject(i) ?: continue
                val desc = t.optFirstString("desc", "description", "context", "acceptStation", "status")
                    ?: continue
                val time = t.optFirstString("time", "timeStr", "ftime", "acceptTime").orEmpty()
                nodes += ParcelTraceNode(timeText = time, description = desc)
            }
            return nodes
        }

        private fun normalizePhone(phone: String): String {
            val digits = phone.filter(Char::isDigit)
            val normalized = if (digits.length == 13 && digits.startsWith("86")) {
                digits.substring(2)
            } else {
                digits
            }
            if (!Regex("^1[3-9]\\d{9}$").matches(normalized)) {
                throw IOException("请输入有效的 11 位中国大陆手机号")
            }
            return normalized
        }
    }
}

class XiaomiAuthExpiredException(message: String) : IOException(message)
