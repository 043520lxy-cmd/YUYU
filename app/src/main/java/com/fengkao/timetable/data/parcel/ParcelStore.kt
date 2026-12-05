package com.fengkao.timetable.data.parcel

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fengkao.timetable.data.local.Crypto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 敏感字段加解密桥接接口：默认使用项目现有的 Android Keystore AES-GCM (`Crypto.kt`)，
 * 同时允许纯 JVM 单元测试注入内存加解密器。
 */
interface ParcelCipher {
    fun encrypt(plain: String): String
    fun decrypt(encoded: String): String
}

object KeystoreParcelCipher : ParcelCipher {
    override fun encrypt(plain: String): String = Crypto.encrypt(plain)
    override fun decrypt(encoded: String): String = Crypto.decrypt(encoded)
}

private val Context.parcelDataStore: DataStore<Preferences> by preferencesDataStore(name = "parcel_store")

/**
 * 校园快递本地持久化存储（100% Local-First）。
 *
 * 负责持久化：
 * - 包裹列表（敏感单号/取件码本地加密保护，严禁上传任何外部服务）
 * - 用户自定义驿站别名映射
 * - 手动已取件锁定记录
 * - 同步运行日志（保留最近 [MAX_SYNC_LOGS] = 100 条状态摘要）
 * - 数据源同步开关与外部平台加密凭据（Cookie / Token / 手机号）
 */
class ParcelStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: ParcelCipher = KeystoreParcelCipher,
) {
    constructor(context: Context) : this(context.applicationContext.parcelDataStore, KeystoreParcelCipher)

    private object Keys {
        val parcelsEnc = stringPreferencesKey("parcels_enc")
        val parcelsPlainFallback = stringPreferencesKey("parcels_json")
        val stationAliases = stringPreferencesKey("station_aliases_json")
        val manualPickups = stringPreferencesKey("manual_pickups_json")
        val syncLogs = stringPreferencesKey("sync_logs_json")
        val accounts = stringPreferencesKey("accounts_json")
        val credentialsMap = stringPreferencesKey("credentials_enc_map_json")
        val backgroundSyncEnabled = booleanPreferencesKey("background_sync_enabled")
        val autoRefreshTimes = stringPreferencesKey("auto_refresh_times_json")
        val xiaomiBaselineDone = booleanPreferencesKey("xiaomi_baseline_done")
        val lastSyncAt = longPreferencesKey("last_sync_at")
        val identityPrefs = stringPreferencesKey("identity_code_prefs_json")
    }

    val parcelsFlow: Flow<List<ParcelRecord>> = dataStore.data.map { prefs ->
        decodeParcels(prefs)
    }

    val stationAliasesFlow: Flow<Map<String, String>> = dataStore.data.map { prefs ->
        decodeStringMap(prefs[Keys.stationAliases])
    }

    val manualPickupsFlow: Flow<List<ManualPickupMark>> = dataStore.data.map { prefs ->
        decodeList(prefs[Keys.manualPickups], ManualPickupMark.serializer())
    }

    val syncLogsFlow: Flow<List<ParcelSyncLog>> = dataStore.data.map { prefs ->
        decodeList(prefs[Keys.syncLogs], ParcelSyncLog.serializer())
    }

    val accountsFlow: Flow<List<ParcelAccount>> = dataStore.data.map { prefs ->
        decodeList(prefs[Keys.accounts], ParcelAccount.serializer())
    }

    /** 后台定时物流检查与到站/派送提醒开关（默认开启，绑定任意同步平台后生效） */
    val backgroundSyncEnabledFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.backgroundSyncEnabled] ?: true
    }

    /** 每日定时自动刷新时间点列表（未自定义时默认为 00:00、09:30、11:30、15:30、17:00、19:00） */
    val autoRefreshTimesFlow: Flow<List<ParcelRefreshTime>> = dataStore.data.map { prefs ->
        decodeAutoRefreshTimes(prefs[Keys.autoRefreshTimes])
    }

    val xiaomiBaselineDoneFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[Keys.xiaomiBaselineDone] ?: false
    }

    val identityPrefsFlow: Flow<IdentityCodePrefs> = dataStore.data.map { prefs ->
        decodeIdentityPrefs(prefs[Keys.identityPrefs])
    }

    suspend fun parcels(): List<ParcelRecord> = parcelsFlow.first()

    suspend fun saveParcels(records: List<ParcelRecord>) {
        val rawJson = json.encodeToString(ListSerializer(ParcelRecord.serializer()), records)
        dataStore.edit { prefs ->
            val encrypted = runCatching { cipher.encrypt(rawJson) }.getOrNull()
            if (encrypted != null) {
                prefs[Keys.parcelsEnc] = encrypted
                prefs.remove(Keys.parcelsPlainFallback)
            } else {
                prefs[Keys.parcelsPlainFallback] = rawJson
                prefs.remove(Keys.parcelsEnc)
            }
        }
    }

    suspend fun stationAliases(): Map<String, String> = stationAliasesFlow.first()

    suspend fun setStationAlias(rawStation: String, canonicalStation: String) {
        val key = rawStation.trim()
        val target = canonicalStation.trim()
        if (key.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodeStringMap(prefs[Keys.stationAliases]).toMutableMap()
            if (target.isEmpty()) {
                current.remove(key)
            } else {
                current[key] = target
            }
            if (current.isEmpty()) prefs.remove(Keys.stationAliases)
            else prefs[Keys.stationAliases] = json.encodeToString(stringMapSerializer, current)
        }
    }

    suspend fun removeStationAlias(rawStation: String) {
        setStationAlias(rawStation, "")
    }

    suspend fun manualPickups(): List<ManualPickupMark> = manualPickupsFlow.first()

    suspend fun recordManualPickup(mark: ManualPickupMark) {
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.manualPickups], ManualPickupMark.serializer())
                .filterNot { it.recordId == mark.recordId || (mark.trackingNo != null && it.trackingNo == mark.trackingNo) }
            val next = (listOf(mark) + current).take(MAX_MANUAL_MARKS)
            prefs[Keys.manualPickups] = json.encodeToString(ListSerializer(ManualPickupMark.serializer()), next)
        }
    }

    suspend fun removeManualPickup(
        recordId: String,
        trackingNo: String? = null,
        platformOrderId: String? = null,
    ) {
        val normTrackingNo = ParcelNormalizer.normalizeTrackingNo(trackingNo)
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.manualPickups], ManualPickupMark.serializer())
            val next = current.filterNot { mark ->
                mark.recordId == recordId ||
                    (platformOrderId != null && (mark.recordId == platformOrderId || mark.platformOrderId == platformOrderId)) ||
                    (normTrackingNo != null && ParcelNormalizer.normalizeTrackingNo(mark.trackingNo) == normTrackingNo)
            }
            if (next.isEmpty()) prefs.remove(Keys.manualPickups)
            else prefs[Keys.manualPickups] = json.encodeToString(ListSerializer(ManualPickupMark.serializer()), next)
        }
    }

    suspend fun clearManualPickups(): Int {
        var cleared = 0
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.manualPickups], ManualPickupMark.serializer())
            cleared = current.size
            prefs.remove(Keys.manualPickups)
        }
        return cleared
    }

    /**
     * 追加一条同步摘要日志，严格保留最近 [MAX_SYNC_LOGS]（100）条记录（按时间倒序）。
     */
    suspend fun appendSyncLog(log: ParcelSyncLog) {
        appendSyncLogs(listOf(log))
    }

    suspend fun appendSyncLogs(logs: List<ParcelSyncLog>) {
        if (logs.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.syncLogs], ParcelSyncLog.serializer())
            val merged = (logs + current)
                .sortedByDescending { it.timestamp }
                .take(MAX_SYNC_LOGS)
            prefs[Keys.syncLogs] = json.encodeToString(ListSerializer(ParcelSyncLog.serializer()), merged)
        }
    }

    suspend fun clearSyncLogs() {
        dataStore.edit { it.remove(Keys.syncLogs) }
    }

    suspend fun isBackgroundSyncEnabled(): Boolean = backgroundSyncEnabledFlow.first()

    suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.backgroundSyncEnabled] = enabled }
    }

    suspend fun autoRefreshTimes(): List<ParcelRefreshTime> = autoRefreshTimesFlow.first()

    suspend fun setAutoRefreshTimes(times: List<ParcelRefreshTime>) {
        val normalized = ParcelRefreshTime.normalize(times)
        dataStore.edit { prefs ->
            prefs[Keys.autoRefreshTimes] = json.encodeToString(
                ListSerializer(ParcelRefreshTime.serializer()),
                normalized,
            )
        }
    }

    suspend fun resetAutoRefreshTimes() {
        dataStore.edit { it.remove(Keys.autoRefreshTimes) }
    }

    suspend fun isXiaomiBaselineDone(): Boolean = xiaomiBaselineDoneFlow.first()

    suspend fun setXiaomiBaselineDone(done: Boolean) {
        dataStore.edit { it[Keys.xiaomiBaselineDone] = done }
    }

    suspend fun setLastSyncAt(timestamp: Long) {
        dataStore.edit { it[Keys.lastSyncAt] = timestamp }
    }

    suspend fun updateIdentityPrefs(transform: (IdentityCodePrefs) -> IdentityCodePrefs) {
        dataStore.edit { prefs ->
            val current = decodeIdentityPrefs(prefs[Keys.identityPrefs])
            val next = transform(current)
            prefs[Keys.identityPrefs] = json.encodeToString(IdentityCodePrefs.serializer(), next)
        }
    }

    // ---------------------------------------------------------------- 账号与加密凭据（Cookie / Token / 手机号）

    suspend fun accounts(): List<ParcelAccount> = accountsFlow.first()

    /**
     * 保存外部账号元数据及敏感凭据（Cookie/Token 与明文手机号列表均经 Crypto.kt AES-GCM 加密落盘）。
     */
    suspend fun saveAccount(
        account: ParcelAccount,
        plainPhones: List<String>? = null,
        credentialSecret: String? = null,
    ) {
        dataStore.edit { prefs ->
            val encryptedPhones = plainPhones?.mapNotNull { phone ->
                phone.trim().takeIf { it.isNotEmpty() }?.let { cipher.encrypt(it) }
            } ?: account.encryptedPhones

            val updatedAccount = account.copy(encryptedPhones = encryptedPhones)
            val currentAccounts = decodeList(prefs[Keys.accounts], ParcelAccount.serializer()).toMutableList()
            val index = currentAccounts.indexOfFirst { it.id == updatedAccount.id }
            if (index >= 0) currentAccounts[index] = updatedAccount else currentAccounts += updatedAccount
            prefs[Keys.accounts] = json.encodeToString(ListSerializer(ParcelAccount.serializer()), currentAccounts)

            if (credentialSecret != null) {
                val credMap = decodeStringMap(prefs[Keys.credentialsMap]).toMutableMap()
                if (credentialSecret.isBlank()) {
                    credMap.remove(updatedAccount.id)
                } else {
                    credMap[updatedAccount.id] = cipher.encrypt(credentialSecret)
                }
                if (credMap.isEmpty()) prefs.remove(Keys.credentialsMap)
                else prefs[Keys.credentialsMap] = json.encodeToString(stringMapSerializer, credMap)
            }
        }
    }

    /** 解密读取指定账号的绑定手机号列表 */
    fun decryptAccountPhones(account: ParcelAccount): List<String> =
        account.encryptedPhones.mapNotNull { enc ->
            runCatching { cipher.decrypt(enc) }.getOrNull()?.takeIf { it.isNotBlank() }
        }

    /** 解密读取指定账号的 Cookie / Token 凭据 */
    suspend fun loadCredential(accountId: String): String? {
        val prefs = dataStore.data.first()
        val credMap = decodeStringMap(prefs[Keys.credentialsMap])
        val encrypted = credMap[accountId] ?: return null
        return runCatching { cipher.decrypt(encrypted) }.getOrNull()
    }

    suspend fun markAccountSessionExpired(source: ParcelSource, expired: Boolean) {
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.accounts], ParcelAccount.serializer())
            if (current.none { it.source == source }) return@edit
            val updated = current.map { acc ->
                if (acc.source == source) acc.copy(sessionExpired = expired) else acc
            }
            prefs[Keys.accounts] = json.encodeToString(ListSerializer(ParcelAccount.serializer()), updated)
        }
    }

    internal suspend fun markAccountSynced(
        accountId: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val acc = accounts().firstOrNull { it.id == accountId } ?: return
        saveAccount(account = acc.copy(sessionExpired = false, lastSyncAt = nowMillis))
    }

    suspend fun removeAccount(accountId: String) =
        removeAccountsWhere { it.id == accountId }

    suspend fun removeAccountsBySource(source: ParcelSource) =
        removeAccountsWhere { it.source == source }

    private suspend fun removeAccountsWhere(predicate: (ParcelAccount) -> Boolean) {
        dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.accounts], ParcelAccount.serializer())
            val removedIds = current.filter(predicate).mapTo(mutableSetOf()) { it.id }
            if (removedIds.isEmpty()) return@edit

            val kept = current.filterNot { it.id in removedIds }
            if (kept.isEmpty()) prefs.remove(Keys.accounts)
            else prefs[Keys.accounts] = json.encodeToString(ListSerializer(ParcelAccount.serializer()), kept)

            val credMap = decodeStringMap(prefs[Keys.credentialsMap]).toMutableMap()
            removedIds.forEach(credMap::remove)
            if (credMap.isEmpty()) prefs.remove(Keys.credentialsMap)
            else prefs[Keys.credentialsMap] = json.encodeToString(stringMapSerializer, credMap)
        }
    }

    private fun decodeIdentityPrefs(raw: String?): IdentityCodePrefs {
        if (raw.isNullOrBlank()) return IdentityCodePrefs()
        return runCatching {
            json.decodeFromString(IdentityCodePrefs.serializer(), raw)
        }.getOrDefault(IdentityCodePrefs())
    }

    private fun decodeAutoRefreshTimes(raw: String?): List<ParcelRefreshTime> {
        if (raw == null) return ParcelRefreshTime.DEFAULTS
        return runCatching {
            ParcelRefreshTime.normalize(
                json.decodeFromString(ListSerializer(ParcelRefreshTime.serializer()), raw)
            )
        }.getOrDefault(ParcelRefreshTime.DEFAULTS)
    }

    private fun decodeParcels(prefs: Preferences): List<ParcelRecord> {
        val encrypted = prefs[Keys.parcelsEnc]
        if (!encrypted.isNullOrBlank()) {
            val decrypted = runCatching { cipher.decrypt(encrypted) }.getOrNull()
            if (!decrypted.isNullOrBlank()) {
                return decodeList(decrypted, ParcelRecord.serializer())
            }
        }
        return decodeList(prefs[Keys.parcelsPlainFallback], ParcelRecord.serializer())
    }

    private fun <T> decodeList(raw: String?, elementSerializer: kotlinx.serialization.KSerializer<T>): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(elementSerializer), raw)
        }.getOrDefault(emptyList())
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(stringMapSerializer, raw)
        }.getOrDefault(emptyMap())
    }

    companion object {
        const val MAX_SYNC_LOGS: Int = 100
        private const val MAX_MANUAL_MARKS: Int = 500

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())
    }
}
