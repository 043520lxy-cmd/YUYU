package com.fengkao.timetable.data.laundry

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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
import java.util.UUID

interface LaundryCipher {
    fun encrypt(plain: String): String
    fun decrypt(encoded: String): String
}

object KeystoreLaundryCipher : LaundryCipher {
    override fun encrypt(plain: String): String = Crypto.encrypt(plain)
    override fun decrypt(encoded: String): String = Crypto.decrypt(encoded)
}

private val Context.laundryDataStore: DataStore<Preferences> by preferencesDataStore(name = "laundry_store")

/**
 * 智慧笑联本地持久化存储（DataStore + Android Keystore AES-GCM）。
 * 密码绝不落盘，仅加密保存令牌与订单缓存。
 */
class LaundryStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: LaundryCipher = KeystoreLaundryCipher,
) {
    constructor(context: Context) : this(context.applicationContext.laundryDataStore, KeystoreLaundryCipher)

    private object Keys {
        val uniqueId = stringPreferencesKey("unique_id")
        val tokensEnc = stringPreferencesKey("tokens_enc")
        val authStateJson = stringPreferencesKey("auth_state_json")
        val devicesJson = stringPreferencesKey("devices_json")
        val ordersEnc = stringPreferencesKey("orders_enc")
        val reminderPrefsJson = stringPreferencesKey("reminder_prefs_json")
        val selectedBuildingMap = stringPreferencesKey("selected_building_map_json")
    }

    val devicesFlow: Flow<List<LaundryDevice>> = dataStore.data.map { prefs ->
        decodeList(prefs[Keys.devicesJson], LaundryDevice.serializer())
    }

    val ordersFlow: Flow<List<LaundryOrder>> = dataStore.data.map { prefs ->
        decodeEncryptedOrders(prefs[Keys.ordersEnc])
    }

    val reminderPrefsFlow: Flow<LaundryReminderPrefs> = dataStore.data.map { prefs ->
        prefs[Keys.reminderPrefsJson]?.let { raw ->
            runCatching { json.decodeFromString(LaundryReminderPrefs.serializer(), raw) }.getOrNull()
        } ?: LaundryReminderPrefs()
    }

    val authStateFlow: Flow<LaundryAuthState> = dataStore.data.map { prefs ->
        prefs[Keys.authStateJson]?.let { raw ->
            runCatching { json.decodeFromString(LaundryAuthState.serializer(), raw) }.getOrNull()
        } ?: LaundryAuthState()
    }

    suspend fun getOrCreateUniqueId(): String {
        val existing = dataStore.data.first()[Keys.uniqueId]
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "")
        dataStore.edit { it[Keys.uniqueId] = generated }
        return generated
    }

    suspend fun loadTokens(): LaundryTokens {
        val encoded = dataStore.data.first()[Keys.tokensEnc] ?: return LaundryTokens()
        val plain = runCatching { cipher.decrypt(encoded) }.getOrNull() ?: return LaundryTokens()
        return runCatching { json.decodeFromString(LaundryTokens.serializer(), plain) }.getOrDefault(LaundryTokens())
    }

    suspend fun saveTokens(tokens: LaundryTokens) {
        val plain = json.encodeToString(LaundryTokens.serializer(), tokens)
        val encrypted = cipher.encrypt(plain)
        dataStore.edit { it[Keys.tokensEnc] = encrypted }
    }

    suspend fun authState(): LaundryAuthState = authStateFlow.first()

    suspend fun saveAuthState(state: LaundryAuthState) {
        val raw = json.encodeToString(LaundryAuthState.serializer(), state)
        dataStore.edit { it[Keys.authStateJson] = raw }
    }

    suspend fun devices(): List<LaundryDevice> = devicesFlow.first()

    suspend fun saveDevices(devices: List<LaundryDevice>) {
        val raw = json.encodeToString(ListSerializer(LaundryDevice.serializer()), devices)
        dataStore.edit { it[Keys.devicesJson] = raw }
    }

    suspend fun orders(): List<LaundryOrder> = ordersFlow.first()

    suspend fun saveOrders(orders: List<LaundryOrder>) {
        val capped = orders.sortedByDescending { it.createdAtMillis }.take(MAX_ORDERS)
        val raw = json.encodeToString(ListSerializer(LaundryOrder.serializer()), capped)
        val encrypted = cipher.encrypt(raw)
        dataStore.edit { it[Keys.ordersEnc] = encrypted }
    }

    suspend fun reminderPrefs(): LaundryReminderPrefs = reminderPrefsFlow.first()

    suspend fun saveReminderPrefs(prefs: LaundryReminderPrefs) {
        val normalized = prefs.copy(preNotifyMinutes = prefs.preNotifyMinutes.coerceIn(0, 15))
        val raw = json.encodeToString(LaundryReminderPrefs.serializer(), normalized)
        dataStore.edit { it[Keys.reminderPrefsJson] = raw }
    }

    suspend fun selectedBuildingId(type: LaundryDeviceType): Long? {
        val map = decodeLongMap(dataStore.data.first()[Keys.selectedBuildingMap])
        return map[type.apiCode.toString()]
    }

    suspend fun saveSelectedBuildingId(type: LaundryDeviceType, buildingId: Long) {
        val current = decodeLongMap(dataStore.data.first()[Keys.selectedBuildingMap]).toMutableMap()
        current[type.apiCode.toString()] = buildingId
        val raw = json.encodeToString(MapSerializer(String.serializer(), Long.serializer()), current)
        dataStore.edit { it[Keys.selectedBuildingMap] = raw }
    }

    suspend fun clearSession() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.tokensEnc)
            prefs.remove(Keys.devicesJson)
            prefs.remove(Keys.ordersEnc)
            prefs.remove(Keys.selectedBuildingMap)
            prefs[Keys.authStateJson] = json.encodeToString(LaundryAuthState.serializer(), LaundryAuthState())
        }
    }

    private fun decodeEncryptedOrders(encoded: String?): List<LaundryOrder> {
        if (encoded.isNullOrBlank()) return emptyList()
        val plain = runCatching { cipher.decrypt(encoded) }.getOrNull() ?: return emptyList()
        return decodeList(plain, LaundryOrder.serializer())
    }

    private fun decodeLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), Long.serializer()), raw)
        }.getOrDefault(emptyMap())
    }

    private fun <T> decodeList(raw: String?, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(serializer), raw)
        }.getOrDefault(emptyList())
    }

    companion object {
        const val MAX_ORDERS = 200
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
