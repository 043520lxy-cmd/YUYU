package com.fengkao.timetable.data.laundry

import android.os.Build
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class LaundrySessionExpiredException(
    message: String = "登录状态已失效，请重新登录",
) : IOException(message)

class LaundryApiException(
    message: String,
    val code: String = "",
) : IOException(message)

class LaundryAuthRequiredForOrderException(
    message: String = "当前设备要求先完成身份认证后才能下单",
    val authConfig: String = "",
) : IOException(message)

data class XiaolianDeviceEnv(
    val systemVersion: String = runCatching { Build.VERSION.RELEASE }.getOrNull().orEmpty().ifBlank { "14" },
    val brand: String = runCatching { Build.BRAND }.getOrNull().orEmpty().ifBlank { "Android" },
    val model: String = runCatching { Build.MODEL }.getOrNull().orEmpty().ifBlank { "Android" },
)

data class XiaolianLoginResponse(
    val tokens: LaundryTokens,
    val nickName: String,
    val mobile: String,
    val schoolName: String,
    val schoolId: Long,
    val campusId: Long,
)

data class XiaolianOrderCreateRequest(
    val deviceId: String,
    val deviceType: LaundryDeviceType,
    val mode: LaundryMode,
    val reservation: Int,
    val cleanSelfMode: LaundryMode? = null,
    val dryMinutes: Int? = null,
    val addOns: List<LaundryAddOn> = emptyList(),
)

/**
 * 智慧笑联洗护接口客户端：
 * - M 地址：`https://mapi.xiaolianhb.com/`
 * - W 地址：`https://washapi.xiaolianhb.com/w/`
 * - 全部 POST JSON，响应头令牌轮换通过互斥锁串行更新。
 */
class XiaolianApi(
    private val store: LaundryStore,
    private val mBaseUrl: String = DEFAULT_M_BASE_URL,
    private val wBaseUrl: String = DEFAULT_W_BASE_URL,
    private val env: XiaolianDeviceEnv = XiaolianDeviceEnv(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val client: OkHttpClient? = null,
) {
    private val httpClient: OkHttpClient by lazy {
        client ?: OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
    private val tokenMutex = Mutex()

    // ---------------- 1. 登录与账号 ----------------

    suspend fun login(mobile: String, password: String): XiaolianLoginResponse = tokenMutex.withLock {
        val body = JSONObject()
            .put("mobile", mobile)
            .put("password", password)
            .put("appList", JSONArray())

        val (envelope, headerTokens) = postRaw(
            baseUrl = mBaseUrl,
            path = "mp/login",
            businessBody = body,
            tokens = LaundryTokens(),
        )
        val data = envelope.optJSONObject("data") ?: JSONObject()
        if (data.has("result") && !data.optBoolean("result", true)) {
            throw LaundryApiException(envelope.optMessage("登录失败，请检查账号或密码"), envelope.optString("code"))
        }

        val access = headerTokens.accessToken.ifBlank { data.optText("accessToken") }
        val refresh = headerTokens.refreshToken.ifBlank { data.optText("refreshToken") }
        if (access.isBlank()) {
            throw LaundryApiException("登录未返回有效凭据，请重试")
        }
        val tokens = LaundryTokens(accessToken = access, refreshToken = refresh)
        store.saveTokens(tokens)

        val user = data.optJSONObject("user") ?: data
        XiaolianLoginResponse(
            tokens = tokens,
            nickName = user.optText("nickName", "nickname"),
            mobile = user.optText("mobile").ifBlank { mobile },
            schoolName = user.optText("schoolName"),
            schoolId = user.optLong("schoolId"),
            campusId = user.optLong("campusId"),
        )
    }

    suspend fun fetchUserProfile(): LaundryAuthState {
        val data = postAuthed(mBaseUrl, "mp/user/one", JSONObject())
        return LaundryAuthState(
            loggedIn = true,
            nickName = data.optText("nickName", "nickname"),
            mobile = data.optText("mobile"),
            schoolName = data.optText("schoolName"),
            schoolId = data.optLong("schoolId"),
            campusId = data.optLong("campusId"),
        )
    }

    suspend fun fetchBalance(): Pair<Long, Long> {
        val data = postAuthed(mBaseUrl, "mp/user/account/statement/balance", JSONObject())
        val balance = parseMoneyToFen(data, "balance")
        val frozen = parseMoneyToFen(data, "frozenAccount")
        return balance to frozen
    }

    // ---------------- 2. 楼栋、洗衣房、设备与扫码 ----------------

    suspend fun fetchDefaultBuilding(type: LaundryDeviceType): LaundryBuilding? {
        val data = postAuthed(wBaseUrl, "stu/residence/default/washer", JSONObject().put("type", type.apiCode))
        val id = data.optLong("id")
        if (id <= 0L) return null
        return LaundryBuilding(id = id, name = data.optText("name", "fullName").ifBlank { "默认楼栋" })
    }

    suspend fun fetchBuildings(
        schoolId: Long,
        campusId: Long,
        type: LaundryDeviceType,
    ): List<LaundryBuilding> {
        val body = JSONObject()
            .put("schoolId", schoolId)
            .put("deviceType", type.apiCode)
            .put("locationType", 2)
            .put("netType", 1)
            .apply { if (campusId > 0L) put("campusId", campusId) }

        val data = postAuthed(wBaseUrl, "stu/residence/listBySchool", body)
        val arr = data.optJSONArray("residences") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = obj.optLong("id")
            if (id <= 0L) return@mapNotNull null
            LaundryBuilding(
                id = id,
                name = obj.optText("fullName", "name").ifBlank { "楼栋 #$id" },
            )
        }
    }

    suspend fun fetchRooms(
        schoolId: Long,
        campusId: Long,
        buildingId: Long,
        type: LaundryDeviceType,
        page: Int = 1,
        size: Int = 100,
    ): List<LaundryRoom> {
        val body = JSONObject()
            .put("schoolId", schoolId)
            .put("buildingId", buildingId)
            .put("type", type.apiCode)
            .put("page", page)
            .put("size", size)
            .apply { if (campusId > 0L) put("campusId", campusId) }

        val data = postAuthed(wBaseUrl, "stu/device/washerRoomList", body)
        val buildingName = data.optText("buildingName")
        val entName = data.optText("entName")
        val arr = data.optJSONArray("list") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = obj.optLong("id")
            if (id <= 0L) return@mapNotNull null
            LaundryRoom(
                id = id,
                floorName = obj.optText("floorName"),
                roomName = obj.optText("roomName"),
                buildingName = obj.optText("buildingName").ifBlank { buildingName },
                entName = obj.optText("entName").ifBlank { entName },
            )
        }
    }

    suspend fun fetchDevices(
        type: LaundryDeviceType,
        buildingId: Long,
        roomId: Long = 0L,
        buildingName: String = "",
        page: Int = 1,
        size: Int = 10,
    ): LaundryDevicePage {
        val body = JSONObject()
            .put("deviceType", type.apiCode)
            .put("buildingId", buildingId)
            .put("id", roomId)
            .put("page", page)
            .put("size", size)

        val data = postAuthed(wBaseUrl, "stu/device/getDevices", body)
        val now = clock()
        val arr = data.optJSONArray("devices") ?: JSONArray()
        val devices = (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val id = obj.optText("id")
            if (id.isBlank()) return@mapNotNull null
            val statusCode = obj.optInt("status", -99)
            val status = LaundryDeviceStatus.fromApiCode(statusCode)
            val remainSec = parseRemainingSeconds(obj)
            val location = obj.optText("location")
            val floorName = obj.optText("floorName")
            val name = obj.optText("deviceName", "name")
                .ifBlank { location.ifBlank { "${type.label} #$id" } }
            LaundryDevice(
                deviceId = id,
                deviceCode = obj.optText("deviceNo", "code").ifBlank { id },
                name = name,
                type = type,
                buildingId = buildingId,
                roomId = roomId,
                storeName = buildingName,
                floorName = floorName,
                location = location,
                macAddress = obj.optText("macAddress"),
                status = status,
                runStatus = obj.optInt("runStatus", 0),
                remainingSeconds = remainSec,
                expectedFinishAtMillis = if (status == LaundryDeviceStatus.RUNNING && remainSec > 0) {
                    now + remainSec * 1000L
                } else null,
                openOptional = obj.optBoolFlexible("openOptional", false),
                inService = obj.optBoolFlexible("inService", true),
                updatedAtMillis = now,
            )
        }
        return LaundryDevicePage(
            devices = devices,
            freeNum = data.optInt("freeNum", devices.count { it.status == LaundryDeviceStatus.IDLE }),
            deviceNum = data.optInt("deviceNum", devices.size),
        )
    }

    suspend fun resolveQrDevice(parsed: LaundryQrParseResult): LaundryQrResolveInfo {
        val body = JSONObject()
            .put("code", parsed.code)
            .put("deviceNo", parsed.deviceNo)
            .apply {
                if (parsed.isUrl && parsed.url.isNotBlank()) put("url", parsed.url)
                if (parsed.tag.isNotBlank()) put("tag", parsed.tag)
            }
        val data = postAuthed(mBaseUrl, "mp/mpass/getAppIdByDeviceNo", body)
        val deviceId = data.optText("deviceId", "id")
        if (deviceId.isBlank()) throw LaundryApiException("未解析到有效设备信息")
        val typeCode = data.optInt("deviceType", 4)
        val type = LaundryDeviceType.fromApiCode(typeCode)
            ?: throw LaundryApiException("暂不支持该设备类型（$typeCode）")
        return LaundryQrResolveInfo(
            deviceId = deviceId,
            deviceType = type,
            deviceMacAddress = data.optText("deviceMacAddress", "macAddress"),
            changeSchool = data.optBoolFlexible("changeSchool", false),
            appId = data.optText("appId"),
            url = data.optText("url"),
        )
    }

    suspend fun fetchDeviceContent(
        deviceId: String,
        deviceType: LaundryDeviceType,
        reservation: Int,
    ): LaundryDeviceContent {
        val body = JSONObject()
            .put("id", deviceId.toLongOrNull() ?: deviceId)
            .put("reservation", reservation)

        val data = postAuthed(wBaseUrl, "stu/device/deviceContent", body)
        val isDryer = deviceType == LaundryDeviceType.DRYER
        val ddInfo = data.optJSONObject("ddInfo")
        val dispenserHas = if (ddInfo != null && ddInfo.has("has") && !ddInfo.isNull("has")) {
            ddInfo.optBoolFlexible("has", true)
        } else {
            true
        }
        val dispenserDisabled = !dispenserHas || ddInfo?.optBoolFlexible("disabled", false) == true
        val mustUseDispenser = ddInfo?.optIntFlexible("mustUse", 0) ?: 0
        val cleanSelfAddOnGroups = if (!dispenserDisabled) {
            listOfNotNull(ddInfo?.optJSONObject("cleanModesV2")?.let(::parseAddOnGroup))
        } else emptyList()

        val modes = mutableListOf<LaundryMode>()

        // 官方干衣机接口约定：
        // - washModes[]（以及 washFoldMode[]）为「自定义温度 + 自选时长」模式（modeTime 为步进分钟，
        //   minimumModeTime~maximumModeTime 为范围，未返回或为 0 时最大默认 120 分钟）；
        // - dryVariableModes[] 通常为推荐固定预设（若显式带有效 maximumModeTime 范围同样支持自选时长）。
        val primaryModes = parseModesArray(
            array = data.optJSONArray("washModes"),
            isFold = false,
            isVariableDry = isDryer,
            isCleanSelf = false,
            dispenserDisabled = dispenserDisabled,
        )
        if (primaryModes.isNotEmpty()) {
            modes += primaryModes
        } else {
            modes += parseFoldModesArray(
                array = data.optJSONArray("washFoldMode"),
                isVariableDry = isDryer,
                dispenserDisabled = dispenserDisabled,
            )
        }
        modes += parseDryVariableModesArray(data.optJSONArray("dryVariableModes"))

        // 单脱模式支持投放除菌液（type=2）：
        // 若服务端在单脱模式对象上未单独下发除菌液 ddModes，则复用设备级（ddInfo 或同设备其他洗涤模式）的普通除菌液（type=2, way=1）分组。
        val resolvedModes = if (!isDryer && !dispenserDisabled) {
            val deviceDisinfectantGroups = buildList {
                addAll(parseAddOnGroupsArray(ddInfo?.optJSONArray("ddModes")).filter { it.type == 2 && it.way == 1 })
                addAll(parseAddOnGroupsArray(ddInfo?.optJSONArray("disinfectModes")).filter { it.type == 2 })
                addAll(parseAddOnGroupsArray(ddInfo?.optJSONArray("sterilizeModes")).filter { it.type == 2 })
                ddInfo?.optJSONObject("disinfectModesV2")?.let(::parseAddOnGroup)?.takeIf { it.type == 2 }?.let(::add)
                addAll(
                    modes.flatMap { it.addOnGroups }
                        .filter { it.type == 2 && it.way == 1 && it.items.isNotEmpty() },
                )
            }.distinctBy { it.key }

            if (deviceDisinfectantGroups.isNotEmpty()) {
                modes.map { mode ->
                    if (isSpinOnlyModeName(mode.name) && mode.addOnGroups.none { it.type == 2 && it.items.isNotEmpty() }) {
                        mode.copy(
                            addOnGroups = (mode.addOnGroups + deviceDisinfectantGroups).distinctBy { it.key },
                        )
                    } else {
                        mode
                    }
                }
            } else {
                modes
            }
        } else {
            modes
        }

        val cleanSelfModes = mutableListOf<LaundryMode>()
        data.optJSONArray("cleanSelfMode")?.let {
            cleanSelfModes += parseModesArray(
                array = it,
                isFold = false,
                isVariableDry = false,
                isCleanSelf = true,
                dispenserDisabled = dispenserDisabled,
            )
        }
        data.optJSONObject("cleanSelfMode")?.let { obj ->
            parseSingleMode(
                obj = obj,
                isFold = false,
                isVariableDry = false,
                isCleanSelf = true,
                dispenserDisabled = dispenserDisabled,
            )?.let(cleanSelfModes::add)
        }

        return LaundryDeviceContent(
            deviceId = deviceId,
            deviceName = data.optText("deviceName", "name").ifBlank { "${deviceType.label} #$deviceId" },
            deviceType = deviceType,
            reservation = reservation,
            modes = resolvedModes.distinctBy { "${it.id}_${it.isVariableDry}" },
            cleanSelfModes = cleanSelfModes,
            verificationCodeStatus = data.optInt("verificationCodeStatus", 0),
            needButton = data.optBoolFlexible("needButton", false),
            location = data.optText("location"),
            mustUseDispenser = mustUseDispenser,
            cleanSelfAddOnGroups = cleanSelfAddOnGroups,
        )
    }

    // ---------------- 3. 下单、验证码、订单与启动 ----------------

    suspend fun requestPreOrderVerifyCode(deviceId: String): String {
        val body = JSONObject().put("deviceId", deviceId.toLongOrNull() ?: deviceId)
        val data = postAuthed(wBaseUrl, "stu/device/setVerifyCodeBeforeOrder", body)
        return data.optText("code").ifBlank { throw LaundryApiException("未获取到设备验证码") }
    }

    suspend fun generateOrder(req: XiaolianOrderCreateRequest): String {
        val ddModeIds = JSONArray().apply {
            req.addOns.forEach { addOn ->
                put(addOn.id.toLongOrNull() ?: addOn.id)
            }
        }
        val ddActivityIds = JSONArray().apply {
            req.addOns.mapNotNull { it.activityId.takeIf(String::isNotBlank) }.forEach { actId ->
                put(actId.toLongOrNull() ?: actId)
            }
        }
        val body = JSONObject()
            .put("deviceId", req.deviceId.toLongOrNull() ?: req.deviceId)
            .put("washMode", req.mode.id.toLongOrNull() ?: req.mode.id)
            .put("reservation", req.reservation)
            .put("ddModes", ddModeIds)
            .put("ddActivityIds", ddActivityIds)
            .put("discountList", JSONArray())

        if (req.mode.activityId.isNotBlank()) {
            body.put("activityId", req.mode.activityId.toLongOrNull() ?: req.mode.activityId)
        }
        req.cleanSelfMode?.let { clean ->
            body.put("cleanSelfModeId", clean.id.toLongOrNull() ?: clean.id)
            if (clean.activityId.isNotBlank()) {
                body.put("cleanSelfModeActivityId", clean.activityId.toLongOrNull() ?: clean.activityId)
            }
        }
        // 干衣专用字段：洗衣、洗鞋绝不传（官方干衣机自定义模式与推荐模式均传 dryTime 与 price）
        if (req.deviceType == LaundryDeviceType.DRYER) {
            val dryMinutes = (req.dryMinutes ?: req.mode.durationMinutes).coerceAtLeast(1)
            body.put("dryTime", dryMinutes)
            body.put("price", req.mode.priceForDryMinutes(dryMinutes))
        }

        val data = postAuthed(wBaseUrl, "stu/order/generateOrder", body)
        val authConfig = data.opt("authConfig")
        val orderId = data.optText("orderId", "id")
        if (orderId.isBlank() && authConfig != null && authConfig != JSONObject.NULL && authConfig.toString().isNotBlank()) {
            throw LaundryAuthRequiredForOrderException(authConfig = authConfig.toString())
        }
        if (orderId.isBlank()) throw LaundryApiException("创建订单失败，未返回订单号")
        return orderId
    }

    suspend fun fetchOrderList(page: Int = 1, size: Int = 10): List<LaundryOrder> {
        val body = JSONObject().put("page", page).put("size", size)
        val data = postAuthed(mBaseUrl, "mp/user/order/list", body)
        val arr = data.optJSONArray("orderList") ?: return emptyList()
        val now = clock()
        return (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val typeCode = obj.optInt("deviceType", -1)
            val deviceType = LaundryDeviceType.fromApiCode(typeCode) ?: return@mapNotNull null
            parseOrderObject(obj, deviceType, now)
        }
    }

    suspend fun fetchPlatformOrderDetail(orderId: String): LaundryOrder {
        val body = JSONObject().put("orderId", orderId.toLongOrNull() ?: orderId)
        val data = postAuthed(mBaseUrl, "mp/user/order/detail", body)
        val detail = data.optJSONObject("userOrderDetail") ?: data
        val typeCode = detail.optInt("deviceType", 4)
        val type = LaundryDeviceType.fromApiCode(typeCode) ?: LaundryDeviceType.WASHER
        return parseOrderObject(detail, type, clock(), fallbackOrderId = orderId)
    }

    suspend fun fetchDeviceOrderDetail(orderId: String): JSONObject {
        val idVal: Any = orderId.toLongOrNull() ?: orderId
        val body = JSONObject().put("orderId", idVal).put("id", idVal)
        return postAuthed(wBaseUrl, "stu/order/details", body)
    }

    suspend fun fetchCombinedOrderDetail(orderId: String): LaundryCombinedOrderDetail {
        val platformOrder = fetchPlatformOrderDetail(orderId)
        val deviceJson = runCatching { fetchDeviceOrderDetail(orderId) }.getOrNull()
        val deviceStatus = deviceJson?.takeIf { it.has("status") }?.let {
            LaundryOrderStatus.fromApiCode(it.optInt("status", -1))
        }
        val remainSec = deviceJson?.let(::parseRemainingSeconds) ?: 0
        val now = clock()
        val mergedStatus = when {
            deviceStatus == LaundryOrderStatus.RUNNING -> LaundryOrderStatus.RUNNING
            else -> platformOrder.status
        }
        val mergedOrder = platformOrder.copy(
            status = mergedStatus,
            expectedFinishAtMillis = if (mergedStatus == LaundryOrderStatus.RUNNING && remainSec > 0) {
                now + remainSec * 1000L
            } else {
                platformOrder.expectedFinishAtMillis
            },
        )
        return LaundryCombinedOrderDetail(
            order = mergedOrder,
            platformStatus = platformOrder.status,
            deviceStatus = deviceStatus,
            remainingSeconds = remainSec,
            needButton = deviceJson?.optBoolFlexible("needButton", false) ?: false,
            verificationCodeStatus = deviceJson?.optInt("verificationCodeStatus", 0) ?: 0,
            cleanSelfPhase = deviceJson?.optInt("cleanSelfPhase", 0) ?: 0,
            selfCleaningStatus = deviceJson?.optInt("selfCleaningStatus", 0) ?: 0,
        )
    }

    suspend fun cancelPendingOrder(orderId: String): Boolean {
        val body = JSONObject().put("orderId", orderId.toLongOrNull() ?: orderId)
        val data = postAuthed(mBaseUrl, "mp/user/order/manual/cancel", body)
        return data.optBoolFlexible("result", true)
    }

    suspend fun requestPostPayVerifyCode(orderId: String): String {
        val body = JSONObject().put("orderId", orderId.toLongOrNull() ?: orderId)
        val data = postAuthed(wBaseUrl, "stu/device/setVerificationCode", body)
        return data.optText("code").ifBlank { throw LaundryApiException("未获取到设备验证码") }
    }

    suspend fun openDevice(orderId: String) {
        val body = JSONObject().put("orderId", orderId.toLongOrNull() ?: orderId)
        postAuthed(wBaseUrl, "stu/device/openDevice", body)
    }

    // ---------------- 4. 支付 ----------------

    suspend fun fetchPaymentChannels(orderId: String): List<LaundryPaymentChannel> {
        val body = JSONObject().put("orderId", orderId.toLongOrNull() ?: orderId)
        val rawData = postAuthedAny(mBaseUrl, "mp/recharge/type/list", body)
        val arr = when (rawData) {
            is JSONArray -> rawData
            is JSONObject -> rawData.optJSONArray("rechargeList")
                ?: rawData.optJSONArray("list")
                ?: rawData.optJSONArray("channels")
            else -> null
        } ?: return emptyList()

        return (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val channel = obj.optIntFlexible("channel", obj.optIntFlexible("payChannel", -1))
            val name = obj.optText("channelName", "name").ifBlank {
                when (channel) {
                    1 -> "支付宝"
                    2 -> "微信支付"
                    else -> "支付渠道"
                }
            }
            val status = obj.optIntFlexible("status", 1)
            // 部分版本渠道返回省略 jumpType 时默认为 0（App 原生拉起）
            val jumpType = if (obj.has("jumpType") && !obj.isNull("jumpType")) {
                obj.optIntFlexible("jumpType", 0)
            } else {
                0
            }
            LaundryPaymentChannel(
                channel = channel,
                channelName = name,
                status = status,
                jumpType = jumpType,
            )
        }
    }

    suspend fun createAlipayFundsOrder(orderId: String, amountFen: Int): String {
        val body = JSONObject()
            .put("amount", amountFen.toString())
            .put("thirdAccountType", 1)
            .put("tradeOrderId", orderId)
            .put("paySource", 1)
            .put("envType", 1)
            .put("bonusId", "")
            .put("storeValueId", "")
            .put("storeValueAmount", 0)
            .put("type", "")
        val rawData = postAuthedAny(mBaseUrl, "mp/funds/recharge", body)
        if (rawData is JSONObject) {
            val direct = rawData.optText("fundsId", "id")
            if (direct.isNotBlank()) return direct
            val list = rawData.optJSONArray("fundsIds")
            val first = list?.opt(0)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" }
            if (first != null) return first
        } else if (rawData != null && rawData != JSONObject.NULL) {
            val primitive = rawData.toString().trim()
            if (primitive.isNotBlank() && primitive != "null") return primitive
        }
        throw LaundryApiException("创建支付宝资金单失败")
    }

    suspend fun fetchAlipayReqArgs(fundsId: String): String {
        val body = JSONObject().put("fundsId", fundsId.toLongOrNull() ?: fundsId)
        val rawData = postAuthedAny(mBaseUrl, "mp/aliPay/app/pay/req/args", body)
        val args = when (rawData) {
            is JSONObject -> rawData.optText("reqArgs", "orderInfo", "payArgs", "args")
            is String -> rawData.trim()
            else -> ""
        }
        return args.ifBlank { throw LaundryApiException("获取支付宝支付参数失败") }
    }

    suspend fun parseAlipayRespResult(
        fundsId: String,
        resultStatus: String,
        memo: String,
        result: String,
    ) {
        val body = JSONObject()
            .put("fundsId", fundsId.toLongOrNull() ?: fundsId)
            .put("resultStatus", resultStatus)
            .put("memo", memo)
            .put("result", result)
        postAuthed(mBaseUrl, "mp/aliPay/app/pay/resp/result/parse", body)
    }

    suspend fun balancePay(orderId: String, amountFen: Int): String {
        val body = JSONObject()
            .put("orderId", orderId.toLongOrNull() ?: orderId)
            .put("amountFen", amountFen)
            .put("storeValueAmount", 0)
        val data = postAuthed(mBaseUrl, "mp/user/order/balancePay", body)
        val result = data.optText("orderResult")
        if (result.isNotBlank() && !result.equals("SUCCESS", ignoreCase = true)) {
            throw LaundryApiException("余额支付状态：$result")
        }
        return result.ifBlank { "SUCCESS" }
    }

    suspend fun balancePayZero(orderId: String): String {
        val body = JSONObject()
            .put("orderId", orderId.toLongOrNull() ?: orderId)
            .put("payChannel", 0)
            .put("storeValueAmount", 0)
        val data = postAuthed(mBaseUrl, "mp/user/order/balancePayZero", body)
        val result = data.optText("orderResult")
        if (result.isNotBlank() && !result.equals("SUCCESS", ignoreCase = true)) {
            throw LaundryApiException("零元订单确认状态：$result")
        }
        return result.ifBlank { "SUCCESS" }
    }

    // ---------------- 底层 HTTP & 令牌串行轮换 ----------------

    private suspend fun postAuthed(
        baseUrl: String,
        path: String,
        businessBody: JSONObject,
    ): JSONObject = (postAuthedAny(baseUrl, path, businessBody) as? JSONObject) ?: JSONObject()

    private suspend fun postAuthedAny(
        baseUrl: String,
        path: String,
        businessBody: JSONObject,
    ): Any? = tokenMutex.withLock {
        val currentTokens = store.loadTokens()
        if (!currentTokens.valid) throw LaundrySessionExpiredException("请先登录智慧笑联账号")

        val (envelope, headerTokens) = postRaw(baseUrl, path, businessBody, currentTokens)
        if (headerTokens.accessToken.isNotBlank() || headerTokens.refreshToken.isNotBlank()) {
            val rotated = LaundryTokens(
                accessToken = headerTokens.accessToken.ifBlank { currentTokens.accessToken },
                refreshToken = headerTokens.refreshToken.ifBlank { currentTokens.refreshToken },
            )
            if (rotated != currentTokens) {
                store.saveTokens(rotated)
            }
        }
        envelope.opt("data")?.takeUnless { it == JSONObject.NULL }
    }

    private suspend fun postRaw(
        baseUrl: String,
        path: String,
        businessBody: JSONObject,
        tokens: LaundryTokens,
    ): Pair<JSONObject, LaundryTokens> {
        val uniqueId = store.getOrCreateUniqueId()
        val payload = JSONObject().apply {
            put("appVersion", APP_VERSION)
            put("system", SYSTEM_ANDROID)
            put("appSource", APP_SOURCE)
            put("systemVersion", env.systemVersion)
            put("brand", env.brand)
            put("model", env.model)
            put("uniqueId", uniqueId)
            put("lon", "")
            put("lat", "")
            val keys = businessBody.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, businessBody.get(key))
            }
        }

        val url = baseUrl.trimEnd('/') + "/" + path.trimStart('/')
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", JSON_CONTENT_TYPE)
            .apply {
                if (tokens.accessToken.isNotBlank()) header("accessToken", tokens.accessToken)
                if (tokens.refreshToken.isNotBlank()) header("refreshToken", tokens.refreshToken)
            }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val newAccess = response.header("accessToken").orEmpty().trim()
            val newRefresh = response.header("refreshToken").orEmpty().trim()
            val rotatedHeaders = LaundryTokens(accessToken = newAccess, refreshToken = newRefresh)

            if (response.code == 401) {
                store.clearSession()
                throw LaundrySessionExpiredException()
            }
            if (!response.isSuccessful) {
                throw IOException("洗衣服务暂时不可用（HTTP ${response.code}）")
            }
            val raw = response.body?.string() ?: throw IOException("服务返回为空")
            val json = runCatching { JSONObject(raw) }.getOrElse {
                throw IOException("服务返回格式异常")
            }
            val code = json.optText("code")
            if (code == CODE_SESSION_EXPIRED) {
                store.clearSession()
                throw LaundrySessionExpiredException(json.optMessage("登录已失效，请重新登录"))
            }
            if (code != CODE_SUCCESS) {
                throw LaundryApiException(json.optMessage("请求失败（$code）"), code)
            }
            if (json.has("result") && !json.optBoolean("result", true)) {
                throw LaundryApiException(json.optMessage("请求未成功"), code)
            }
            return json to rotatedHeaders
        }
    }

    // ---------------- JSON 字段解析工具 ----------------

    private fun parseModesArray(
        array: JSONArray?,
        isFold: Boolean,
        isVariableDry: Boolean,
        isCleanSelf: Boolean,
        groupName: String = "",
        dispenserDisabled: Boolean = false,
    ): List<LaundryMode> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { idx ->
            val obj = array.optJSONObject(idx) ?: return@mapNotNull null
            parseSingleMode(obj, isFold, isVariableDry, isCleanSelf, groupName, dispenserDisabled)
        }
    }

    /**
     * 解析 `washFoldMode`：服务端通常返回分组数组 `[{"name":"...","washModes":[...]}]`，
     * 需要展开内层 `washModes` 并保留分组名称（兼容直接返回模式对象数组的情况）。
     */
    private fun parseFoldModesArray(
        array: JSONArray?,
        isVariableDry: Boolean = false,
        dispenserDisabled: Boolean = false,
    ): List<LaundryMode> {
        if (array == null) return emptyList()
        val result = mutableListOf<LaundryMode>()
        for (idx in 0 until array.length()) {
            val obj = array.optJSONObject(idx) ?: continue
            val nested = obj.optJSONArray("washModes")
            if (nested != null) {
                val group = obj.optText("name", "groupName", "foldName", "modeName", "title")
                result += parseModesArray(
                    array = nested,
                    isFold = true,
                    isVariableDry = isVariableDry,
                    isCleanSelf = false,
                    groupName = group,
                    dispenserDisabled = dispenserDisabled,
                )
            } else {
                parseSingleMode(
                    obj = obj,
                    isFold = true,
                    isVariableDry = isVariableDry,
                    isCleanSelf = false,
                    dispenserDisabled = dispenserDisabled,
                )?.let(result::add)
            }
        }
        return result
    }

    /**
     * 解析附加投放分组（洗衣液 `type=1`、除菌液/消毒液 `type=2`）。
     */
    private fun parseAddOnGroupsArray(array: JSONArray?): List<LaundryAddOnGroup> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { idx ->
            val obj = array.optJSONObject(idx) ?: return@mapNotNull null
            parseAddOnGroup(obj)
        }
    }

    private fun parseAddOnGroup(obj: JSONObject): LaundryAddOnGroup? {
        val type = obj.optIntFlexible("type", 0)
        val brand = obj.optIntFlexible("brand", 0)
        val modesArr = obj.optJSONArray("modes") ?: return null
        val items = (0 until modesArr.length()).mapNotNull { idx ->
            val itemObj = modesArr.optJSONObject(idx) ?: return@mapNotNull null
            val id = itemObj.optText("id", "modeId")
            val name = itemObj.optText("modeName", "name", "title")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null

            val basePrice = itemObj.optIntFlexible("price", itemObj.optIntFlexible("realPrice", 0)).coerceAtLeast(0)
            val rawActivityId = itemObj.optText("activityId")
            val activityIdNum = rawActivityId.toLongOrNull() ?: 0L
            val activityLimit = itemObj.optIntFlexible("activityLimitTimes", 0)
            val activityTimes = itemObj.optIntFlexible("activityTimes", 0)
            val activityActive = activityIdNum > 0L && (activityLimit == 0 || activityTimes < activityLimit)
            val rawActivityPrice = if (itemObj.has("activityPrice") && !itemObj.isNull("activityPrice")) {
                itemObj.optIntFlexible("activityPrice", -1)
            } else -1
            val effectivePrice = if (activityActive && rawActivityPrice >= 0) rawActivityPrice else basePrice
            val activeActivityId = if (activityActive && rawActivityPrice >= 0) rawActivityId else ""
            val orig = itemObj.optIntFlexible("originalPrice", basePrice).coerceAtLeast(effectivePrice)

            val volumeNum = itemObj.optDouble("injectionVolume", Double.NaN)
            val volumeUnit = itemObj.optText("injectionVolumeUnit").ifBlank { "ml" }
            val volumeText = if (!volumeNum.isNaN() && volumeNum > 0.0) {
                val formatted = if (volumeNum % 1.0 == 0.0) volumeNum.toInt().toString() else volumeNum.toString()
                "$formatted$volumeUnit"
            } else ""

            val enabled = if (itemObj.has("openStatus") && !itemObj.isNull("openStatus")) {
                itemObj.optIntFlexible("openStatus", 1) == 1
            } else {
                true
            }
            val itemType = itemObj.optIntFlexible("type", type)
            val way = itemObj.optIntFlexible("way", 1)
            LaundryAddOn(
                id = id,
                name = name,
                priceCents = effectivePrice,
                originalPriceCents = orig,
                activityId = activeActivityId,
                type = itemType,
                way = way,
                volumeText = volumeText,
                label = itemObj.optText("label", "desc", "description"),
                enabled = enabled,
            )
        }
        if (items.isEmpty()) return null
        val way = items.firstOrNull()?.way ?: 1
        val baseTitle = when (type) {
            1 -> "洗衣液"
            2 -> "除菌液"
            else -> "附加投放"
        }
        val title = if (way == 2) "$baseTitle（桶自洁）" else baseTitle
        return LaundryAddOnGroup(
            key = "$type:$brand:$way",
            title = title,
            type = type,
            way = way,
            desc = obj.optText("desc", "description"),
            items = items,
        )
    }

    /**
     * 解析干衣机 `dryVariableModes`：
     * - 若该条明确携带 `maximumModeTime > modeTime`（自定义范围模式），按可变时长模式解析；
     * - 否则按官方推荐固定时长预设解析（如「40分钟标准烘干」）。
     */
    private fun parseDryVariableModesArray(array: JSONArray?): List<LaundryMode> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { idx ->
            val obj = array.optJSONObject(idx) ?: return@mapNotNull null
            val duration = obj.optIntFlexible(
                "modeTime",
                obj.optIntFlexible("time", obj.optIntFlexible("duration", obj.optIntFlexible("dryTime", 0))),
            )
            val rawMax = obj.optIntFlexible(
                "maximumModeTime",
                obj.optIntFlexible("maxTime", obj.optIntFlexible("maxDryTime", 0)),
            )
            val isVariableRange = rawMax > 0 && rawMax > duration
            parseSingleMode(
                obj = obj,
                isFold = false,
                isVariableDry = isVariableRange,
                isCleanSelf = false,
            )
        }
    }

    private fun parseSingleMode(
        obj: JSONObject,
        isFold: Boolean,
        isVariableDry: Boolean,
        isCleanSelf: Boolean,
        groupName: String = "",
        dispenserDisabled: Boolean = false,
    ): LaundryMode? {
        val id = obj.optText("id", "modeId", "washModeId", "cleanSelfModeId")
        val name = obj.optText("modeName", "name", "title")
        if (id.isBlank() && name.isBlank()) return null

        val duration = obj.optIntFlexible(
            "modeTime",
            obj.optIntFlexible(
                "time",
                obj.optIntFlexible(
                    "duration",
                    obj.optIntFlexible("dryTime", obj.optIntFlexible("runTime", if (isVariableDry) 10 else 30)),
                ),
            ),
        ).coerceAtLeast(1)

        val basePrice = obj.optIntFlexible("price", obj.optIntFlexible("realPrice", 0)).coerceAtLeast(0)
        val rawActivityId = obj.optText("activityId")
        val activityIdNum = rawActivityId.toLongOrNull() ?: 0L
        val activityLimit = obj.optIntFlexible("activityLimitTimes", 0)
        val activityTimes = obj.optIntFlexible("activityTimes", 0)
        val activityActive = activityIdNum > 0L && (activityLimit == 0 || activityTimes < activityLimit)
        val rawActivityPrice = if (obj.has("activityPrice") && !obj.isNull("activityPrice")) {
            obj.optIntFlexible("activityPrice", -1)
        } else -1
        val effectivePrice = if (activityActive && rawActivityPrice >= 0) rawActivityPrice else basePrice
        val activeActivityId = if (activityActive && rawActivityPrice >= 0) rawActivityId else ""
        val orig = obj.optIntFlexible("originalPrice", basePrice).coerceAtLeast(effectivePrice)

        // 可变干衣模式（对齐官方小程序 custom-mode 逻辑）：
        // - intervalModeTime = modeTime（未返回则 10 分钟）；
        // - minimumModeTime <= 0 时默认等于步长；
        // - maximumModeTime <= 0 时默认 120 分钟；
        // - price/activityPrice 为单个 modeTime 计价单位的价格。
        val step = if (isVariableDry) {
            val rawStep = obj.optIntFlexible("stepTime", obj.optIntFlexible("timeStep", 0))
            (if (rawStep > 0) rawStep else duration).coerceAtLeast(1)
        } else {
            obj.optIntFlexible("stepTime", obj.optIntFlexible("timeStep", 10)).coerceAtLeast(1)
        }
        val rawMin = obj.optIntFlexible(
            "minimumModeTime",
            obj.optIntFlexible("minTime", obj.optIntFlexible("minDryTime", 0)),
        )
        val rawMax = obj.optIntFlexible(
            "maximumModeTime",
            obj.optIntFlexible("maxTime", obj.optIntFlexible("maxDryTime", 0)),
        )
        val minTime = if (rawMin > 0) rawMin else if (isVariableDry) step else duration
        val maxTime = (if (rawMax > 0) rawMax else if (isVariableDry) 120 else duration).coerceAtLeast(minTime)
        val unitPrice = if (isVariableDry) {
            val rawUnit = obj.optIntFlexible("unitPrice", obj.optIntFlexible("stepPrice", 0))
            (if (rawUnit > 0) rawUnit else effectivePrice).coerceAtLeast(0)
        } else {
            obj.optIntFlexible("unitPrice", obj.optIntFlexible("stepPrice", 0)).coerceAtLeast(0)
        }
        val enabled = if (obj.has("openStatus") && !obj.isNull("openStatus")) {
            obj.optIntFlexible("openStatus", 1) == 1
        } else {
            true
        }

        val dropperAvailable = if (obj.has("dropperAvailable") && !obj.isNull("dropperAvailable")) {
            obj.optBoolFlexible("dropperAvailable", true)
        } else {
            true
        }
        val rawAddOnGroups = if (!dispenserDisabled) {
            buildList {
                addAll(parseAddOnGroupsArray(obj.optJSONArray("ddModes")))
                addAll(parseAddOnGroupsArray(obj.optJSONArray("disinfectModes")))
                addAll(parseAddOnGroupsArray(obj.optJSONArray("sterilizeModes")))
                obj.optJSONObject("disinfectMode")?.let(::parseAddOnGroup)?.let(::add)
            }.distinctBy { it.key }
        } else {
            emptyList()
        }
        // 当模式标记 dropperAvailable=false（如单脱水）时，屏蔽洗衣液（type=1），仍保留除菌液（type=2）投放
        val addOnGroups = when {
            dispenserDisabled -> emptyList()
            dropperAvailable -> rawAddOnGroups
            else -> rawAddOnGroups.filter { it.type == 2 }
        }

        return LaundryMode(
            id = id.ifBlank { name },
            name = name.ifBlank { "洗护模式" },
            durationMinutes = duration,
            priceCents = effectivePrice,
            originalPriceCents = orig,
            activityId = activeActivityId,
            isVariableDry = isVariableDry,
            minDryMinutes = minTime,
            maxDryMinutes = maxTime,
            stepMinutes = step,
            unitPriceCents = unitPrice,
            isFold = isFold,
            isCleanSelf = isCleanSelf,
            description = obj.optText("desc", "description", "remark"),
            enabled = enabled,
            groupName = groupName,
            addOnGroups = addOnGroups,
        )
    }

    private fun parseOrderObject(
        obj: JSONObject,
        deviceType: LaundryDeviceType,
        nowMillis: Long,
        fallbackOrderId: String = "",
    ): LaundryOrder {
        val orderId = obj.optText("id", "orderId").ifBlank { fallbackOrderId }
        val orderNo = obj.optText("orderNo", "orderNumber").ifBlank { orderId }
        val status = LaundryOrderStatus.fromApiCode(obj.optInt("status", -1))
        val remainSec = parseRemainingSeconds(obj)
        val createdAt = parseTimestampMillis(obj, "createTime", "consumeTime", "orderTime") ?: nowMillis
        val paidAt = parseTimestampMillis(obj, "payTime", "paidTime")
        val finishedAt = parseTimestampMillis(obj, "finishTime", "endTime")

        val allConsume = obj.optInt("allConsume", obj.optInt("realPay", obj.optInt("actualPay", obj.optInt("price", 0))))
        val hasExplicitPending = obj.has("pendingAmount") && !obj.isNull("pendingAmount")
        val pendingAmount = if (hasExplicitPending) {
            obj.optIntFlexible("pendingAmount", 0)
        } else if (status == LaundryOrderStatus.PENDING_PAY) {
            allConsume
        } else {
            0
        }
        val originalPrice = obj.optInt("price", obj.optInt("orderAmount", allConsume)).coerceAtLeast(allConsume)
        val coupon = obj.optInt("bonusAmount", obj.optInt("couponAmount", obj.optInt("discountAmount", 0)))
        val durationMin = obj.optInt("duration", obj.optInt("washTime", obj.optInt("dryTime", 35))).coerceAtLeast(1)

        val deviceInfo = listOf(
            obj.optText("location", "deviceLocation"),
            obj.optText("deviceName"),
        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            .ifBlank { "${deviceType.label} #${obj.optText("deviceId", "deviceNo")}" }

        return LaundryOrder(
            orderId = orderId,
            orderNo = orderNo,
            status = status,
            serviceProviderName = obj.optText("entName", "serviceProvider", "supplierName").ifBlank { "智慧笑联" },
            deviceId = obj.optText("deviceId"),
            deviceCode = obj.optText("deviceNo", "deviceCode").ifBlank { obj.optText("deviceId") },
            deviceInfo = deviceInfo,
            deviceType = deviceType,
            phoneMasked = obj.optText("mobile", "phone"),
            modeName = obj.optText("modeName", "washModeName", "mode").ifBlank { deviceType.modeFieldLabel },
            durationMinutes = durationMin,
            createdAtMillis = createdAt,
            paidAtMillis = paidAt,
            expectedFinishAtMillis = if (status == LaundryOrderStatus.RUNNING && remainSec > 0) {
                nowMillis + remainSec * 1000L
            } else null,
            finishedAtMillis = finishedAt,
            originalPriceCents = originalPrice,
            couponDiscountCents = coupon,
            actualPayCents = allConsume,
            pendingAmountCents = pendingAmount,
            hasExplicitPendingAmount = hasExplicitPending,
            paymentMethod = obj.optText("payChannelName", "payTypeName"),
        )
    }

    private fun parseRemainingSeconds(obj: JSONObject): Int {
        val raw = obj.optInt("remainingTime", obj.optInt("remainTime", 0))
        if (raw <= 0) return 0
        // 部分设备接口 remainingTime 单位为分钟（如 <= 180 且无秒字段），部分为秒；若存在显式秒字段优先用秒
        val secField = obj.optInt("remainingSeconds", -1)
        if (secField >= 0) return secField
        return if (raw <= 240) raw * 60 else raw
    }

    private fun parseMoneyToFen(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) return 0L
        val raw = obj.opt(key)
        return when (raw) {
            is Int -> raw.toLong()
            is Long -> raw
            is Number -> {
                val str = raw.toString()
                if ('.' in str) (BigDecimal(str).multiply(BigDecimal(100))).toLong()
                else raw.toLong()
            }
            is String -> {
                val trimmed = raw.trim()
                if (trimmed.isBlank()) 0L
                else if ('.' in trimmed) runCatching {
                    BigDecimal(trimmed).multiply(BigDecimal(100)).toLong()
                }.getOrDefault(0L)
                else trimmed.toLongOrNull() ?: 0L
            }
            else -> 0L
        }
    }

    private fun parseTimestampMillis(obj: JSONObject, vararg keys: String): Long? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.opt(key)
            when (raw) {
                is Number -> {
                    val v = raw.toLong()
                    if (v > 0L) return if (v < 10_000_000_000L) v * 1000L else v
                }
                is String -> {
                    val s = raw.trim()
                    if (s.isBlank()) continue
                    s.toLongOrNull()?.let { v ->
                        if (v > 0L) return if (v < 10_000_000_000L) v * 1000L else v
                    }
                    for (pattern in DATE_PATTERNS) {
                        val parsed = runCatching {
                            SimpleDateFormat(pattern, Locale.CHINA).parse(s)?.time
                        }.getOrNull()
                        if (parsed != null && parsed > 0L) return parsed
                    }
                }
            }
        }
        return null
    }

    private fun JSONObject.optText(vararg keys: String): String {
        for (key in keys) {
            if (!has(key) || isNull(key)) continue
            val value = opt(key)?.toString()?.trim().orEmpty()
            if (value.isNotBlank() && value != "null") return value
        }
        return ""
    }

    private fun JSONObject.optIntFlexible(key: String, default: Int): Int {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            is Number -> v.toInt()
            is Boolean -> if (v) 1 else 0
            is String -> v.trim().toIntOrNull() ?: default
            else -> default
        }
    }

    private fun JSONObject.optBoolFlexible(key: String, default: Boolean): Boolean {
        if (!has(key) || isNull(key)) return default
        return when (val v = opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            else -> default
        }
    }

    private fun JSONObject.optMessage(fallback: String): String =
        optText("message", "msg", "errorMsg", "errorMessage").ifBlank { fallback }

    companion object {
        const val DEFAULT_M_BASE_URL = "https://mapi.xiaolianhb.com/"
        const val DEFAULT_W_BASE_URL = "https://washapi.xiaolianhb.com/w/"

        private const val APP_VERSION = "1.5.7"
        private const val SYSTEM_ANDROID = "2"
        private const val APP_SOURCE = "1"
        private const val CODE_SUCCESS = "00000"
        private const val CODE_SESSION_EXPIRED = "1001"
        private const val JSON_CONTENT_TYPE = "application/json;charset=UTF-8"
        private val JSON_MEDIA_TYPE = JSON_CONTENT_TYPE.toMediaType()
        private val DATE_PATTERNS = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm:ss",
        )

        private fun isSpinOnlyModeName(name: String): Boolean {
            val trimmed = name.trim()
            return trimmed.contains("单脱") || trimmed == "脱水" || trimmed == "仅脱水"
        }

        /**
         * 核对支付宝签名订单字符串 `reqArgs` 中的 `total_amount`（元）是否与预期应付金额（分）严格一致。
         */
        fun verifyAlipayReqArgsAmount(reqArgs: String, expectedAmountFen: Int): Boolean {
            if (reqArgs.isBlank() || expectedAmountFen < 0) return false
            val rawPairs = reqArgs.split('&').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }.toMap()

            val totalAmountYuanStr = rawPairs["biz_content"]?.let { rawBiz ->
                val decoded = runCatching { URLDecoder.decode(rawBiz, StandardCharsets.UTF_8.name()) }.getOrDefault(rawBiz)
                runCatching { JSONObject(rawBiz).optString("total_amount") }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: runCatching { JSONObject(decoded).optString("total_amount") }.getOrNull()?.takeIf { it.isNotBlank() }
            } ?: rawPairs["total_amount"]?.let { rawTotal ->
                runCatching { URLDecoder.decode(rawTotal, StandardCharsets.UTF_8.name()) }
                    .getOrDefault(rawTotal)
                    .trim('"')
            } ?: return false

            val actualFen = runCatching {
                BigDecimal(totalAmountYuanStr.trim())
                    .multiply(BigDecimal(100))
                    .stripTrailingZeros()
                    .intValueExact()
            }.getOrNull() ?: return false

            return actualFen == expectedAmountFen
        }
    }
}
