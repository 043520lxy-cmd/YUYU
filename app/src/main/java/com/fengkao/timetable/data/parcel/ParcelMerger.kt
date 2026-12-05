package com.fengkao.timetable.data.parcel

import kotlin.math.abs

/**
 * 校园快递三层去重与字段融合引擎。
 *
 * 匹配层级：
 * 1. 一级匹配（精准）：标准化 `trackingNo` 非空且完全一致 → 直接合并。
 * 2. 二级匹配（跨源融合）：一侧有完整运单号、另一侧无完整单号但有后 4 位 `trackingTail`，
 *    在 14 天时间窗口内的活跃包裹（或同取件码的已取包裹重放）中匹配同尾号记录 → 融合取件码、驿站与电商商品名。
 * 3. 三级匹配（兜底）：双方均无完整单号时，按 `标准化驿站名 + 标准化取件码 + 7 天时间窗口` 判定为同一包裹。
 */
object ParcelMerger {

    const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1000L
    const val TIER2_WINDOW_MS: Long = 14L * MILLIS_PER_DAY
    const val TIER3_WINDOW_MS: Long = 7L * MILLIS_PER_DAY

    private val ECOMMERCE_SOURCES = setOf(
        ParcelSource.TAOBAO,
        ParcelSource.JD,
        ParcelSource.PDD,
    )

    private val STATION_SOURCES = setOf(
        ParcelSource.NOTIFICATION,
        ParcelSource.CLIPBOARD,
        ParcelSource.MANUAL,
    )

    private val GENERIC_TITLES = setOf(
        "快递", "快件", "包裹", "快递包裹", "我的包裹", "待取件", "待取包裹",
        "普快", "特快", "标快", "标准快递", "电商标快", "陆运件", "生鲜件",
        "顺丰速运", "顺丰快件", "京东快递", "京东快件", "圆通速递", "圆通快件", "圆通包裹",
        "中通快递", "中通包裹", "申通快递", "申通包裹", "韵达快递", "韵达包裹",
        "极兔速递", "极兔包裹", "邮政快递", "德邦快递", "菜鸟驿站", "丰巢快递柜",
    )

    /**
     * 将一批新进包裹记录合并至现有包裹列表中，返回去重融合后的列表（按更新时间倒序排列）。
     */
    fun mergeAll(
        existing: List<ParcelRecord>,
        incoming: List<ParcelRecord>,
        stationAliases: Map<String, String> = emptyMap(),
        manualPickups: Collection<ManualPickupMark> = emptyList(),
    ): List<ParcelRecord> {
        val normalizedAliases = buildNormalizedAliasMap(stationAliases)
        val working = mutableListOf<ParcelRecord>()

        // 先对存量数据自身做标准化与去重，确保基线干净
        for (record in existing) {
            upsertIntoWorking(working, record, normalizedAliases, manualPickups)
        }
        for (record in incoming) {
            upsertIntoWorking(working, record, normalizedAliases, manualPickups)
        }
        reconcileTracklessEcommerceWithXiaomi(working, normalizedAliases, manualPickups)

        return working.sortedWith(
            compareByDescending<ParcelRecord> { it.updatedAt }
                .thenBy { it.id }
        )
    }

    /**
     * 向现有包裹列表合并单条包裹记录，返回更新后的列表与合并结果项。
     */
    fun mergeOne(
        existing: List<ParcelRecord>,
        incoming: ParcelRecord,
        stationAliases: Map<String, String> = emptyMap(),
        manualPickups: Collection<ManualPickupMark> = emptyList(),
    ): Pair<List<ParcelRecord>, ParcelRecord> {
        val normalizedAliases = buildNormalizedAliasMap(stationAliases)
        val working = mutableListOf<ParcelRecord>()
        for (record in existing) {
            upsertIntoWorking(working, record, normalizedAliases, manualPickups)
        }
        val mergedTarget = upsertIntoWorking(working, incoming, normalizedAliases, manualPickups)
        val finalTarget = reconcileTracklessEcommerceWithXiaomi(
            working = working,
            normalizedAliases = normalizedAliases,
            manualPickups = manualPickups,
            trackedTargetId = mergedTarget.id,
        ) ?: mergedTarget
        val sorted = working.sortedWith(
            compareByDescending<ParcelRecord> { it.updatedAt }
                .thenBy { it.id }
        )
        return sorted to finalTarget
    }

    private fun upsertIntoWorking(
        working: MutableList<ParcelRecord>,
        rawIncoming: ParcelRecord,
        normalizedAliases: Map<String, String>,
        manualPickups: Collection<ManualPickupMark>,
    ): ParcelRecord {
        val incoming = applyManualMarks(
            normalizeRecord(rawIncoming, normalizedAliases),
            normalizedAliases,
            manualPickups,
        )
        val matchIdx = findMatchIndex(working, incoming, normalizedAliases)
        return if (matchIdx >= 0) {
            val existingHadTracking = working[matchIdx].trackingNo != null
            var currentMatchIdx = matchIdx
            var fused = applyManualMarks(
                fuseNormalized(working[currentMatchIdx], incoming, normalizedAliases),
                normalizedAliases,
                manualPickups,
            )
            working[currentMatchIdx] = fused

            // 1. 若命中了已有运单记录，且列表中残留同一平台订单号占位记录或京东订单号充当运单号的跨源记录（如小米 16 位纯数字单号），顺带吸附合并
            val fusedOrderId = effectivePlatformOrderId(fused) ?: effectivePlatformOrderId(incoming)
            val fusedRawJdOrderId = extractRawJdOrderIdFromOrderKey(fusedOrderId)
            if (fusedOrderId != null) {
                var idx = 0
                while (idx < working.size) {
                    if (idx != currentMatchIdx) {
                        val candidate = working[idx]
                        val sameOrder = effectivePlatformOrderId(candidate) == fusedOrderId &&
                            (candidate.trackingNo == null ||
                                fused.trackingNo == null ||
                                candidate.trackingNo == fused.trackingNo ||
                                candidate.trackingNo == fusedRawJdOrderId ||
                                fused.trackingNo == fusedRawJdOrderId)
                        val jdOrderIdAsTracking = fusedRawJdOrderId != null && candidate.trackingNo == fusedRawJdOrderId
                        if (sameOrder || jdOrderIdAsTracking) {
                            val removed = working.removeAt(idx)
                            if (idx < currentMatchIdx) currentMatchIdx--
                            fused = applyManualMarks(
                                fuseNormalized(working[currentMatchIdx], removed, normalizedAliases),
                                normalizedAliases,
                                manualPickups,
                            )
                            working[currentMatchIdx] = fused
                            continue
                        }
                    }
                    idx++
                }
            }

            // 2. 若原本无单号的占位记录刚升级出完整运单号，立刻再吸收列表中同尾号的驿站通知/短信记录
            if (!existingHadTracking && fused.trackingNo != null) {
                val (newIdx, absorbed) = absorbTier2MatchAt(working, currentMatchIdx, normalizedAliases, manualPickups)
                currentMatchIdx = newIdx
                fused = absorbed
            }
            fused
        } else {
            working += incoming
            incoming
        }
    }

    private fun absorbTier2MatchAt(
        working: MutableList<ParcelRecord>,
        targetIdx: Int,
        normalizedAliases: Map<String, String>,
        manualPickups: Collection<ManualPickupMark>,
    ): Pair<Int, ParcelRecord> {
        var currentIdx = targetIdx
        var fused = working[currentIdx]
        val others = working.mapIndexedNotNull { idx, rec -> if (idx == currentIdx) null else idx to rec }
        val tier2Pos = findTier2MatchIndex(others.map { it.second }, fused, normalizedAliases)
        if (tier2Pos >= 0) {
            val realIdx = others[tier2Pos].first
            val removed = working.removeAt(realIdx)
            if (realIdx < currentIdx) currentIdx--
            fused = applyManualMarks(
                fuseNormalized(working[currentIdx], removed, normalizedAliases),
                normalizedAliases,
                manualPickups,
            )
            working[currentIdx] = fused
        }
        return currentIdx to fused
    }

    internal fun isDeterministicPlatformOrderId(id: String): Boolean =
        id.startsWith("tb_order_") || id.startsWith("jd_order_") || id.startsWith("pdd_order_")

    internal fun effectivePlatformOrderId(record: ParcelRecord): String? =
        record.platformOrderId?.trim()?.takeIf { it.isNotEmpty() }
            ?: record.id.takeIf(::isDeterministicPlatformOrderId)

    /**
     * 提取京东纯数字订单号（例如 `jd_order_3698420006456889` → `3698420006456889`）。
     * 小米智能助理等全网快递源常把京东自营的 12–18 位纯数字订单号直接作为 `mailNo` 运单号，
     * 而京东新版物流页返回的是 `JD...` 真实运单号；通过该精确映射可 100% 确定性去重融合。
     */
    internal fun extractRawJdOrderId(record: ParcelRecord): String? =
        extractRawJdOrderIdFromOrderKey(effectivePlatformOrderId(record))

    internal fun extractRawJdOrderIdFromOrderKey(orderKey: String?): String? {
        if (orderKey.isNullOrBlank() || !orderKey.startsWith("jd_order_")) return null
        val raw = orderKey.removePrefix("jd_order_").trim()
        return raw.takeIf { it.length >= 10 && it.all(Char::isDigit) }
    }

    private fun findMatchIndex(
        candidates: List<ParcelRecord>,
        incoming: ParcelRecord,
        normalizedAliases: Map<String, String>,
    ): Int {
        // 1. 一级匹配（精准）：trackingNo 非空且完全一致
        if (incoming.trackingNo != null) {
            val exactIdx = candidates.indexOfFirst { it.trackingNo == incoming.trackingNo }
            if (exactIdx >= 0) return exactIdx
        }

        // 1b. 同平台确定性订单号匹配（用于淘宝/京东/拼多多未发货→已发货、无单号→有单号及接口超时降级的平滑合一）
        val incomingOrderId = effectivePlatformOrderId(incoming)
        val incomingRawJdOrderId = extractRawJdOrderIdFromOrderKey(incomingOrderId)
        if (incomingOrderId != null) {
            val sameOrderIdx = candidates.indexOfFirst { candidate ->
                effectivePlatformOrderId(candidate) == incomingOrderId &&
                    (candidate.trackingNo == null ||
                        incoming.trackingNo == null ||
                        candidate.trackingNo == incoming.trackingNo ||
                        candidate.trackingNo == incomingRawJdOrderId ||
                        incoming.trackingNo == incomingRawJdOrderId)
            }
            if (sameOrderIdx >= 0) return sameOrderIdx
        }

        // 1c. 京东订单号 ↔ 全网快递单号精准映射：
        //     京东记录持有 `jd_order_<16位数字>` + `JD...` 真实运单号，小米快递持有 `trackingNo = <16位数字>`
        if (incomingRawJdOrderId != null) {
            val xmByJdOrderIdx = candidates.indexOfFirst { candidate ->
                candidate.trackingNo == incomingRawJdOrderId
            }
            if (xmByJdOrderIdx >= 0) return xmByJdOrderIdx
        }
        if (incoming.trackingNo != null && incoming.trackingNo.length >= 10 && incoming.trackingNo.all(Char::isDigit)) {
            val jdByOrderIdIdx = candidates.indexOfFirst { candidate ->
                extractRawJdOrderId(candidate) == incoming.trackingNo
            }
            if (jdByOrderIdIdx >= 0) return jdByOrderIdIdx
        }

        // 2. 二级匹配（跨源融合）：一侧有完整单号、另一侧仅含后 4 位尾号，14 天窗口内匹配活跃包裹
        val tier2Idx = findTier2MatchIndex(candidates, incoming, normalizedAliases)
        if (tier2Idx >= 0) return tier2Idx

        // 3. 三级匹配（兜底）：双方均无完整单号，按 标准化驿站名 + pickupCode + 7 天时间窗口 匹配
        if (incoming.trackingNo == null && incoming.station != null && incoming.pickupCode != null) {
            val incomingStationNorm = ParcelNormalizer.normalizeStation(incoming.station, normalizedAliases)
            if (incomingStationNorm != null) {
                val tier3Idx = candidates.indexOfFirst { candidate ->
                    candidate.trackingNo == null &&
                        !hasConflictingTail(candidate.trackingTail, incoming.trackingTail) &&
                        candidate.pickupCode == incoming.pickupCode &&
                        ParcelNormalizer.normalizeStation(candidate.station, normalizedAliases) == incomingStationNorm &&
                        abs(incoming.updatedAt - candidate.updatedAt) <= TIER3_WINDOW_MS
                }
                if (tier3Idx >= 0) return tier3Idx
            }
        }

        return -1
    }

    private fun findTier2MatchIndex(
        candidates: List<ParcelRecord>,
        incoming: ParcelRecord,
        normalizedAliases: Map<String, String>,
    ): Int {
        val incomingTail = incoming.trackingTail ?: return -1

        var bestIndex = -1
        var bestCarrierMatch = false
        var bestTimeDiff = Long.MAX_VALUE

        candidates.forEachIndexed { index, candidate ->
            // 双方都有完整运单号且在一级匹配未命中 → 明确为不同运单，绝不跨单合并
            if (candidate.trackingNo != null && incoming.trackingNo != null) return@forEachIndexed
            // 双方都无完整运单号 → 交由三级匹配处理，避免仅凭 4 位尾号将两封无单号短信误合并
            if (candidate.trackingNo == null && incoming.trackingNo == null) return@forEachIndexed

            val candidateTail = candidate.trackingTail ?: return@forEachIndexed
            if (candidateTail != incomingTail) return@forEachIndexed

            val timeDiff = abs(incoming.updatedAt - candidate.updatedAt)
            if (timeDiff > TIER2_WINDOW_MS) return@forEachIndexed

            // 快递公司明确冲突时不误合并（如顺丰尾号 8899 与圆通尾号 8899）
            if (candidate.carrier != null && incoming.carrier != null && candidate.carrier != incoming.carrier) {
                return@forEachIndexed
            }

            // 若双方已有明确不同驿站且不同取件码，不合并
            if (candidate.pickupCode != null && incoming.pickupCode != null &&
                candidate.pickupCode != incoming.pickupCode
            ) {
                val candStation = ParcelNormalizer.normalizeStation(candidate.station, normalizedAliases)
                val incStation = ParcelNormalizer.normalizeStation(incoming.station, normalizedAliases)
                if (candStation != null && incStation != null && candStation != incStation) {
                    return@forEachIndexed
                }
            }

            // 仅在活跃包裹中融合；若候选包裹已取件，仅当重放完全相同的取件码时才吸附防重复
            val candidateActive = candidate.status != ParcelStatus.PICKED_UP && !candidate.manualPickedUp
            val samePickupReplay = candidate.pickupCode != null && candidate.pickupCode == incoming.pickupCode
            if (!candidateActive && !samePickupReplay) return@forEachIndexed

            val carrierMatched = candidate.carrier != null && candidate.carrier == incoming.carrier
            val isBetter = bestIndex == -1 ||
                (carrierMatched && !bestCarrierMatch) ||
                (carrierMatched == bestCarrierMatch && timeDiff < bestTimeDiff)
            if (isBetter) {
                bestIndex = index
                bestCarrierMatch = carrierMatched
                bestTimeDiff = timeDiff
            }
        }

        return bestIndex
    }

    private fun fuseNormalized(
        existing: ParcelRecord,
        incoming: ParcelRecord,
        normalizedAliases: Map<String, String>,
    ): ParcelRecord {
        val mergedPlatformOrderId = effectivePlatformOrderId(existing) ?: effectivePlatformOrderId(incoming)
        val mergedTrackingNo = selectPreferredTrackingNo(
            existingTrackingNo = existing.trackingNo,
            incomingTrackingNo = incoming.trackingNo,
            mergedPlatformOrderId = mergedPlatformOrderId,
        )
        val mergedTail = ParcelNormalizer.extractTrackingTail(
            mergedTrackingNo,
            incoming.trackingTail ?: existing.trackingTail,
        )
        val mergedSources = existing.sources + incoming.sources

        // 1. title 合并优先级：用户备注(MANUAL) > 电商商品名(TAOBAO/JD/PDD) > 快递/通知默认文案
        val (mergedTitle, mergedTitleSource) = selectPreferredTitle(existing, incoming)

        // 2. pickupCode & station 合并优先级：通知/驿站源(NOTIFICATION/CLIPBOARD/MANUAL) > 电商/聚合源
        val (mergedPickupCode, pickupWinnerSource) = selectPreferredStationField(
            existingValue = existing.pickupCode,
            existingSource = existing.pickupSource,
            existingUpdatedAt = existing.updatedAt,
            incomingValue = incoming.pickupCode,
            incomingSource = incoming.pickupSource,
            incomingUpdatedAt = incoming.updatedAt,
        )
        val (mergedStation, stationWinnerSource) = selectPreferredStation(
            existing = existing,
            incoming = incoming,
            normalizedAliases = normalizedAliases,
        )
        val mergedPickupSource = pickupWinnerSource ?: stationWinnerSource

        // 3. carrier / trace / eta：优先采用更靠后的物流状态/阶段（含已拿运单号 > 未发货占位），同阶段再按更新时间取新
        val incomingProgressKey = incoming.status.stage * 100 +
            (incoming.deliveryStage?.rank ?: -1) * 10 +
            if (incoming.trackingNo != null) 1 else 0
        val existingProgressKey = existing.status.stage * 100 +
            (existing.deliveryStage?.rank ?: -1) * 10 +
            if (existing.trackingNo != null) 1 else 0
        val preferIncomingLogistics = when {
            incomingProgressKey != existingProgressKey -> incomingProgressKey > existingProgressKey
            else -> incoming.updatedAt >= existing.updatedAt
        }
        val newerFirst = incoming.updatedAt >= existing.updatedAt
        val mergedCarrier = if (preferIncomingLogistics) {
            incoming.carrier ?: existing.carrier
        } else {
            existing.carrier ?: incoming.carrier
        }
        val mergedTrace = selectPreferredTrace(
            existingTrace = existing.latestTrace,
            incomingTrace = incoming.latestTrace,
            preferIncoming = preferIncomingLogistics,
        )
        val mergedEta = if (preferIncomingLogistics) {
            incoming.etaText ?: existing.etaText
        } else {
            existing.etaText ?: incoming.etaText
        }
        val mergedImageUrl = if (newerFirst) {
            incoming.imageUrl ?: existing.imageUrl
        } else {
            existing.imageUrl ?: incoming.imageUrl
        }

        // 4. status：手动标记 PICKED_UP 永久锁定；否则按 IN_TRANSIT -> PENDING_PICKUP -> PICKED_UP 单向推进
        val mergedManualPickedUp = existing.manualPickedUp || incoming.manualPickedUp
        val mergedStatus = if (mergedManualPickedUp) {
            ParcelStatus.PICKED_UP
        } else {
            val maxStatus = if (incoming.status.stage >= existing.status.stage) incoming.status else existing.status
            if (maxStatus == ParcelStatus.IN_TRANSIT && mergedPickupCode != null) {
                ParcelStatus.PENDING_PICKUP
            } else {
                maxStatus
            }
        }

        val mergedDeliveryStage = selectMergedDeliveryStage(
            existingStage = existing.deliveryStage,
            incomingStage = incoming.deliveryStage,
            mergedStatus = mergedStatus,
        )

        return ParcelRecord(
            id = existing.id,
            trackingNo = mergedTrackingNo,
            trackingTail = mergedTail,
            pickupCode = mergedPickupCode,
            station = mergedStation,
            title = mergedTitle,
            carrier = mergedCarrier,
            status = mergedStatus,
            sources = mergedSources,
            latestTrace = mergedTrace,
            etaText = mergedEta,
            updatedAt = maxOf(existing.updatedAt, incoming.updatedAt),
            manualPickedUp = mergedManualPickedUp,
            titleSource = mergedTitleSource,
            pickupSource = mergedPickupSource,
            deliveryStage = mergedDeliveryStage,
            imageUrl = mergedImageUrl,
            platformOrderId = mergedPlatformOrderId,
        )
    }

    private fun selectPreferredTrackingNo(
        existingTrackingNo: String?,
        incomingTrackingNo: String?,
        mergedPlatformOrderId: String?,
    ): String? {
        if (existingTrackingNo == null) return incomingTrackingNo
        if (incomingTrackingNo == null) return existingTrackingNo
        if (existingTrackingNo == incomingTrackingNo) return existingTrackingNo
        val rawJdOrderId = extractRawJdOrderIdFromOrderKey(mergedPlatformOrderId)
        if (rawJdOrderId != null) {
            // 优先采用真实快递运单号（如 JD0271968007361），覆写小米侧借用的纯数字京东订单号（如 3698420006456889）
            if (existingTrackingNo == rawJdOrderId) {
                return incomingTrackingNo
            }
            if (incomingTrackingNo == rawJdOrderId) {
                return existingTrackingNo
            }
        }
        return existingTrackingNo
    }

    private fun isLowSignalTrace(trace: String): Boolean =
        trace.trim() in GENERIC_TRACE_LABELS

    private fun selectPreferredTrace(
        existingTrace: String?,
        incomingTrace: String?,
        preferIncoming: Boolean,
    ): String? {
        val cleanExisting = existingTrace?.takeIf { !isAddressNoiseTrace(it) }
        val cleanIncoming = incomingTrace?.takeIf { !isAddressNoiseTrace(it) }
        if (cleanExisting == null) return cleanIncoming
        if (cleanIncoming == null) return cleanExisting
        val existingLow = isLowSignalTrace(cleanExisting)
        val incomingLow = isLowSignalTrace(cleanIncoming)
        return when {
            existingLow && !incomingLow -> cleanIncoming
            !existingLow && incomingLow -> cleanExisting
            preferIncoming -> cleanIncoming
            else -> cleanExisting
        }
    }

    private fun isAddressNoiseTrace(trace: String?): Boolean = isAddressHintLine(trace)

    private fun selectMergedDeliveryStage(
        existingStage: DeliveryStage?,
        incomingStage: DeliveryStage?,
        mergedStatus: ParcelStatus,
    ): DeliveryStage? {
        if (mergedStatus == ParcelStatus.PICKED_UP) return DeliveryStage.SIGNED
        if (mergedStatus == ParcelStatus.PENDING_PICKUP) return DeliveryStage.ARRIVED_STATION
        return when {
            existingStage == null -> incomingStage
            incomingStage == null -> existingStage
            incomingStage.rank >= existingStage.rank -> incomingStage
            else -> existingStage
        }
    }

    private fun selectPreferredTitle(
        existing: ParcelRecord,
        incoming: ParcelRecord,
    ): Pair<String?, ParcelSource?> {
        val leftTitle = existing.title?.takeIf { it.isNotBlank() }
        val rightTitle = incoming.title?.takeIf { it.isNotBlank() }
        if (leftTitle == null && rightTitle == null) return null to null
        if (leftTitle == null) return rightTitle to (incoming.titleSource ?: inferTitleSource(incoming.sources))
        if (rightTitle == null) return leftTitle to (existing.titleSource ?: inferTitleSource(existing.sources))

        val leftSource = existing.titleSource ?: inferTitleSource(existing.sources)
        val rightSource = incoming.titleSource ?: inferTitleSource(incoming.sources)
        val leftRank = titleRank(leftTitle, leftSource, existing.carrier, existing.station)
        val rightRank = titleRank(rightTitle, rightSource, incoming.carrier, incoming.station)

        return when {
            rightRank > leftRank -> rightTitle to rightSource
            leftRank > rightRank -> leftTitle to leftSource
            incoming.updatedAt >= existing.updatedAt -> rightTitle to rightSource
            else -> leftTitle to leftSource
        }
    }

    private fun titleRank(
        title: String,
        source: ParcelSource?,
        carrier: String?,
        station: String?,
    ): Int {
        if (source == ParcelSource.MANUAL) return 3
        val compact = title.trim()
        val isGeneric = compact in GENERIC_TITLES ||
            (carrier != null && compact.equals(carrier, ignoreCase = true)) ||
            (station != null && compact.equals(station, ignoreCase = true))
        if (source in ECOMMERCE_SOURCES) return if (isGeneric) 1 else 2
        return if (isGeneric) 0 else 1
    }

    private fun selectPreferredStationField(
        existingValue: String?,
        existingSource: ParcelSource?,
        existingUpdatedAt: Long,
        incomingValue: String?,
        incomingSource: ParcelSource?,
        incomingUpdatedAt: Long,
    ): Pair<String?, ParcelSource?> {
        val left = existingValue?.takeIf { it.isNotBlank() }
        val right = incomingValue?.takeIf { it.isNotBlank() }
        if (left == null && right == null) return null to null
        if (left == null) return right to incomingSource
        if (right == null) return left to existingSource

        val leftRank = pickupSourceRank(existingSource)
        val rightRank = pickupSourceRank(incomingSource)
        return when {
            rightRank > leftRank -> right to incomingSource
            leftRank > rightRank -> left to existingSource
            incomingUpdatedAt >= existingUpdatedAt -> right to incomingSource
            else -> left to existingSource
        }
    }

    private fun selectPreferredStation(
        existing: ParcelRecord,
        incoming: ParcelRecord,
        normalizedAliases: Map<String, String>,
    ): Pair<String?, ParcelSource?> {
        val left = existing.station?.takeIf { it.isNotBlank() }
        val right = incoming.station?.takeIf { it.isNotBlank() }
        if (left == null && right == null) return null to null
        if (left == null) return resolveAliasDisplay(right!!, normalizedAliases) to incoming.pickupSource
        if (right == null) return resolveAliasDisplay(left, normalizedAliases) to existing.pickupSource

        val leftResolved = resolveAliasDisplay(left, normalizedAliases)
        val rightResolved = resolveAliasDisplay(right, normalizedAliases)
        val leftRank = pickupSourceRank(existing.pickupSource)
        val rightRank = pickupSourceRank(incoming.pickupSource)

        // 同优先级且属于同一品牌驿站时，保留更具体的校区/楼栋门店名称（例如「南区菜鸟驿站」优于「菜鸟驿站」）
        if (leftRank == rightRank) {
            val leftNorm = ParcelNormalizer.normalizeStation(leftResolved, normalizedAliases).orEmpty()
            val rightNorm = ParcelNormalizer.normalizeStation(rightResolved, normalizedAliases).orEmpty()
            if (rightNorm.endsWith(leftNorm) && rightNorm.length > leftNorm.length) {
                return rightResolved to incoming.pickupSource
            }
            if (leftNorm.endsWith(rightNorm) && leftNorm.length > rightNorm.length) {
                return leftResolved to existing.pickupSource
            }
        }

        return when {
            rightRank > leftRank -> rightResolved to incoming.pickupSource
            leftRank > rightRank -> leftResolved to existing.pickupSource
            incoming.updatedAt >= existing.updatedAt -> rightResolved to incoming.pickupSource
            else -> leftResolved to existing.pickupSource
        }
    }

    private fun pickupSourceRank(source: ParcelSource?): Int = when (source) {
        in STATION_SOURCES -> 2
        null -> 0
        else -> 1
    }

    private fun inferTitleSource(sources: Set<ParcelSource>): ParcelSource? = when {
        ParcelSource.MANUAL in sources -> ParcelSource.MANUAL
        ParcelSource.TAOBAO in sources -> ParcelSource.TAOBAO
        ParcelSource.JD in sources -> ParcelSource.JD
        ParcelSource.PDD in sources -> ParcelSource.PDD
        ParcelSource.XIAOMI in sources -> ParcelSource.XIAOMI
        ParcelSource.NOTIFICATION in sources -> ParcelSource.NOTIFICATION
        ParcelSource.CLIPBOARD in sources -> ParcelSource.CLIPBOARD
        else -> null
    }

    private fun inferPickupSource(sources: Set<ParcelSource>): ParcelSource? = when {
        ParcelSource.MANUAL in sources -> ParcelSource.MANUAL
        ParcelSource.NOTIFICATION in sources -> ParcelSource.NOTIFICATION
        ParcelSource.CLIPBOARD in sources -> ParcelSource.CLIPBOARD
        ParcelSource.TAOBAO in sources -> ParcelSource.TAOBAO
        ParcelSource.JD in sources -> ParcelSource.JD
        ParcelSource.PDD in sources -> ParcelSource.PDD
        ParcelSource.XIAOMI in sources -> ParcelSource.XIAOMI
        else -> null
    }

    private fun normalizeRecord(
        record: ParcelRecord,
        normalizedAliases: Map<String, String>,
    ): ParcelRecord {
        val normTrackingNo = ParcelNormalizer.normalizeTrackingNo(record.trackingNo)
        val normTail = ParcelNormalizer.extractTrackingTail(normTrackingNo, record.trackingTail)
        val normPickup = ParcelNormalizer.normalizePickupCode(record.pickupCode)
        val cleanStation = record.station?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { resolveAliasDisplay(it, normalizedAliases) }
        val cleanTitle = record.title?.trim()?.takeIf { it.isNotEmpty() }
        val normCarrier = ParcelNormalizer.normalizeCarrier(record.carrier)
        val cleanTrace = record.latestTrace?.trim()
            ?.takeIf { it.isNotEmpty() && !isAddressNoiseTrace(it) }
        val cleanEta = record.etaText?.trim()?.takeIf { it.isNotEmpty() }
        val cleanImageUrl = ParcelNormalizer.normalizeImageUrl(record.imageUrl)

        val effectiveTitleSource = if (cleanTitle != null) {
            record.titleSource ?: inferTitleSource(record.sources)
        } else {
            null
        }
        val effectivePickupSource = if (normPickup != null || cleanStation != null) {
            record.pickupSource ?: inferPickupSource(record.sources)
        } else {
            null
        }
        val effectiveStatus = when {
            record.manualPickedUp -> ParcelStatus.PICKED_UP
            record.status == ParcelStatus.IN_TRANSIT && normPickup != null -> ParcelStatus.PENDING_PICKUP
            else -> record.status
        }

        return record.copy(
            trackingNo = normTrackingNo,
            trackingTail = normTail,
            pickupCode = normPickup,
            station = cleanStation,
            title = cleanTitle,
            carrier = normCarrier,
            status = effectiveStatus,
            latestTrace = cleanTrace,
            etaText = cleanEta,
            titleSource = effectiveTitleSource,
            pickupSource = effectivePickupSource,
            imageUrl = cleanImageUrl,
            platformOrderId = effectivePlatformOrderId(record),
        )
    }

    internal fun matchesManualPickup(
        record: ParcelRecord,
        stationAliases: Map<String, String>,
        manualPickups: Collection<ManualPickupMark>,
        normTrackingNo: String? = ParcelNormalizer.normalizeTrackingNo(record.trackingNo),
    ): Boolean {
        if (manualPickups.isEmpty()) return false
        val normStation = ParcelNormalizer.normalizeStation(record.station, stationAliases)
        val normPickup = ParcelNormalizer.normalizePickupCode(record.pickupCode)
        val recordOrderId = effectivePlatformOrderId(record)
        val recordRawJdOrderId = extractRawJdOrderIdFromOrderKey(recordOrderId)
        return manualPickups.any { mark ->
            val markNormTracking = ParcelNormalizer.normalizeTrackingNo(mark.trackingNo)
            val markRawJdOrderId = extractRawJdOrderIdFromOrderKey(mark.platformOrderId ?: mark.recordId)
            val idOrOrderMatch = mark.recordId == record.id ||
                (recordOrderId != null && (mark.recordId == recordOrderId || mark.platformOrderId == recordOrderId))
            val trackingMatch = (markNormTracking != null && normTrackingNo != null && markNormTracking == normTrackingNo) ||
                (markRawJdOrderId != null && normTrackingNo != null && markRawJdOrderId == normTrackingNo) ||
                (recordRawJdOrderId != null && markNormTracking != null && recordRawJdOrderId == markNormTracking)
            val stationPickupMatch = normTrackingNo == null &&
                mark.normalizedStation != null &&
                mark.pickupCode != null &&
                normPickup != null &&
                normStation == mark.normalizedStation &&
                normPickup == ParcelNormalizer.normalizePickupCode(mark.pickupCode) &&
                abs(record.updatedAt - mark.markedAt) <= TIER3_WINDOW_MS
            idOrOrderMatch || trackingMatch || stationPickupMatch
        }
    }

    private fun applyManualMarks(
        record: ParcelRecord,
        normalizedAliases: Map<String, String>,
        manualPickups: Collection<ManualPickupMark>,
    ): ParcelRecord {
        if (record.manualPickedUp && record.status == ParcelStatus.PICKED_UP) return record
        return if (matchesManualPickup(record, normalizedAliases, manualPickups, record.trackingNo)) {
            record.copy(status = ParcelStatus.PICKED_UP, manualPickedUp = true)
        } else {
            record
        }
    }

    private fun hasConflictingTail(left: String?, right: String?): Boolean =
        left != null && right != null && left != right

    private val GENERIC_TRACE_LABELS = setOf(
        "等待收货", "待收货", "运输中", "派送中", "派件中", "配送中", "已发货", "待发货",
        "等待发货", "正在出库", "等待出库", "配货中", "待取件", "包裹正在等待揽收",
        "卖家已发货", "您的订单已提交", "您的订单已完成支付", "买家已付款",
    )

    private val TRACE_PREFIX_REGEX = Regex(
        "^(?:运输中|派件中|派送中|配送中|已发货|待取件|待收货|等待收货|正在出库|已出库)\\s*[·:：\\-]\\s*"
    )
    private val TRACE_TIME_STRIP_REGEX = Regex("""\d{4}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}:\d{2}(?::\d{2})?""")
    private val TRACE_PUNCT_STRIP_REGEX = Regex("""[\s·,，。.;；:：!！?？()（）\[\]【】"'“”‘’\-—~]+""")

    /**
     * 保守跨源防重后处理（在所有一级/同订单/二级/三级精准匹配完成后执行）：
     * 仅针对「仍无运单号的活跃电商单」与「仍未被任何电商认领的活跃小米快递单」执行两级高置信融合：
     * - A 级（物流轨迹强重合）：适用于淘宝/京东/拼多多与任意承运商，唯一高置信命中时融合；
     * - B 级（京东快递严格一对一兜底）：当全列表仅剩 1 笔无单号活跃京东单与 1 笔未认领的京东快递小米单
     *   且时间差 ≤ 7 天时融合；多对多存在歧义时坚决不猜、不误并。
     */
    private fun reconcileTracklessEcommerceWithXiaomi(
        working: MutableList<ParcelRecord>,
        normalizedAliases: Map<String, String>,
        manualPickups: Collection<ManualPickupMark>,
        trackedTargetId: String? = null,
    ): ParcelRecord? {
        var trackedResult: ParcelRecord? = null

        fun isTracklessActiveEcommerce(r: ParcelRecord): Boolean =
            r.status != ParcelStatus.PICKED_UP &&
                !r.manualPickedUp &&
                r.trackingNo == null &&
                r.sources.any { it in ECOMMERCE_SOURCES } &&
                ParcelSource.XIAOMI !in r.sources

        fun isUnclaimedActiveXiaomi(r: ParcelRecord): Boolean =
            r.status != ParcelStatus.PICKED_UP &&
                !r.manualPickedUp &&
                r.trackingNo != null &&
                ParcelSource.XIAOMI in r.sources &&
                r.sources.none { it in ECOMMERCE_SOURCES }

        fun canReconcilePair(ecom: ParcelRecord, xm: ParcelRecord): Boolean {
            if (abs(ecom.updatedAt - xm.updatedAt) > TIER3_WINDOW_MS) return false
            if (hasConflictingTail(ecom.trackingTail, xm.trackingTail)) return false
            if (ecom.carrier != null && xm.carrier != null && ecom.carrier != xm.carrier) return false
            if (ecom.pickupCode != null && xm.pickupCode != null && ecom.pickupCode != xm.pickupCode) {
                val eStation = ParcelNormalizer.normalizeStation(ecom.station, normalizedAliases)
                val xStation = ParcelNormalizer.normalizeStation(xm.station, normalizedAliases)
                if (eStation != null && xStation != null && eStation != xStation) return false
            }
            return true
        }

        fun fusePairInWorking(ecomIdx: Int, xmIdx: Int) {
            val ecom = working[ecomIdx]
            val xm = working[xmIdx]
            var fused = applyManualMarks(
                fuseNormalized(ecom, xm, normalizedAliases),
                normalizedAliases,
                manualPickups,
            )
            working[ecomIdx] = fused
            working.removeAt(xmIdx)
            var currentIdx = if (xmIdx < ecomIdx) ecomIdx - 1 else ecomIdx
            if (fused.trackingNo != null) {
                currentIdx = absorbTier2MatchAt(working, currentIdx, normalizedAliases, manualPickups).first
            }
            if (trackedTargetId != null && (ecom.id == trackedTargetId || xm.id == trackedTargetId)) {
                trackedResult = working[currentIdx]
            }
        }

        // A 级：高置信物流轨迹正文重合（严格一对一，避免多笔同批次订单误配）
        while (true) {
            val ecomIndices = working.indices.filter { isTracklessActiveEcommerce(working[it]) }
            val xmIndices = working.indices.filter { isUnclaimedActiveXiaomi(working[it]) }
            if (ecomIndices.isEmpty() || xmIndices.isEmpty()) break

            val matchesByEcom = HashMap<Int, List<Int>>()
            val matchCountByXm = HashMap<Int, Int>()
            for (ei in ecomIndices) {
                val eTrace = normalizeTraceForCrossMatch(working[ei].latestTrace) ?: continue
                val hits = xmIndices.filter { xi ->
                    canReconcilePair(working[ei], working[xi]) &&
                        normalizeTraceForCrossMatch(working[xi].latestTrace)?.let { xTrace ->
                            tracesStronglyOverlap(eTrace, xTrace)
                        } == true
                }
                if (hits.isNotEmpty()) {
                    matchesByEcom[ei] = hits
                    for (xi in hits) {
                        matchCountByXm[xi] = (matchCountByXm[xi] ?: 0) + 1
                    }
                }
            }

            val uniquePair = matchesByEcom.entries.firstOrNull { (_, hits) ->
                hits.size == 1 && matchCountByXm[hits[0]] == 1
            } ?: break
            fusePairInWorking(uniquePair.key, uniquePair.value[0])
        }

        // B 级：京东快递严格一对一兜底（仅剩 1 笔无单号京东活跃单 & 1 笔未认领京东快递小米活跃单）
        val remTracklessJd = working.indices.filter { idx ->
            val r = working[idx]
            isTracklessActiveEcommerce(r) &&
                ParcelSource.JD in r.sources &&
                (r.carrier == null || r.carrier == "京东快递")
        }
        val remXiaomiJd = working.indices.filter { idx ->
            val r = working[idx]
            isUnclaimedActiveXiaomi(r) &&
                (r.carrier == "京东快递" || r.trackingNo?.startsWith("JD", ignoreCase = true) == true)
        }
        if (remTracklessJd.size == 1 && remXiaomiJd.size == 1) {
            val ei = remTracklessJd[0]
            val xi = remXiaomiJd[0]
            if (canReconcilePair(working[ei], working[xi])) {
                fusePairInWorking(ei, xi)
            }
        }

        return trackedResult
    }

    private fun normalizeTraceForCrossMatch(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val stripped = raw.trim()
            .replace(TRACE_PREFIX_REGEX, "")
            .replace(TRACE_TIME_STRIP_REGEX, "")
            .replace(TRACE_PUNCT_STRIP_REGEX, "")
        if (stripped.length < 8 || stripped in GENERIC_TRACE_LABELS) return null
        return stripped
    }

    private fun tracesStronglyOverlap(a: String, b: String): Boolean {
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length >= 10 && longer.contains(shorter)) return true
        return longestCommonSubstringLength(shorter, longer) >= 12
    }

    private fun longestCommonSubstringLength(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val maxA = minOf(a.length, 120)
        val maxB = minOf(b.length, 120)
        var prev = IntArray(maxB + 1)
        var curr = IntArray(maxB + 1)
        var best = 0
        for (i in 1..maxA) {
            val ca = a[i - 1]
            for (j in 1..maxB) {
                if (ca == b[j - 1]) {
                    val v = prev[j - 1] + 1
                    curr[j] = v
                    if (v > best) best = v
                } else {
                    curr[j] = 0
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return best
    }

    private fun normalizeStationAliasKey(raw: String): String =
        raw.filterNot(Char::isWhitespace)
            .replace('（', '(')
            .replace('）', ')')
            .trim('[', ']', '【', '】')

    private fun buildNormalizedAliasMap(rawAliases: Map<String, String>): Map<String, String> {
        if (rawAliases.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(rawAliases.size)
        for ((k, v) in rawAliases) {
            val cleanKey = normalizeStationAliasKey(k)
            val cleanVal = v.trim()
            if (cleanKey.isNotEmpty() && cleanVal.isNotEmpty()) {
                result[cleanKey] = cleanVal
            }
        }
        return result
    }

    private fun resolveAliasDisplay(station: String, normalizedAliases: Map<String, String>): String {
        if (normalizedAliases.isEmpty()) return station
        return normalizedAliases[normalizeStationAliasKey(station)] ?: station
    }
}
