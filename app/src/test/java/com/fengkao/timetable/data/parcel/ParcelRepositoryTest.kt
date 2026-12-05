package com.fengkao.timetable.data.parcel

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class ParcelRepositoryTest {

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }

    private lateinit var store: ParcelStore

    private val testCipher = object : ParcelCipher {
        override fun encrypt(plain: String): String =
            "ENC:" + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        override fun decrypt(encoded: String): String {
            require(encoded.startsWith("ENC:")) { "Unencrypted payload" }
            return String(Base64.getDecoder().decode(encoded.removePrefix("ENC:")), Charsets.UTF_8)
        }
    }

    @Before
    fun setUp() {
        store = ParcelStore(InMemoryPreferencesDataStore(), testCipher)
    }

    @Test
    fun storeDefaults_logsCappedAt100_credentialsEncrypted() = runBlocking {
        store.saveAccount(
            account = ParcelAccount(
                id = "xm-1",
                source = ParcelSource.XIAOMI,
                displayName = "138****8000",
            ),
            plainPhones = listOf("13800138000", "13900139000"),
            credentialSecret = """{"serviceToken":"secret_token_123"}""",
        )

        val savedAccount = store.accounts().single()
        assertTrue(savedAccount.encryptedPhones.all { it.startsWith("ENC:") })
        assertEquals(listOf("13800138000", "13900139000"), store.decryptAccountPhones(savedAccount))
        assertEquals("""{"serviceToken":"secret_token_123"}""", store.loadCredential("xm-1"))

        val batchLogs = (1..125).map { idx ->
            ParcelSyncLog(
                timestamp = 1_000L + idx,
                source = ParcelSource.XIAOMI,
                outcome = SyncOutcome.SUCCESS,
                summary = "log-$idx",
                itemCount = idx,
            )
        }
        store.appendSyncLogs(batchLogs)
        val logs = store.syncLogsFlow.first()
        assertEquals(100, logs.size)
        assertEquals("log-125", logs.first().summary)
        assertEquals("log-26", logs.last().summary)
    }

    @Test
    fun repository_faultIsolationAndEndToEndFusionAndManualLock() = runBlocking {
        val baseTime = 1_760_000_000_000L

        val workingTaobaoProvider = object : ParcelSyncProvider {
            override val source = ParcelSource.TAOBAO
            override val displayName = "淘宝"
            override suspend fun isConfigured() = true
            override suspend fun sync() = ProviderSyncResult.Success(
                parcels = listOf(
                    ParcelRecord(
                        id = "tb-order-1",
                        trackingNo = "YT7512345678821",
                        title = "人体工学护腰靠垫",
                        status = ParcelStatus.IN_TRANSIT,
                        sources = setOf(ParcelSource.TAOBAO),
                        updatedAt = baseTime,
                    )
                ),
                summary = "抓取到 1 笔在途订单",
            )
        }

        val failingJdProvider = object : ParcelSyncProvider {
            override val source = ParcelSource.JD
            override val displayName = "京东"
            override suspend fun isConfigured() = true
            override suspend fun sync(): ProviderSyncResult {
                throw IllegalStateException("模拟京东接口滑块超时")
            }
        }

        val repo = ParcelRepository(store, listOf(workingTaobaoProvider, failingJdProvider))

        // 1. 并发同步：京东抛异常不阻断淘宝数据入库
        val report = repo.syncAll(nowMillis = baseTime + 1_000L)
        assertEquals(listOf(ParcelSource.TAOBAO), report.syncedSources)
        assertEquals(1, report.totalParcels)
        assertEquals(2, store.syncLogsFlow.first().size)

        // 2. 合并一条仅含运单后四位尾号的取件记录：自动跨源融合并流转为 PENDING_PICKUP
        val ingested = repo.upsertRecord(
            ParcelRecord(
                id = "pickup-tail-8821",
                trackingTail = "8821",
                pickupCode = "3-2-1048",
                station = "南区菜鸟驿站",
                status = ParcelStatus.PENDING_PICKUP,
                sources = setOf(ParcelSource.MANUAL),
                pickupSource = ParcelSource.MANUAL,
                updatedAt = baseTime + 5_000L,
            )
        )
        assertEquals("YT7512345678821", ingested.trackingNo)
        assertEquals("人体工学护腰靠垫", ingested.title)
        assertEquals("3-2-1048", ingested.pickupCode)
        assertEquals("南区菜鸟驿站", ingested.station)
        assertEquals(ParcelStatus.PENDING_PICKUP, ingested.status)

        // 3. 用户手动标记「已取件」，随后淘宝再次同步旧的在途状态，不应回滚
        assertTrue(repo.markPickedUp(ingested.id, nowMillis = baseTime + 10_000L))
        repo.syncAll(nowMillis = baseTime + 20_000L)

        val finalRecord = store.parcels().single()
        assertEquals(ParcelStatus.PICKED_UP, finalRecord.status)
        assertTrue(finalRecord.manualPickedUp)

        // 4. 删除该已取件记录后再次同步：防复活屏蔽仍拦截入库，且日志明确提示「已忽略 1 笔手动已取屏蔽记录」
        assertTrue(repo.deleteParcel(finalRecord.id))
        assertTrue(store.parcels().isEmpty())
        val blockedReport = repo.syncAll(nowMillis = baseTime + 30_000L)
        assertEquals(0, blockedReport.totalParcels)
        assertTrue(store.parcels().isEmpty())
        val blockedTbLog = blockedReport.logs.first { it.source == ParcelSource.TAOBAO }
        assertTrue(
            "Expected manual-pickup skip hint in sync log: ${blockedTbLog.summary}",
            blockedTbLog.summary.contains("已忽略 1 笔手动已取屏蔽记录"),
        )

        // 5. 重置「已取件防复活屏蔽」后再同步：在途包裹立即重新拉回且日志不再提示屏蔽
        val cleared = repo.clearManualPickups()
        assertEquals(1, cleared)
        assertTrue(store.manualPickups().isEmpty())
        val restoredReport = repo.syncAll(nowMillis = baseTime + 40_000L)
        assertEquals(1, restoredReport.totalParcels)
        assertEquals("人体工学护腰靠垫", store.parcels().single().title)
        assertEquals(ParcelStatus.IN_TRANSIT, store.parcels().single().status)
        val restoredTbLog = restoredReport.logs.first { it.source == ParcelSource.TAOBAO }
        assertFalse(restoredTbLog.summary.contains("已忽略"))
    }
}
