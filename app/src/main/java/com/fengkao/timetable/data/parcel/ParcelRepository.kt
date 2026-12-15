package com.fengkao.timetable.data.parcel

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 多源同步汇总结果。
 */
data class ParcelBatchSyncReport(
    val syncedSources: List<ParcelSource>,
    val logs: List<ParcelSyncLog>,
    val totalParcels: Int,
)

/**
 * 校园快递核心仓库：负责多源并发调度、去重合并与本地状态流转。
 */
class ParcelRepository(
    val store: ParcelStore,
    initialProviders: List<ParcelSyncProvider> = emptyList(),
    private val onParcelsChanged: (() -> Unit)? = null,
) {
    constructor(context: Context) : this(ParcelStore(context))

    private suspend fun persistParcels(records: List<ParcelRecord>) {
        store.saveParcels(records)
        onParcelsChanged?.invoke()
    }

    private val providers = CopyOnWriteArrayList(initialProviders)
    private val writeMutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)

    val isSyncingFlow: StateFlow<Boolean> = _isSyncing.asStateFlow()

    val parcelsFlow: Flow<List<ParcelRecord>> = store.parcelsFlow

    val syncLogsFlow: Flow<List<ParcelSyncLog>> = store.syncLogsFlow

    val manualPickupsFlow: Flow<List<ManualPickupMark>> = store.manualPickupsFlow

    fun registerProvider(provider: ParcelSyncProvider) {
        providers.removeAll { it.source == provider.source }
        providers.add(provider)
    }

    fun registeredProviders(): List<ParcelSyncProvider> = providers.toList()

    /**
     * 并发调度所有已启用且已配置的同步提供者。
     * 单个平台异常或登录过期不会阻断其他平台结果合并落盘。
     */
    suspend fun syncAll(nowMillis: Long = System.currentTimeMillis()): ParcelBatchSyncReport =
        withContext(Dispatchers.IO) {
            val activeProviders = supervisorScope {
                providers.map { provider ->
                    async {
                        if (runCatching { provider.isConfigured() }.getOrDefault(false)) provider else null
                    }
                }.awaitAll().filterNotNull()
            }
            if (activeProviders.isEmpty()) {
                return@withContext ParcelBatchSyncReport(
                    syncedSources = emptyList(),
                    logs = emptyList(),
                    totalParcels = store.parcels().size,
                )
            }

            _isSyncing.value = true
            try {
                val results: List<Pair<ParcelSyncProvider, ProviderSyncResult>> = supervisorScope {
                    activeProviders.map { provider ->
                        async {
                            val res = try {
                                provider.sync()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                ProviderSyncResult.Failure(
                                    summary = "${provider.displayName}同步异常：${t.message ?: t::class.simpleName}",
                                )
                            }
                            provider to res
                        }
                    }.awaitAll()
                }

                writeMutex.withLock {
                    val incomingRecords = mutableListOf<ParcelRecord>()
                    val logs = mutableListOf<ParcelSyncLog>()
                    val syncedSources = mutableListOf<ParcelSource>()

                    for ((provider, result) in results) {
                        when (result) {
                            is ProviderSyncResult.Success -> {
                                incomingRecords += result.parcels
                                syncedSources += provider.source
                                store.markAccountSessionExpired(provider.source, false)
                                logs += ParcelSyncLog(
                                    timestamp = nowMillis,
                                    source = provider.source,
                                    outcome = SyncOutcome.SUCCESS,
                                    summary = result.summary,
                                    itemCount = result.parcels.size,
                                )
                            }
                            is ProviderSyncResult.PartialSuccess -> {
                                incomingRecords += result.parcels
                                syncedSources += provider.source
                                store.markAccountSessionExpired(provider.source, false)
                                logs += ParcelSyncLog(
                                    timestamp = nowMillis,
                                    source = provider.source,
                                    outcome = SyncOutcome.PARTIAL,
                                    summary = result.summary,
                                    itemCount = result.parcels.size,
                                )
                            }
                            is ProviderSyncResult.NeedLogin -> {
                                store.markAccountSessionExpired(provider.source, true)
                                logs += ParcelSyncLog(
                                    timestamp = nowMillis,
                                    source = provider.source,
                                    outcome = SyncOutcome.NEED_LOGIN,
                                    summary = result.summary,
                                    itemCount = 0,
                                )
                            }
                            is ProviderSyncResult.Failure -> {
                                logs += ParcelSyncLog(
                                    timestamp = nowMillis,
                                    source = provider.source,
                                    outcome = SyncOutcome.FAILURE,
                                    summary = result.summary,
                                    itemCount = 0,
                                )
                            }
                        }
                    }

                    val rawExisting = store.parcels()
                    val aliases = store.stationAliases()
                    val manualMarks = store.manualPickups()
                    var existing = pruneStalePddOrderPlaceholders(rawExisting, nowMillis)
                    var completePddSuccess: ProviderSyncResult.Success? = null
                    for ((provider, result) in results) {
                        if (result !is ProviderSyncResult.Success) continue
                        when (provider.source) {
                            ParcelSource.PDD -> {
                                existing = reconcileStaleUnshippedPlaceholders(existing, ParcelSource.PDD, result.parcels)
                                if (!result.listTruncated) {
                                    completePddSuccess = result
                                }
                            }
                            ParcelSource.TAOBAO, ParcelSource.JD ->
                                existing = reconcileStaleUnshippedPlaceholders(existing, provider.source, result.parcels)
                            else -> Unit
                        }
                    }

                    val parcelsBySource = LinkedHashMap<ParcelSource, List<ParcelRecord>>()
                    for ((provider, result) in results) {
                        val fetched = when (result) {
                            is ProviderSyncResult.Success -> result.parcels
                            is ProviderSyncResult.PartialSuccess -> result.parcels
                            is ProviderSyncResult.NeedLogin, is ProviderSyncResult.Failure -> emptyList()
                        }
                        if (fetched.isNotEmpty()) {
                            parcelsBySource[provider.source] = fetched
                        }
                    }

                    val filteredIncoming = filterIncomingForActiveSync(
                        existing = existing,
                        incoming = incomingRecords,
                        stationAliases = aliases,
                        manualPickups = manualMarks,
                    )
                    var merged = if (filteredIncoming.isNotEmpty()) {
                        ParcelMerger.mergeAll(existing, filteredIncoming, aliases, manualMarks)
                    } else {
                        existing
                    }
                    val pddArchivedCount = completePddSuccess?.let { pddSuccess ->
                        val (transitioned, count) = transitionDisappearedPendingPddToPickedUp(
                            records = merged,
                            freshPddParcels = pddSuccess.parcels,
                            nowMillis = nowMillis,
                        )
                        merged = transitioned
                        count
                    } ?: 0

                    if (filteredIncoming.isNotEmpty() || merged != rawExisting) {
                        persistParcels(merged)
                    }

                    val finalLogs = logs.map { log ->
                        val fetched = parcelsBySource[log.source].orEmpty()
                        val skipped = countSkippedByManualPickup(
                            existing = existing,
                            incoming = fetched,
                            stationAliases = aliases,
                            manualPickups = manualMarks,
                        )
                        val notes = buildList {
                            if (log.source == ParcelSource.PDD && pddArchivedCount > 0) {
                                add("自动归档已取 $pddArchivedCount 笔")
                            }
                            if (skipped > 0) {
                                add("已忽略 $skipped 笔手动已取屏蔽记录")
                            }
                        }
                        if (notes.isNotEmpty()) {
                            log.copy(summary = "${log.summary}，${notes.joinToString("，")}")
                        } else {
                            log
                        }
                    }

                    store.appendSyncLogs(finalLogs)
                    store.setLastSyncAt(nowMillis)
                    ParcelBatchSyncReport(
                        syncedSources = syncedSources,
                        logs = finalLogs,
                        totalParcels = merged.size,
                    )
                }
            } finally {
                _isSyncing.value = false
            }
        }

    /**
     * 手动录入或合并单条包裹记录。
     */
    suspend fun upsertRecord(record: ParcelRecord): ParcelRecord = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val existing = store.parcels()
            val aliases = store.stationAliases()
            val manualMarks = store.manualPickups()
            val (nextList, mergedTarget) = ParcelMerger.mergeOne(
                existing = existing,
                incoming = record,
                stationAliases = aliases,
                manualPickups = manualMarks,
            )
            persistParcels(nextList)
            mergedTarget
        }
    }

    /**
     * 手动将包裹标记为「已取件」并写入锁定记录，防止后续同步将其回滚为待取件。
     */
    suspend fun markPickedUp(recordId: String, nowMillis: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                val current = store.parcels().toMutableList()
                val index = current.indexOfFirst { it.id == recordId }
                if (index < 0) return@withLock false

                val target = current[index]
                val aliases = store.stationAliases()
                val updated = target.copy(
                    status = ParcelStatus.PICKED_UP,
                    manualPickedUp = true,
                    updatedAt = maxOf(target.updatedAt, nowMillis),
                )
                current[index] = updated
                persistParcels(current)
                store.recordManualPickup(buildManualPickupMark(updated, aliases, nowMillis))
                true
            }
        }

    /**
     * 取消手动已取件锁定，恢复为待取件（有取件码时）或运输中。
     */
    suspend fun restoreFromPickedUp(recordId: String, nowMillis: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                val current = store.parcels().toMutableList()
                val index = current.indexOfFirst { it.id == recordId }
                if (index < 0) return@withLock false

                val target = current[index]
                val restoredStatus = if (target.pickupCode != null) {
                    ParcelStatus.PENDING_PICKUP
                } else {
                    ParcelStatus.IN_TRANSIT
                }
                current[index] = target.copy(
                    status = restoredStatus,
                    manualPickedUp = false,
                    updatedAt = maxOf(target.updatedAt, nowMillis),
                )
                persistParcels(current)
                store.removeManualPickup(
                    recordId = target.id,
                    trackingNo = target.trackingNo,
                    platformOrderId = ParcelMerger.effectivePlatformOrderId(target),
                )
                true
            }
        }

    suspend fun deleteParcel(recordId: String): Boolean = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val current = store.parcels()
            val target = current.firstOrNull { it.id == recordId } ?: return@withLock false
            val next = current.filterNot { it.id == recordId }
            persistParcels(next)
            // 已取件记录被手动删除后写入防复活标记，避免外部源再次同步把它重新灌回列表
            if (target.status == ParcelStatus.PICKED_UP) {
                val aliases = store.stationAliases()
                store.recordManualPickup(buildManualPickupMark(target, aliases, System.currentTimeMillis()))
            }
            true
        }
    }

    /**
     * 一键清空「已取件」归档记录（不影响待取件与运输中包裹），并记录防复活标记避免云端同步再次灌回。
     */
    suspend fun clearPickedUpParcels(): Int = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val current = store.parcels()
            val pickedUp = current.filter { it.status == ParcelStatus.PICKED_UP }
            if (pickedUp.isEmpty()) return@withLock 0
            val next = current.filterNot { it.status == ParcelStatus.PICKED_UP }
            persistParcels(next)
            val aliases = store.stationAliases()
            val now = System.currentTimeMillis()
            for (rec in pickedUp) {
                store.recordManualPickup(buildManualPickupMark(rec, aliases, now))
            }
            pickedUp.size
        }
    }

    private fun buildManualPickupMark(
        record: ParcelRecord,
        aliases: Map<String, String>,
        markedAt: Long,
    ): ManualPickupMark = ManualPickupMark(
        recordId = record.id,
        trackingNo = record.trackingNo,
        normalizedStation = ParcelNormalizer.normalizeStation(record.station, aliases),
        pickupCode = record.pickupCode,
        markedAt = markedAt,
        platformOrderId = ParcelMerger.effectivePlatformOrderId(record),
    )

    /**
     * 重置本地「已取件防复活屏蔽」记录，使之前误标记已取并删除的在途包裹可经由下次同步重新拉回。
     */
    suspend fun clearManualPickups(): Int = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            store.clearManualPickups()
        }
    }

    companion object {
        private const val STALE_PDD_PLACEHOLDER_AGE_MS = PARCEL_ACTIVE_WINDOW_MS
        private val JD_COMPLETED_TRACE_REGEX = Regex("(?:订单|交易|配送)已完成(?![\\u4e00-\\u9fa5])")

        /**
         * 清理旧版本误入库的超 45 天纯云端陈旧占位/错判记录，以及旧版京东把纯数字订单号当单号入库的幽灵记录
         * （绝不误删手工录入、短信/通知、含真实商品名或真运单号的正常包裹）。
         */
        internal fun pruneStalePddOrderPlaceholders(
            existing: List<ParcelRecord>,
            nowMillis: Long,
        ): List<ParcelRecord> = existing.filterNot { rec ->
            val isPureCloud = rec.sources.isNotEmpty() && rec.sources.all {
                it in setOf(ParcelSource.PDD, ParcelSource.JD, ParcelSource.TAOBAO, ParcelSource.XIAOMI)
            }
            if (!isPureCloud) return@filterNot false

            // 0. 旧版京东 Bug 遗留的纯数字订单号幽灵卡（无商品名、无取件码、无驿站、仅纯数字 orderId 充当运单号）
            val isBrokenJdOrderIdGhost = rec.sources == setOf(ParcelSource.JD) &&
                rec.title.isNullOrBlank() &&
                rec.pickupCode.isNullOrBlank() &&
                rec.station.isNullOrBlank() &&
                !rec.trackingNo.isNullOrBlank() &&
                rec.trackingNo.all(Char::isDigit)
            if (isBrokenJdOrderIdGhost) return@filterNot true

            if (rec.manualPickedUp) return@filterNot false

            // 1. 纯拼多多超过 45 天的旧在途/占位记录（已取件记录保留在「已取件」归档中，交由用户手动管理）
            if (rec.sources == setOf(ParcelSource.PDD) && rec.status != ParcelStatus.PICKED_UP) {
                val pddOrderKey = ParcelMerger.effectivePlatformOrderId(rec)
                    ?.takeIf { it.startsWith("pdd_order_") }
                if (pddOrderKey != null) {
                    val orderSn = pddOrderKey.removePrefix("pdd_order_")
                    val createdMs = PddWebCaptureParser.parseOrderSnDateMillis(orderSn)
                    if (createdMs != null && (nowMillis - createdMs) > STALE_PDD_PLACEHOLDER_AGE_MS) {
                        return@filterNot true
                    }
                }
            }

            // 2. 纯云端超过 45 天未更新的陈旧在途记录，或文案已明确写明签收/完成/Accomplish 的错判在途单
            if (rec.status != ParcelStatus.PICKED_UP) {
                val staleUpdated = rec.updatedAt > 0L && (nowMillis - rec.updatedAt) > STALE_PDD_PLACEHOLDER_AGE_MS
                val traceLower = rec.latestTrace.orEmpty().lowercase()
                val completedJdTrace = rec.sources == setOf(ParcelSource.JD) &&
                    traceLower.isNotBlank() &&
                    (traceLower == "已完成" ||
                        traceLower.contains("已签收") ||
                        traceLower.contains("感谢您在京东购物") ||
                        traceLower.contains("已自提") ||
                        traceLower.contains("accomplish") ||
                        traceLower.contains("completed") ||
                        JD_COMPLETED_TRACE_REGEX.containsMatchIn(traceLower))
                val completedPddTrace = rec.sources == setOf(ParcelSource.PDD) &&
                    rec.pickupCode == null &&
                    traceLower.isNotBlank() &&
                    (traceLower.contains("已签收") ||
                        traceLower.contains("本人签收") ||
                        traceLower.contains("签收人") ||
                        traceLower.contains("已取件") ||
                        traceLower.contains("已妥投") ||
                        traceLower.contains("交易成功") ||
                        traceLower.contains("已确认收货") ||
                        traceLower.contains("待评价"))
                if (staleUpdated || completedJdTrace || completedPddTrace) {
                    return@filterNot true
                }
            }

            false
        }

        /**
         * 拼多多完成一次完整、未截断的「待收货」同步后，若本地某条纯拼多多「待取件」包裹已完全离开拼多多待收货列表
         * （例如取件并点击确认收货，或签收后被平台直接移出 type=3），将其就地平滑流转为「已取件」归档而非硬删除：
         * - 保留商品名、封面、驿站与取件码（支持已取件卡片展示删除线取件码与「恢复待取」）；
         * - 已经处于「已取件」的记录永久保留，绝不因后续刷新被清理；
         * - 尚未到站的普通「运输中」记录、多源融合记录与手动已取记录均保持原样，避免翻页/网络抖动误判。
         */
        internal fun transitionDisappearedPendingPddToPickedUp(
            records: List<ParcelRecord>,
            freshPddParcels: List<ParcelRecord>,
            nowMillis: Long,
        ): Pair<List<ParcelRecord>, Int> {
            val freshIds = freshPddParcels
                .flatMap { listOfNotNull(it.id, ParcelMerger.effectivePlatformOrderId(it)) }
                .toHashSet()
            val freshTrackings = freshPddParcels
                .mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }
                .toHashSet()
            var transitionedCount = 0
            val updated = records.map { rec ->
                if (rec.sources != setOf(ParcelSource.PDD) ||
                    rec.manualPickedUp ||
                    rec.status != ParcelStatus.PENDING_PICKUP
                ) {
                    return@map rec
                }
                val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                val orderKey = ParcelMerger.effectivePlatformOrderId(rec)
                val stillPresent = rec.id in freshIds ||
                    (orderKey != null && orderKey in freshIds) ||
                    (normNo != null && normNo in freshTrackings)
                if (stillPresent) {
                    rec
                } else {
                    transitionedCount++
                    rec.copy(
                        status = ParcelStatus.PICKED_UP,
                        deliveryStage = DeliveryStage.SIGNED,
                        updatedAt = maxOf(rec.updatedAt, nowMillis),
                    )
                }
            }
            return updated to transitionedCount
        }

        /**
         * 淘宝/京东完成一次完整成功的同步后，清理本地已取消/已失效的纯平台无单号「未发货」占位记录，
         * 避免未发货取消单或历史分叉残留一直滞留在列表里。
         */
        internal fun reconcileStaleUnshippedPlaceholders(
            existing: List<ParcelRecord>,
            source: ParcelSource,
            freshParcels: List<ParcelRecord>,
        ): List<ParcelRecord> {
            val freshOrderKeys = freshParcels
                .flatMap { listOfNotNull(it.id, ParcelMerger.effectivePlatformOrderId(it)) }
                .toHashSet()
            return existing.filterNot { rec ->
                if (rec.sources != setOf(source) || rec.manualPickedUp) return@filterNot false
                if (rec.trackingNo != null || rec.deliveryStage != DeliveryStage.UNSHIPPED) return@filterNot false
                val orderKey = ParcelMerger.effectivePlatformOrderId(rec) ?: return@filterNot false
                orderKey !in freshOrderKeys && rec.id !in freshOrderKeys
            }
        }

        /**
         * 仅拉取在途/待取件包裹的仓库级兜底过滤：
         * - 若某条远端记录命中已记录的 `manualPickups`（用户已标记已取并清空/删除），且当前已不在 `existing` 列表中，
         *   一律丢弃，严禁重新复活塞回「已取件」；
         * - 远端返回的已签收（PICKED_UP）绝不作为新包裹灌入「已取件」，仅当命中本地原本就在追踪中的活跃包裹时才放行，
         *   以便自动将旧的在途/待取状态流转结束。
         */
        private class LocalParcelIndex(existing: List<ParcelRecord>) {
            private val ids = existing
                .flatMap { listOfNotNull(it.id, ParcelMerger.effectivePlatformOrderId(it)) }
                .toHashSet()
            private val rawJdOrderIds = existing
                .mapNotNull(ParcelMerger::extractRawJdOrderId)
                .toHashSet()
            private val trackings = existing
                .mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }
                .toHashSet()

            fun contains(
                rec: ParcelRecord,
                normNo: String?,
                recOrderId: String?,
                recRawJdOrderId: String?,
            ): Boolean = rec.id in ids ||
                (recOrderId != null && recOrderId in ids) ||
                (normNo != null && (normNo in trackings || normNo in rawJdOrderIds)) ||
                (recRawJdOrderId != null && recRawJdOrderId in trackings)
        }

        internal fun filterIncomingForActiveSync(
            existing: List<ParcelRecord>,
            incoming: List<ParcelRecord>,
            stationAliases: Map<String, String> = emptyMap(),
            manualPickups: Collection<ManualPickupMark> = emptyList(),
        ): List<ParcelRecord> {
            if (incoming.isEmpty()) return emptyList()

            val localIndex = LocalParcelIndex(existing)
            val activeExisting = existing.filter {
                it.status != ParcelStatus.PICKED_UP && !it.manualPickedUp
            }
            val activeTrackings = activeExisting
                .mapNotNull { ParcelNormalizer.normalizeTrackingNo(it.trackingNo) }
                .toHashSet()
            val activeRawJdOrderIds = activeExisting
                .mapNotNull(ParcelMerger::extractRawJdOrderId)
                .toHashSet()
            val activeOrderIds = activeExisting
                .flatMap { listOfNotNull(it.id, ParcelMerger.effectivePlatformOrderId(it)) }
                .filter(ParcelMerger::isDeterministicPlatformOrderId)
                .toHashSet()
            val activeBareTails = activeExisting
                .filter { it.trackingNo == null }
                .mapNotNull { it.trackingTail }
                .toHashSet()

            return incoming.filter { rec ->
                val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                val tail = ParcelNormalizer.extractTrackingTail(normNo, rec.trackingTail)
                val recOrderId = ParcelMerger.effectivePlatformOrderId(rec)
                val recRawJdOrderId = ParcelMerger.extractRawJdOrderIdFromOrderKey(recOrderId)

                // 已清空/删除的手动已取包裹绝不允许经由云端同步复活回「已取件」
                val existsLocally = localIndex.contains(rec, normNo, recOrderId, recRawJdOrderId)
                if (!existsLocally && ParcelMerger.matchesManualPickup(rec, stationAliases, manualPickups, normNo)) {
                    return@filter false
                }

                if (rec.status != ParcelStatus.PICKED_UP) return@filter true

                (normNo != null && (normNo in activeTrackings || normNo in activeRawJdOrderIds)) ||
                    rec.id in activeOrderIds ||
                    (recOrderId != null && recOrderId in activeOrderIds) ||
                    (recRawJdOrderId != null && recRawJdOrderId in activeTrackings) ||
                    (normNo != null && tail != null && tail in activeBareTails)
            }
        }

        /**
         * 统计本批同步结果中，因命中本地已删除的「手动已取件防复活锁定」而被跳过的包裹笔数，用于在同步日志中给出明确提示。
         */
        internal fun countSkippedByManualPickup(
            existing: List<ParcelRecord>,
            incoming: List<ParcelRecord>,
            stationAliases: Map<String, String> = emptyMap(),
            manualPickups: Collection<ManualPickupMark> = emptyList(),
        ): Int {
            if (incoming.isEmpty() || manualPickups.isEmpty()) return 0
            val localIndex = LocalParcelIndex(existing)
            return incoming.count { rec ->
                val normNo = ParcelNormalizer.normalizeTrackingNo(rec.trackingNo)
                val recOrderId = ParcelMerger.effectivePlatformOrderId(rec)
                val recRawJdOrderId = ParcelMerger.extractRawJdOrderIdFromOrderKey(recOrderId)
                !localIndex.contains(rec, normNo, recOrderId, recRawJdOrderId) &&
                    ParcelMerger.matchesManualPickup(rec, stationAliases, manualPickups, normNo)
            }
        }
    }
}
