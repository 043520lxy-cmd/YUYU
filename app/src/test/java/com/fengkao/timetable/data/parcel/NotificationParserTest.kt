package com.fengkao.timetable.data.parcel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationParserTest {

    // ---------------------------------------------------------------- 各大主流校园快递与驿站取件文案

    @Test
    fun parseCainiaoStationSmsAndAppPush() {
        val sms = "【菜鸟驿站】您的圆通包裹已到南区商业街菜鸟驿站，请凭12-3-4567前往取件，有问题联系13800138000"
        val parsedSms = NotificationParser.parseNotification(sms)
        assertNotNull(parsedSms)
        assertEquals("12-3-4567", parsedSms!!.pickupCode)
        assertEquals("南区商业街菜鸟驿站", parsedSms.station)
        assertEquals("圆通速递", parsedSms.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsedSms.status)

        val appPush = NotificationParser.parseNotification(
            text = "您的中通快递(尾号3456)已到达【一食堂菜鸟驿站】，取件码 A2-1088，请及时取件。",
            title = "包裹到站通知",
            packageName = "com.cainiao.wireless",
        )
        assertNotNull(appPush)
        assertEquals("A2-1088", appPush!!.pickupCode)
        assertEquals("一食堂菜鸟驿站", appPush.station)
        assertEquals("3456", appPush.trackingTail)
        assertEquals("中通快递", appPush.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, appPush.status)
    }

    @Test
    fun parseHiveboxLockerSms_8DigitCodeAndStorageHours() {
        val sms = "【丰巢】您的顺丰快件已存入3号楼丰巢智能柜，凭取件码82910463取件（尾号9012）。保管期18小时，详询95333。"
        val parsed = NotificationParser.parseNotification(sms)
        assertNotNull(parsed)
        assertEquals("82910463", parsed!!.pickupCode)
        assertEquals("3号楼丰巢智能柜", parsed.station)
        assertEquals("9012", parsed.trackingTail)
        assertEquals("顺丰速运", parsed.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsed.status)
    }

    @Test
    fun parseTuxiLifeSms_ignoresBusinessHoursAndPhone() {
        val sms = "【兔喜生活】您的中通包裹已到北门兔喜快递超市，请凭取件码 2-4-5012 领取，运单后四位6677，营业时间09:00-21:00，电话15900001111"
        val parsed = NotificationParser.parseNotification(sms)
        assertNotNull(parsed)
        assertEquals("2-4-5012", parsed!!.pickupCode)
        assertEquals("北门兔喜快递超市", parsed.station)
        assertEquals("6677", parsed.trackingTail)
        assertEquals("中通快递", parsed.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsed.status)
    }

    @Test
    fun parseMamaStationSms_extractsFullTrackingNoAndCode() {
        val sms = "【妈妈驿站】您的圆通包裹(YT7512345678901)已到西区妈妈驿站，请凭取件码 8-2036 领取。"
        val parsed = NotificationParser.parseNotification(sms)
        assertNotNull(parsed)
        assertEquals("8-2036", parsed!!.pickupCode)
        assertEquals("西区妈妈驿站", parsed.station)
        assertEquals("YT7512345678901", parsed.trackingNo)
        assertEquals("8901", parsed.trackingTail)
        assertEquals("圆通速递", parsed.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsed.status)
    }

    @Test
    fun parseDuoduoMaicaiAndPddStationSms() {
        val duoduo = "【多多买菜】您的极兔包裹已到校内多多买菜代收点，取件码：D12-0834，请及时取件（尾号7788）。"
        val parsed1 = NotificationParser.parseNotification(duoduo)
        assertNotNull(parsed1)
        assertEquals("D12-0834", parsed1!!.pickupCode)
        assertEquals("校内多多买菜代收点", parsed1.station)
        assertEquals("7788", parsed1.trackingTail)
        assertEquals("极兔速递", parsed1.carrier)

        val pdd = "【拼多多】您的包裹已到达商业街拼多多驿站，凭取件码 9-2-3301 取件（单号JT5210987654321）。"
        val parsed2 = NotificationParser.parseNotification(pdd)
        assertNotNull(parsed2)
        assertEquals("9-2-3301", parsed2!!.pickupCode)
        assertEquals("商业街拼多多驿站", parsed2.station)
        assertEquals("JT5210987654321", parsed2.trackingNo)
        assertEquals("4321", parsed2.trackingTail)
        assertEquals("极兔速递", parsed2.carrier)
    }

    @Test
    fun parseJdExpressAndSelfPickupLocker() {
        val jdLocker = "【京东快递】您的京东快件JDVA12345678901已放入图书馆京东自提柜，提货码 739201，请于24小时内取件。"
        val parsed = NotificationParser.parseNotification(jdLocker)
        assertNotNull(parsed)
        assertEquals("739201", parsed!!.pickupCode)
        assertEquals("图书馆京东自提柜", parsed.station)
        assertEquals("JDVA12345678901", parsed.trackingNo)
        assertEquals("8901", parsed.trackingTail)
        assertEquals("京东快递", parsed.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsed.status)
    }

    @Test
    fun parseSfExpressPickupAndInTransitNotifications() {
        val sfStation = "【顺丰速运】您的快件SF1423567890123已到达学校顺丰服务点，请凭取件码 SF-208 领取，派件员18800001111。"
        val parsedPickup = NotificationParser.parseNotification(sfStation)
        assertNotNull(parsedPickup)
        assertEquals("SF-208", parsedPickup!!.pickupCode)
        assertEquals("学校顺丰服务点", parsedPickup.station)
        assertEquals("SF1423567890123", parsedPickup.trackingNo)
        assertEquals("0123", parsedPickup.trackingTail)
        assertEquals("顺丰速运", parsedPickup.carrier)
        assertEquals(ParcelStatus.PENDING_PICKUP, parsedPickup.status)

        val sfDelivering = "【顺丰速运】您的快件(单号:SF1509876543210)正在派送中，请保持电话畅通。"
        val parsedTransit = NotificationParser.parseNotification(sfDelivering)
        assertNotNull(parsedTransit)
        assertNull(parsedTransit!!.pickupCode)
        assertEquals("SF1509876543210", parsedTransit.trackingNo)
        assertEquals("3210", parsedTransit.trackingTail)
        assertEquals("顺丰速运", parsedTransit.carrier)
        assertEquals(ParcelStatus.IN_TRANSIT, parsedTransit.status)
    }

    // ---------------------------------------------------------------- 误报过滤：验证码 / 金额 / 银行尾号 / 纯数字

    @Test
    fun filterFalsePositives_pureDigitsOtpBankSmsAndAmountsReturnNull() {
        val falsePositives = listOf(
            // 纯数字验证码、手机号、纯长数字流水号、金额
            "482910",
            "8899",
            "13800138000",
            "75812345678901",
            "128.50",
            "12-3-4567", // 无任何驿站或取件语境的纯连字符数字
            // 快递/电商平台发来的登录与安全验证码短信
            "【菜鸟】您的验证码为 482910，请在5分钟内完成验证，切勿泄露给他人。",
            "【丰巢】您的动态验证码为 391024，有效期3分钟，请勿泄露。",
            "【顺丰速运】登录随机码：839201，有效期10分钟，非本人操作请忽略。",
            "【京东】验证码 661209，用于账号手机绑定安全验证，请勿向他人提供。",
            "【拼多多】您的手机验证码是 918273，请勿告诉他人。",
            // 含「尾号」与金额的银行动账通知
            "【招商银行】您尾号8899的储蓄卡于11月27日14:20消费人民币128.50元，活期余额3020.00元。",
            "【支付宝】成功收款 25.00 元，点击查看账单详情。",
            // 营销与普通聊天消息
            "【拼多多】双11返场满300减50，点击 https://pdd.cn/abc123456789 立即抢购，退订回T",
            "今晚7点去二食堂吃饭吗？房间号302",
        )

        for (noise in falsePositives) {
            assertNull(
                "NotificationParser should reject noise: $noise",
                NotificationParser.parseNotification(noise),
            )
        }
    }
}
