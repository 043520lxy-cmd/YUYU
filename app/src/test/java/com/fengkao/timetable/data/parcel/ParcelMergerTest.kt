package com.fengkao.timetable.data.parcel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelMergerTest {

    private val baseTime = 1_760_000_000_000L
    private val oneHour = 3_600_000L
    private val oneDay = ParcelMerger.MILLIS_PER_DAY

    // ---------------------------------------------------------------- 一级匹配：同运单号跨平台合并

    @Test
    fun tier1_sameTrackingNoAcrossXiaomiAndTaobao_mergesWithoutDuplicateAndKeepsProductTitle() {
        val xiaomiRecord = ParcelRecord(
            id = "xiaomi-1",
            trackingNo = "YT7512345678901",
            title = "圆通快件",
            carrier = "圆通",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "快件已到达【南昌转运中心】",
            etaText = "预计明天送达",
            updatedAt = baseTime,
        )
        val taobaoRecord = ParcelRecord(
            id = "tb-1",
            trackingNo = " yt 7512345678901 ",
            title = "罗技 GPW 三代无线游戏鼠标",
            carrier = "圆通速递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime + oneHour,
        )

        val merged = ParcelMerger.mergeAll(listOf(xiaomiRecord), listOf(taobaoRecord))
        assertEquals(1, merged.size)

        val item = merged.single()
        assertEquals("xiaomi-1", item.id)
        assertEquals("YT7512345678901", item.trackingNo)
        assertEquals("8901", item.trackingTail)
        assertEquals("罗技 GPW 三代无线游戏鼠标", item.title)
        assertEquals("圆通速递", item.carrier)
        assertEquals("快件已到达【南昌转运中心】", item.latestTrace)
        assertEquals("预计明天送达", item.etaText)
        assertEquals(setOf(ParcelSource.XIAOMI, ParcelSource.TAOBAO), item.sources)
    }

    @Test
    fun tier1_reverseOrderSync_genericCarrierTitleDoesNotOverwriteEcommerceTitle() {
        val taobaoFirst = ParcelRecord(
            id = "tb-1",
            trackingNo = "SF1423567890123",
            title = "Keychron K2 机械键盘",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime,
        )
        val xiaomiLater = ParcelRecord(
            id = "xm-1",
            trackingNo = "SF1423567890123",
            title = "顺丰快件",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "顺丰速运 已揽收",
            updatedAt = baseTime + 2 * oneHour,
        )

        val merged = ParcelMerger.mergeAll(listOf(taobaoFirst), listOf(xiaomiLater))
        assertEquals(1, merged.size)
        assertEquals("Keychron K2 机械键盘", merged.single().title)
        assertEquals("顺丰速运 已揽收", merged.single().latestTrace)
    }

    @Test
    fun fieldPriority_manualUserNoteBeatsEcommerceAndCarrierTitle() {
        val ecommerce = ParcelRecord(
            id = "jd-1",
            trackingNo = "JDVA12345678901",
            title = "维达抽纸整箱24包",
            sources = setOf(ParcelSource.JD),
            updatedAt = baseTime,
        )
        val manualNote = ParcelRecord(
            id = "manual-1",
            trackingNo = "JDVA12345678901",
            title = "宿舍公用纸巾（找室友A平摊）",
            sources = setOf(ParcelSource.MANUAL),
            updatedAt = baseTime + oneHour,
        )
        val subsequentJdSync = ecommerce.copy(updatedAt = baseTime + 2 * oneHour)

        val step1 = ParcelMerger.mergeAll(listOf(ecommerce), listOf(manualNote))
        val step2 = ParcelMerger.mergeAll(step1, listOf(subsequentJdSync))

        assertEquals(1, step2.size)
        assertEquals("宿舍公用纸巾（找室友A平摊）", step2.single().title)
    }

    @Test
    fun fieldPriority_notificationPickupAndStationBeatEcommerceSource() {
        val fromNotification = ParcelRecord(
            id = "notif-1",
            trackingNo = "ZT7812345678900",
            pickupCode = "12-3-4567",
            station = "南区菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )
        val fromEcommerceLater = ParcelRecord(
            id = "pdd-1",
            trackingNo = "ZT7812345678900",
            pickupCode = "旧码999",
            station = "代收点",
            title = "挂耳咖啡混合装30片",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = baseTime + oneHour,
        )

        val merged = ParcelMerger.mergeAll(listOf(fromNotification), listOf(fromEcommerceLater))
        val item = merged.single()
        assertEquals("12-3-4567", item.pickupCode)
        assertEquals("南区菜鸟驿站", item.station)
        assertEquals("挂耳咖啡混合装30片", item.title)
        assertEquals(ParcelStatus.PENDING_PICKUP, item.status)
    }

    // ---------------------------------------------------------------- 二级匹配：后 4 位尾号跨源融合

    @Test
    fun tier2_notificationTailFusesWithInTransitParcel_autoTransitionsToPendingPickup() {
        val inTransitTaobao = ParcelRecord(
            id = "tb-transit",
            trackingNo = "SF1423567898821",
            title = "AirPods Pro 硅胶保护壳",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime,
        )
        val smsNotification = ParcelRecord(
            id = "sms-1",
            trackingNo = null,
            trackingTail = "8821",
            pickupCode = "5-2-2019",
            station = "阳光公寓菜鸟驿站",
            // 即使上游传入默认状态，有取件码融合后也必须处于 PENDING_PICKUP
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 2 * oneDay,
        )

        val merged = ParcelMerger.mergeAll(listOf(inTransitTaobao), listOf(smsNotification))
        assertEquals(1, merged.size)

        val item = merged.single()
        assertEquals("SF1423567898821", item.trackingNo)
        assertEquals("8821", item.trackingTail)
        assertEquals("5-2-2019", item.pickupCode)
        assertEquals("阳光公寓菜鸟驿站", item.station)
        assertEquals("AirPods Pro 硅胶保护壳", item.title)
        assertEquals(ParcelStatus.PENDING_PICKUP, item.status)
        assertEquals(setOf(ParcelSource.TAOBAO, ParcelSource.NOTIFICATION), item.sources)
    }

    @Test
    fun tier2_notificationArrivesBeforeEcommerceSync_stillFusesIntoSinglePendingRecord() {
        val notificationFirst = ParcelRecord(
            id = "sms-first",
            trackingNo = null,
            trackingTail = "6677",
            pickupCode = "2-4-5012",
            station = "北门兔喜快递超市",
            carrier = "中通快递",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )
        val ecommerceSyncLater = ParcelRecord(
            id = "pdd-later",
            trackingNo = "ZT7581234566677",
            title = "纯棉袜子10双装",
            carrier = "中通快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = baseTime + oneHour,
        )

        val merged = ParcelMerger.mergeAll(listOf(notificationFirst), listOf(ecommerceSyncLater))
        assertEquals(1, merged.size)
        val item = merged.single()
        assertEquals("ZT7581234566677", item.trackingNo)
        assertEquals("2-4-5012", item.pickupCode)
        assertEquals("北门兔喜快递超市", item.station)
        assertEquals("纯棉袜子10双装", item.title)
        assertEquals(ParcelStatus.PENDING_PICKUP, item.status)
    }

    @Test
    fun tier2_beyond14DaysOrConflictingCarrierOrDifferentFullTrackingNo_doesNotMismerge() {
        val expiredParcel = ParcelRecord(
            id = "old-1",
            trackingNo = "YT7500000009911",
            title = "半个月前的旧包裹",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime,
        )
        val tailAfter15Days = ParcelRecord(
            id = "new-sms",
            trackingTail = "9911",
            pickupCode = "1-1-1001",
            station = "菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 15 * oneDay,
        )
        assertEquals(2, ParcelMerger.mergeAll(listOf(expiredParcel), listOf(tailAfter15Days)).size)

        // 不同快递公司但恰好尾号相同：不误合并
        val sfParcel = ParcelRecord(
            id = "sf-1",
            trackingNo = "SF1000000004321",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            updatedAt = baseTime,
        )
        val ytoSms = ParcelRecord(
            id = "yto-sms",
            trackingTail = "4321",
            carrier = "圆通速递",
            pickupCode = "8-2036",
            station = "妈妈驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + oneHour,
        )
        assertEquals(2, ParcelMerger.mergeAll(listOf(sfParcel), listOf(ytoSms)).size)

        // 双方均有完整且不同的运单号，即使后 4 位一致也绝不合并
        val differentFullNo = ParcelRecord(
            id = "yt-full",
            trackingNo = "YT9999999994321",
            status = ParcelStatus.PENDING_PICKUP,
            pickupCode = "3-1-1002",
            station = "菜鸟驿站",
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime + oneHour,
        )
        assertEquals(2, ParcelMerger.mergeAll(listOf(sfParcel), listOf(differentFullNo)).size)
    }

    // ---------------------------------------------------------------- 三级匹配：驿站 + 取件码 + 7天窗口

    @Test
    fun tier3_samePickupCodeAtDifferentStations_neverMerges() {
        val cainiao = ParcelRecord(
            id = "s1",
            pickupCode = "3-2-1088",
            station = "菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )
        val mamaStation = ParcelRecord(
            id = "s2",
            pickupCode = "3-2-1088",
            station = "妈妈驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + oneHour,
        )
        val northCainiao = ParcelRecord(
            id = "s3",
            pickupCode = "3-2-1088",
            station = "北区菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 2 * oneHour,
        )
        val southCainiao = ParcelRecord(
            id = "s4",
            pickupCode = "3-2-1088",
            station = "南区菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 3 * oneHour,
        )

        val merged = ParcelMerger.mergeAll(
            existing = listOf(cainiao, mamaStation),
            incoming = listOf(northCainiao, southCainiao),
        )
        assertEquals(4, merged.size)
    }

    @Test
    fun tier3_sameStationAndPickupCodeWithin7Days_deduplicatesCorrectly() {
        val sms = ParcelRecord(
            id = "hive-sms",
            pickupCode = "82910463",
            station = "丰巢",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )
        val clipboard = ParcelRecord(
            id = "hive-clip",
            pickupCode = " 82910463 ",
            station = "丰巢快递柜",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.CLIPBOARD),
            updatedAt = baseTime + 3 * oneDay,
        )

        val merged = ParcelMerger.mergeAll(listOf(sms), listOf(clipboard))
        assertEquals(1, merged.size)
        assertEquals(setOf(ParcelSource.NOTIFICATION, ParcelSource.CLIPBOARD), merged.single().sources)

        // 自定义驿站别名同义去重
        val aliasFirst = ParcelRecord(
            id = "a1",
            pickupCode = "A1-205",
            station = "一食堂驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )
        val aliasSecond = ParcelRecord(
            id = "a2",
            pickupCode = "a1-205",
            station = "南区菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.CLIPBOARD),
            updatedAt = baseTime + oneDay,
        )
        val aliasMerged = ParcelMerger.mergeAll(
            existing = listOf(aliasFirst),
            incoming = listOf(aliasSecond),
            stationAliases = mapOf("一食堂驿站" to "南区菜鸟驿站"),
        )
        assertEquals(1, aliasMerged.size)
        assertEquals("南区菜鸟驿站", aliasMerged.single().station)

        // 超过 7 天窗口（如第 8 天货架码循环复用）不应误合并
        val reusedAfter8Days = ParcelRecord(
            id = "hive-reused",
            pickupCode = "82910463",
            station = "丰巢快递柜",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 8 * oneDay,
        )
        assertEquals(2, ParcelMerger.mergeAll(listOf(sms), listOf(reusedAfter8Days)).size)
    }

    // ---------------------------------------------------------------- 手动已取件锁定防回滚

    @Test
    fun manualPickedUp_resyncStalePendingOrInTransitData_neverRollsBackStatus() {
        val pickedRecord = ParcelRecord(
            id = "p-locked",
            trackingNo = "SF1423567890001",
            pickupCode = "6-1-1020",
            station = "菜鸟驿站",
            title = "高等数学辅导书",
            status = ParcelStatus.PICKED_UP,
            manualPickedUp = true,
            sources = setOf(ParcelSource.TAOBAO, ParcelSource.NOTIFICATION),
            updatedAt = baseTime,
        )

        // 模拟后续平台轮询仍返回「待取件」或「运输中」旧状态（且带更新的拉取时间戳）
        val stalePendingSync = ParcelRecord(
            id = "tb-resync",
            trackingNo = "SF1423567890001",
            pickupCode = "6-1-1020",
            station = "菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.TAOBAO),
            updatedAt = baseTime + 2 * oneHour,
        )
        val staleInTransitSync = ParcelRecord(
            id = "xm-resync",
            trackingNo = "SF1423567890001",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            updatedAt = baseTime + 3 * oneHour,
        )
        val duplicateSmsReplay = ParcelRecord(
            id = "sms-replay",
            trackingNo = null,
            trackingTail = "0001",
            pickupCode = "6-1-1020",
            station = "菜鸟驿站",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 4 * oneHour,
        )

        val merged = ParcelMerger.mergeAll(
            existing = listOf(pickedRecord),
            incoming = listOf(stalePendingSync, staleInTransitSync, duplicateSmsReplay),
        )
        assertEquals(1, merged.size)
        val item = merged.single()
        assertTrue(item.manualPickedUp)
        assertEquals(ParcelStatus.PICKED_UP, item.status)
    }

    @Test
    fun manualPickupMarksFromStore_locksStatusEvenIfFreshIncomingArrives() {
        val mark = ManualPickupMark(
            recordId = "deleted-or-archived",
            trackingNo = "JD0123456789012",
            normalizedStation = "京东自提柜",
            pickupCode = "739201",
            markedAt = baseTime,
        )
        val incomingFromProvider = ParcelRecord(
            id = "jd-fresh",
            trackingNo = "JD0123456789012",
            pickupCode = "739201",
            station = "京东自提柜",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.JD),
            updatedAt = baseTime + oneHour,
        )

        val merged = ParcelMerger.mergeAll(
            existing = emptyList(),
            incoming = listOf(incomingFromProvider),
            manualPickups = listOf(mark),
        )
        assertEquals(1, merged.size)
        assertEquals(ParcelStatus.PICKED_UP, merged.single().status)
        assertTrue(merged.single().manualPickedUp)
        assertFalse(merged.single().status == ParcelStatus.PENDING_PICKUP)
    }

    @Test
    fun deterministicPlatformOrderId_deduplicatesPlaceholdersAndCoalescesWhenTrackingNoResolves() {
        val pddPlaceholder1 = ParcelRecord(
            id = "pdd_order_261127-888",
            trackingNo = null,
            title = "纯棉床单四件套",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            latestTrace = "待收货",
            updatedAt = baseTime,
        )
        val pddPlaceholder2 = pddPlaceholder1.copy(updatedAt = baseTime + oneHour)

        // 同订单号无单号占位记录跨轮同步绝不产生重复卡片
        val step1 = ParcelMerger.mergeAll(listOf(pddPlaceholder1), listOf(pddPlaceholder2))
        assertEquals(1, step1.size)

        // 小米先入库了同一真实运单号（但无商品名）
        val xiaomiWaybill = ParcelRecord(
            id = "xm_79126955055649",
            trackingNo = "79126955055649",
            carrier = "中通快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "快件已到达校园派送网点",
            updatedAt = baseTime + 2 * oneHour,
        )
        val step2 = ParcelMerger.mergeAll(step1, listOf(xiaomiWaybill))
        assertEquals(2, step2.size)

        // 拼多多二级物流页解析出真实运单号后：自动融合进小米运单并吸附清理掉旧占位记录，最终仅保留 1 条完整卡片（并带入封面图）
        val pddResolved = pddPlaceholder1.copy(
            trackingNo = "79126955055649",
            carrier = "中通快递",
            imageUrl = "//t00img.yangkeduo.com/bedding.jpg",
            updatedAt = baseTime + 3 * oneHour,
        )
        val step3 = ParcelMerger.mergeAll(step2, listOf(pddResolved))
        assertEquals(1, step3.size)
        val finalItem = step3.single()
        assertEquals("79126955055649", finalItem.trackingNo)
        assertEquals("纯棉床单四件套", finalItem.title)
        assertEquals("https://t00img.yangkeduo.com/bedding.jpg", finalItem.imageUrl)
        assertEquals(setOf(ParcelSource.XIAOMI, ParcelSource.PDD), finalItem.sources)
    }

    @Test
    fun unshippedToShippedAndLegacySplitCards_coalesceIntoSingleFinalStateAcrossAllPlatforms() {
        // 1. 模拟升级前旧版遗留的「同一淘宝订单分成未发货 + 已发货两张卡」脏状态：
        //    - 旧版未发货卡：id = "tb_order_4289001", trackingNo = null, updatedAt 甚至略晚于快递揽收扫描时间
        //    - 旧版已发货卡：id = "tb_YT7659599117657", trackingNo = "YT7659599117657"
        val legacyUnshipped = ParcelRecord(
            id = "tb_order_4289001",
            trackingNo = null,
            title = "【小红书同款】山茶花香氛洗衣液",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "买家已付款",
            deliveryStage = DeliveryStage.UNSHIPPED,
            updatedAt = baseTime + 2 * oneHour,
        )
        val legacyShipped = ParcelRecord(
            id = "tb_YT7659599117657",
            trackingNo = "YT7659599117657",
            carrier = "圆通速递",
            title = "【小红书同款】山茶花香氛洗衣液",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "包裹正在等待揽收",
            deliveryStage = DeliveryStage.SHIPPED,
            updatedAt = baseTime + oneHour,
        )

        // 新版淘宝同步以确定性订单号 tb_order_4289001 返回已发货状态：
        // 必须自动吸附合并旧版分叉的两张卡为 1 张，且强制采用更靠后的 SHIPPED 阶段与轨迹文案（即使未发货卡时间更新）
        val freshShipped = ParcelRecord(
            id = "tb_order_4289001",
            platformOrderId = "tb_order_4289001",
            trackingNo = "YT7659599117657",
            carrier = "圆通速递",
            title = "【小红书同款】山茶花香氛洗衣液",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "包裹正在等待揽收",
            deliveryStage = DeliveryStage.SHIPPED,
            updatedAt = baseTime + oneHour,
        )
        val healed = ParcelMerger.mergeAll(
            existing = listOf(legacyShipped, legacyUnshipped),
            incoming = listOf(freshShipped),
        )
        assertEquals(1, healed.size)
        val unified = healed.single()
        assertEquals("YT7659599117657", unified.trackingNo)
        assertEquals("圆通速递", unified.carrier)
        assertEquals(DeliveryStage.SHIPPED, unified.deliveryStage)
        assertEquals("包裹正在等待揽收", unified.latestTrace)
        assertEquals("tb_order_4289001", unified.platformOrderId)

        // 2. 即使后续某次同步 SSR 超时回退为无单号占位（id = tb_order_4289001, trackingNo = null, updatedAt 更大），
        //    也必须凭借 platformOrderId 命中同一卡片，绝不分裂出新卡片，且保留已有运单号与真实物流轨迹
        val ssrTimeoutFallback = ParcelRecord(
            id = "tb_order_4289001",
            platformOrderId = "tb_order_4289001",
            trackingNo = null,
            title = "【小红书同款】山茶花香氛洗衣液",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "卖家已发货",
            deliveryStage = DeliveryStage.SHIPPED,
            updatedAt = baseTime + 5 * oneHour,
        )
        val afterTimeout = ParcelMerger.mergeAll(healed, listOf(ssrTimeoutFallback))
        assertEquals(1, afterTimeout.size)
        assertEquals("YT7659599117657", afterTimeout.single().trackingNo)
        assertEquals("包裹正在等待揽收", afterTimeout.single().latestTrace)

        // 3. 同一商品的不同订单（tb_order_4289002 未发货）绝不误合并，必须保持 2 条独立订单
        val secondOrderSameProduct = ParcelRecord(
            id = "tb_order_4289002",
            platformOrderId = "tb_order_4289002",
            trackingNo = null,
            title = "【小红书同款】山茶花香氛洗衣液",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "买家已付款",
            deliveryStage = DeliveryStage.UNSHIPPED,
            updatedAt = baseTime + 6 * oneHour,
        )
        val withSecondOrder = ParcelMerger.mergeAll(afterTimeout, listOf(secondOrderSameProduct))
        assertEquals(2, withSecondOrder.size)

        // 4. 未发货占位 + 驿站尾号通知已存在时，淘宝发货拿到完整运单号后当轮直接三合一
        val notifOnlyTail = ParcelRecord(
            id = "notif_tail_9988",
            trackingNo = null,
            trackingTail = "9988",
            station = "南区菜鸟驿站",
            pickupCode = "3-1-9988",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.NOTIFICATION),
            updatedAt = baseTime + 7 * oneHour,
        )
        val tbUnshipped2 = ParcelRecord(
            id = "tb_order_99002",
            platformOrderId = "tb_order_99002",
            trackingNo = null,
            title = "抽纸整箱",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.TAOBAO),
            latestTrace = "买家已付款",
            deliveryStage = DeliveryStage.UNSHIPPED,
            updatedAt = baseTime + 6 * oneHour,
        )
        val tbShipped2 = tbUnshipped2.copy(
            trackingNo = "YT1122334459988",
            trackingTail = "9988",
            carrier = "圆通速递",
            latestTrace = "包裹正在等待揽收",
            deliveryStage = DeliveryStage.SHIPPED,
            updatedAt = baseTime + 7 * oneHour,
        )
        val triMerged = ParcelMerger.mergeAll(listOf(tbUnshipped2, notifOnlyTail), listOf(tbShipped2))
        assertEquals(1, triMerged.size)
        assertEquals("YT1122334459988", triMerged.single().trackingNo)
        assertEquals("抽纸整箱", triMerged.single().title)
        assertEquals("3-1-9988", triMerged.single().pickupCode)
        assertEquals(ParcelStatus.PENDING_PICKUP, triMerged.single().status)
    }

    @Test
    fun jdSubParcelSuffixAndConservativeXiaomiFallbackReconciliation_deduplicateSafely() {
        // 1. 京东子母件单号后缀 `-1-1-` 归一化后与小米主单号一级精准合并
        val jdSubParcel = ParcelRecord(
            id = "jd_order_8001",
            platformOrderId = "jd_order_8001",
            trackingNo = "JDVA12345678901-1-1-",
            title = "京东子母件测试商品",
            imageUrl = "https://img10.360buyimg.com/n2/sub.jpg",
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.JD),
            titleSource = ParcelSource.JD,
            updatedAt = baseTime,
        )
        val xmMain = ParcelRecord(
            id = "xm_JDVA12345678901",
            trackingNo = "JDVA12345678901",
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "快件已到达南昌转运中心",
            updatedAt = baseTime + oneHour,
        )
        val mergedSub = ParcelMerger.mergeAll(listOf(xmMain), listOf(jdSubParcel))
        assertEquals(1, mergedSub.size)
        assertEquals("JDVA12345678901", mergedSub.single().trackingNo)
        assertEquals("京东子母件测试商品", mergedSub.single().title)
        assertEquals(setOf(ParcelSource.JD, ParcelSource.XIAOMI), mergedSub.single().sources)

        // 2. A 级跨源防重：电商无单号但轨迹正文与小米快递高度重合 -> 自动融合（保留电商商品名与封面 + 小米单号与轨迹）
        val jdNoTrackingWithTrace = ParcelRecord(
            id = "jd_order_8002",
            platformOrderId = "jd_order_8002",
            trackingNo = null,
            title = "蓝牙机械键盘",
            imageUrl = "https://img10.360buyimg.com/n2/kb.jpg",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.JD),
            titleSource = ParcelSource.JD,
            latestTrace = "运输中 · 快件已离开广州白云中转场，正在发往南昌集散中心",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime,
        )
        val xmSameTrace = ParcelRecord(
            id = "xm_SF1122334455",
            trackingNo = "SF1122334455",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "快件已离开广州白云中转场，正在发往南昌集散中心",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime + 2 * oneHour,
        )
        val traceMerged = ParcelMerger.mergeAll(listOf(xmSameTrace), listOf(jdNoTrackingWithTrace))
        assertEquals(1, traceMerged.size)
        assertEquals("SF1122334455", traceMerged.single().trackingNo)
        assertEquals("蓝牙机械键盘", traceMerged.single().title)
        assertEquals("https://img10.360buyimg.com/n2/kb.jpg", traceMerged.single().imageUrl)
        assertEquals(setOf(ParcelSource.JD, ParcelSource.XIAOMI), traceMerged.single().sources)

        // 3. B 级严格一对一兜底：仅 1 笔无单号活跃京东单 & 仅 1 笔未认领的京东快递小米活跃单 -> 自动合一
        val jdTrackless = ParcelRecord(
            id = "jd_order_8003",
            platformOrderId = "jd_order_8003",
            trackingNo = null,
            title = "Type-C 快充线",
            imageUrl = "https://img10.360buyimg.com/n2/cable.jpg",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.JD),
            titleSource = ParcelSource.JD,
            latestTrace = "等待收货",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime,
        )
        val xmJdUnclaimed = ParcelRecord(
            id = "xm_JDVE9988776655",
            trackingNo = "JDVE9988776655",
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "快件已由北京分拣中心发出",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime + oneHour,
        )
        val oneToOneMerged = ParcelMerger.mergeAll(listOf(xmJdUnclaimed), listOf(jdTrackless))
        assertEquals(1, oneToOneMerged.size)
        assertEquals("JDVE9988776655", oneToOneMerged.single().trackingNo)
        assertEquals("Type-C 快充线", oneToOneMerged.single().title)
        assertEquals("快件已由北京分拣中心发出", oneToOneMerged.single().latestTrace)
        assertEquals(setOf(ParcelSource.JD, ParcelSource.XIAOMI), oneToOneMerged.single().sources)

        // 4. 防误杀护栏 1：同时存在 2 笔无单号京东单与 2 笔京东快递小米单（多对多有歧义、无轨迹重合）-> 坚决不乱合
        val jdTrackless2 = jdTrackless.copy(id = "jd_order_8004", platformOrderId = "jd_order_8004", title = "第二件京东商品")
        val xmJdUnclaimed2 = xmJdUnclaimed.copy(id = "xm_JDVE9988776699", trackingNo = "JDVE9988776699", latestTrace = "快件已由上海分拣中心发出")
        val ambiguous = ParcelMerger.mergeAll(
            listOf(xmJdUnclaimed, xmJdUnclaimed2),
            listOf(jdTrackless, jdTrackless2),
        )
        assertEquals(4, ambiguous.size)

        // 5. 防误杀护栏 2：1 笔无单号京东单 + 1 笔非京东快递（如亲友自寄顺丰）且无轨迹重合 -> 绝不误并
        val friendSf = ParcelRecord(
            id = "xm_SF888777666",
            trackingNo = "SF888777666",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "顺丰速运已收取快件",
            updatedAt = baseTime + oneHour,
        )
        val safeSeparate = ParcelMerger.mergeAll(listOf(friendSf), listOf(jdTrackless))
        assertEquals(2, safeSeparate.size)

        // 6. 精确还原实机现象：京东自营在小米快递里把 16 位订单号 (3698420006456889) 当 mailNo，
        //    而京东自己拿到了真实 JD 运单号 (JD0271968007361) 且轨迹被「收货地址：...」污染；
        //    无论谁先入库，都必须精确合一为唯一京东卡：保留真实 JD0271968007361、京东商品名/封面、以及小米的真实物流轨迹！
        val realJdCard = ParcelRecord(
            id = "jd_order_3698420006456889",
            platformOrderId = "jd_order_3698420006456889",
            trackingNo = "JD0271968007361",
            title = "京东京造消毒液750g 衣物消毒水",
            imageUrl = "https://img10.360buyimg.com/n2/disinfectant.jpg",
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.JD),
            titleSource = ParcelSource.JD,
            latestTrace = "收货地址：江西新余市渝水区水西镇新余学院学生公寓10栋",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime + 2 * oneHour,
        )
        val realXiaomiOrderIdCard = ParcelRecord(
            id = "xm_3698420006456889",
            trackingNo = "3698420006456889",
            carrier = "京东快递",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            latestTrace = "您的订单已离开【南昌T8发货区】，正在发往下一站【南昌集散分拣中心】的路上",
            deliveryStage = DeliveryStage.IN_TRANSIT,
            updatedAt = baseTime + oneHour,
        )
        for (pair in listOf(
            listOf(realJdCard) to listOf(realXiaomiOrderIdCard),
            listOf(realXiaomiOrderIdCard) to listOf(realJdCard),
            listOf(realJdCard, realXiaomiOrderIdCard) to listOf(realJdCard),
        )) {
            val fusedList = ParcelMerger.mergeAll(pair.first, pair.second)
            assertEquals(1, fusedList.size)
            val only = fusedList.single()
            assertEquals("JD0271968007361", only.trackingNo)
            assertEquals("jd_order_3698420006456889", only.platformOrderId)
            assertEquals("京东京造消毒液750g 衣物消毒水", only.title)
            assertEquals("https://img10.360buyimg.com/n2/disinfectant.jpg", only.imageUrl)
            assertEquals(setOf(ParcelSource.JD, ParcelSource.XIAOMI), only.sources)
            assertEquals(
                "您的订单已离开【南昌T8发货区】，正在发往下一站【南昌集散分拣中心】的路上",
                only.latestTrace,
            )
        }
    }
}
