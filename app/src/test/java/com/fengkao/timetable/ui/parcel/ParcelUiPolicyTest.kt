package com.fengkao.timetable.ui.parcel

import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.IdentityCodePrefs
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.data.parcel.ParcelAccount
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.data.parcel.ParcelRefreshTime
import com.fengkao.timetable.data.parcel.ParcelSource
import com.fengkao.timetable.data.parcel.ParcelStatus
import com.fengkao.timetable.data.parcel.ParcelSyncScheduler
import com.fengkao.timetable.ui.service.ServiceDestination
import com.fengkao.timetable.ui.service.ServiceEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ParcelUiPolicyTest {

    @Test
    fun identityCodePrefs_defaultsAndPreservesCustomOrder() {
        val defaults = IdentityCodePrefs()
        assertTrue(defaults.autoBrighten)
        assertFalse(defaults.directJumpApp)
        assertEquals(
            listOf(
                IdentityPlatform.PDD,
                IdentityPlatform.TAOBAO,
                IdentityPlatform.JD,
                IdentityPlatform.CAINIAO,
            ),
            defaults.visiblePlatforms(),
        )

        val reordered = IdentityCodePrefs(
            orderedIds = listOf("taobao", "cainiao"),
            hiddenIds = setOf("jd"),
        )
        assertEquals(
            listOf(
                IdentityPlatform.TAOBAO,
                IdentityPlatform.CAINIAO,
                IdentityPlatform.PDD,
            ),
            reordered.visiblePlatforms(),
        )

        // 即使异常隐藏全部平台，也至少兜底保留一个可用平台
        val allHidden = IdentityCodePrefs(hiddenIds = IdentityPlatform.entries.mapTo(mutableSetOf()) { it.id })
        assertEquals(listOf(IdentityPlatform.PDD), allHidden.visiblePlatforms())
    }

    @Test
    fun platformSessionCleaner_buildsExpiredCookieHeadersForTargetDomainOnly() {
        val rawCookies = "pdd_user_id=10001; PDDAccessToken=abc_xyz; api_uid=uid123"
        val headers = PlatformSessionCleaner.buildExpiredSetCookieHeaders(
            rawCookieHeader = rawCookies,
            rootDomain = "yangkeduo.com",
            hostDomain = "mobile.yangkeduo.com",
        )

        assertEquals(27, headers.size)
        assertTrue(headers.any { it.startsWith("PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0;") })
        assertTrue(headers.any { it.contains("SameSite=None") && it.startsWith("PDDAccessToken=; Domain=.yangkeduo.com;") })
        assertTrue(headers.any { it.startsWith("PDDAccessToken=; Domain=mobile.yangkeduo.com; Max-Age=0;") })
        assertTrue(headers.none { it.contains("taobao.com") || it.contains("jd.com") })
        assertEquals("taobao.com", PlatformSessionCleaner.extractRegistrableDomain("havanalogin.taobao.com"))
        assertEquals("cainiao.com", PlatformSessionCleaner.extractRegistrableDomain("page.cainiao.com"))
    }

    @Test
    fun serviceEntries_registersCampusParcelInQuickGridWithoutAdjacentToneClash() {
        val top7 = ServiceEntries.take(7)
        val parcelEntry = top7.firstOrNull { it.id == "parcel" }
        requireNotNull(parcelEntry)
        assertEquals("校园快递", parcelEntry.label)
        assertTrue(parcelEntry.destination is ServiceDestination.Parcel)

        // 第一行 4 格与第二行 3 格检查水平与垂直相邻格不撞色
        val row1 = top7.take(4)
        val row2 = top7.drop(4).take(3)
        for (i in 0 until row1.lastIndex) {
            assertNotEquals("Row 1 adjacent tone clash at $i", row1[i].tone, row1[i + 1].tone)
        }
        for (i in 0 until row2.lastIndex) {
            assertNotEquals("Row 2 adjacent tone clash at $i", row2[i].tone, row2[i + 1].tone)
        }
        for (col in row2.indices) {
            assertNotEquals("Vertical tone clash at col $col", row1[col].tone, row2[col].tone)
        }
    }

    @Test
    fun identityCodeUrls_pointToVerifiedLiveEndpoints() {
        // 淘宝必须使用自身独立的取件身份码页（last-mile-fe/end-collect-platform/identity-code），不得复用菜鸟 authCode.html
        assertEquals(
            "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?source=ST_HOME_ICON",
            TAOBAO_IDENTITY_URL,
        )
        assertNotEquals(TAOBAO_IDENTITY_URL, CAINIAO_WEB_IDENTITY_URL)
        assertFalse(TAOBAO_IDENTITY_URL.contains("cn-yz/multi-activity/authCode.html"))
        assertTrue(TAOBAO_IDENTITY_ENHANCER_JS.contains("location.origin !== 'https://pages-fast.m.taobao.com'"))
        assertTrue(TAOBAO_IDENTITY_ENHANCER_JS.contains("/last-mile-fe/end-collect-platform/identity-code"))
        assertTrue("pages-fast.m.taobao.com" in IdentityPlatform.TAOBAO.isolatedDomains)
        assertTrue("pages-fast.m.taobao.com" in EcommerceSessionPlatform.TAOBAO.cookieHarvestHosts)
        assertTrue(EcommerceSessionPlatform.TAOBAO.allowsDomain("pages-fast.m.taobao.com"))

        val taobaoDeepLink = IdentityDeepLinks.buildTaobaoIdentityDeepLink()
        assertTrue(taobaoDeepLink.startsWith("taobao://m.taobao.com/tbopen/index.html?h5Url="))
        assertTrue(taobaoDeepLink.contains("pages-fast.m.taobao.com"))
        assertFalse(taobaoDeepLink.contains("authCode.html"))

        assertTrue(CAINIAO_WEB_IDENTITY_URL.startsWith("https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html"))
        assertEquals("https://mobile.yangkeduo.com/mdkd/identificationCode", PDD_WEB_PICKUP_URL)
        assertEquals("https://mobile.yangkeduo.com/mdkd/package", PDD_WEB_PACKAGES_URL)
        assertEquals("https://convenient-h5.jd.com/identityCode?channel=xueshengjirukou", JD_WEB_IDENTITY_URL)
        assertTrue(JD_IDENTITY_ENHANCER_JS.contains("location.origin !== 'https://convenient-h5.jd.com'"))
        assertTrue("convenient-h5.jd.com" in IdentityPlatform.JD.isolatedDomains)
        assertTrue("lop-proxy.jd.com" in IdentityPlatform.JD.isolatedDomains)

        // 验证京东根域 Cookie 桥接：即使只有 home.m.jd.com 或保险箱含 pt_key，也会同步至 .jd.com 供 convenient-h5 / lop-proxy 鉴权
        val jdFromHome = IdentityWebCookieSync.planJdBridgeWrites(
            liveRootRaw = "",
            liveHomeRaw = "pt_key=HOME_PT_KEY; pt_pin=jd_user1",
            vaultCookies = mapOf("pt_key" to "OLD_VAULT_KEY"),
        )
        assertTrue(jdFromHome.any { it.url == "https://jd.com" && it.setCookieHeader == "pt_key=HOME_PT_KEY; Domain=.jd.com; Path=/; Secure; SameSite=None" })
        val jdRootAlreadyValid = IdentityWebCookieSync.planJdBridgeWrites(
            liveRootRaw = "pt_key=ROOT_LIVE; pt_pin=jd_user1",
            liveHomeRaw = "",
            vaultCookies = mapOf("pt_key" to "OLD_VAULT_KEY"),
        )
        assertTrue(jdRootAlreadyValid.isEmpty())
    }

    @Test
    fun identityWebCookieSync_taobao_prefersLiveCookiesAndSetsSameSiteNoneForCrossDomainMtop() {
        val ops = IdentityWebCookieSync.planTaobaoBridgeWrites(
            liveRootRaw = "unb=2200999; sgcookie=LIVE_SG; cookie2=LIVE_C2",
            liveSubdomainRaws = listOf("sub_only=should_not_leak_to_root"),
            vaultCookiesByDomain = mapOf(
                "taobao.com" to mapOf("unb" to "1100111", "sgcookie" to "STALE_SG", "cookie2" to "STALE_C2"),
            ),
        )
        // 绝不用保险箱旧值覆写实时有效会话，且全部携带 SameSite=None; Secure 供 page.cainiao.com → h5api.m.taobao.com 跨站鉴权
        assertTrue(ops.any { it.url == "https://taobao.com" && it.setCookieHeader == "sgcookie=LIVE_SG; Domain=.taobao.com; Path=/; Secure; SameSite=None" })
        assertTrue(ops.any { it.url == "https://taobao.com" && it.setCookieHeader == "cookie2=LIVE_C2; Domain=.taobao.com; Path=/; Secure; SameSite=None" })
        assertTrue(ops.none { it.setCookieHeader.contains("STALE_") })
        assertTrue(ops.none { it.setCookieHeader.contains("sub_only") })

        // 当 WebView 缺少登录态时，从保险箱按原域分别恢复 .taobao.com 与 .cainiao.com
        val restored = IdentityWebCookieSync.planTaobaoBridgeWrites(
            liveRootRaw = "cna=guest_only",
            liveCainiaoRaw = null,
            vaultCookiesByDomain = mapOf(
                "taobao.com" to mapOf("unb" to "2200888", "sgcookie" to "VAULT_SG"),
                "cainiao.com" to mapOf("cn_sid" to "CN_123"),
            ),
        )
        assertTrue(restored.any { it.url == "https://taobao.com" && it.setCookieHeader == "sgcookie=VAULT_SG; Domain=.taobao.com; Path=/; Secure; SameSite=None" })
        assertTrue(restored.any { it.url == "https://cainiao.com" && it.setCookieHeader == "cn_sid=CN_123; Domain=.cainiao.com; Path=/; Secure; SameSite=None" })
    }

    @Test
    fun identityWebCookieSync_pdd_resolvesDuplicateTokenAndMirrorsToApiPinduoduoCom() {
        // 场景 1：旧版遗留 Domain=.yangkeduo.com 的旧 Token 与刚登录的 host-only 新 Token 冲突
        val ops = IdentityWebCookieSync.planPddBridgeWrites(
            liveMobileRaw = "PDDAccessToken=FRESH_TOK; PDDAccessToken=OLD_TOK; pdd_user_id=880011; pdd_user_uin=UIN_ABC",
            liveRootRaw = "PDDAccessToken=OLD_TOK; api_uid=UID_1",
            vaultCookies = mapOf("PDDAccessToken" to "VAULT_OLD"),
        )
        // 必须清除 .yangkeduo.com 上的过期冲突副本
        assertTrue(ops.any { it.url == "https://yangkeduo.com" && it.setCookieHeader.startsWith("PDDAccessToken=; Domain=.yangkeduo.com; Max-Age=0;") })
        // 必须将最新 FRESH_TOK 与用户标识镜像至 api.pinduoduo.com（.pinduoduo.com + SameSite=None; Secure），消除 40001 循环
        assertTrue(ops.any { it.url == "https://api.pinduoduo.com" && it.setCookieHeader == "PDDAccessToken=FRESH_TOK; Domain=.pinduoduo.com; Path=/; Secure; SameSite=None" })
        assertTrue(ops.any { it.url == "https://api.pinduoduo.com" && it.setCookieHeader == "pdd_user_id=880011; Domain=.pinduoduo.com; Path=/; Secure; SameSite=None" })
        assertTrue(ops.none { it.setCookieHeader.contains("VAULT_OLD") })

        // 场景 2：冷启动无实时 Cookie 时从保险箱恢复，写入 host-only mobile.yangkeduo.com（绝不再写 Domain=.yangkeduo.com）并镜像至 .pinduoduo.com
        val hydrated = IdentityWebCookieSync.planPddBridgeWrites(
            liveMobileRaw = null,
            liveRootRaw = null,
            vaultCookies = mapOf("PDDAccessToken" to "VAULT_TOK", "pdd_user_id" to "770022"),
        )
        assertTrue(hydrated.any { it.url == "https://mobile.yangkeduo.com" && it.setCookieHeader == "PDDAccessToken=VAULT_TOK; Path=/; Secure; SameSite=None" })
        assertTrue(hydrated.none { it.setCookieHeader.contains("Domain=.yangkeduo.com") })
        assertTrue(hydrated.any { it.url == "https://api.pinduoduo.com" && it.setCookieHeader == "PDDAccessToken=VAULT_TOK; Domain=.pinduoduo.com; Path=/; Secure; SameSite=None" })
    }

    @Test
    fun parcelHomeTabsAndOrderClassifier_onlyKeepPendingAndPickedUp_andGroupOrdersByPlatformWithoutDuplicate() {
        assertEquals(listOf(ParcelTab.PENDING_PICKUP, ParcelTab.PICKED_UP), ParcelTab.entries)

        val fusedTaobaoXiaomi = ParcelRecord(
            id = "fused-tb",
            trackingNo = "YT10000008821",
            trackingTail = "8821",
            title = "降噪蓝牙耳机",
            station = "南区菜鸟驿站",
            pickupCode = "12-3-4567",
            status = ParcelStatus.PENDING_PICKUP,
            sources = setOf(ParcelSource.XIAOMI, ParcelSource.TAOBAO),
            updatedAt = 3_000L,
        )
        val pddOrder = ParcelRecord(
            id = "pdd_order_261127-1",
            title = "纯棉宿舍床单",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.PDD),
            updatedAt = 2_000L,
        )
        val pureXiaomi = ParcelRecord(
            id = "xm_SF999",
            trackingNo = "SF999888777666",
            carrier = "顺丰速运",
            status = ParcelStatus.IN_TRANSIT,
            sources = setOf(ParcelSource.XIAOMI),
            updatedAt = 1_000L,
        )
        val oldPickedJd = ParcelRecord(
            id = "jd_300188990011",
            trackingNo = "300188990011",
            title = "已取件的京东旧单不应出现在订单页",
            status = ParcelStatus.PICKED_UP,
            sources = setOf(ParcelSource.JD),
            updatedAt = 500L,
        )

        val all = listOf(fusedTaobaoXiaomi, pddOrder, pureXiaomi, oldPickedJd)
        val grouped = ParcelOrderClassifier.groupOrdersByPlatform(all)
        assertEquals(
            listOf(OrderPlatformGroup.TAOBAO, OrderPlatformGroup.PDD, OrderPlatformGroup.XIAOMI),
            grouped.map { it.platform },
        )
        // 融合件归属淘宝，不重复挂在小米全网下；已取件旧单默认不出现在「订单」页
        assertEquals(listOf("fused-tb"), grouped[0].orders.map { it.id })
        assertEquals(listOf("pdd_order_261127-1"), grouped[1].orders.map { it.id })
        assertEquals(listOf("xm_SF999"), grouped[2].orders.map { it.id })
        assertTrue(ParcelOrderClassifier.groupOrdersByPlatform(all, OrderPlatformGroup.JD).isEmpty())

        // 按单平台筛选「小米快递」时，严格采用唯一主平台归属（淘宝 > 京东 > 拼多多 > 小米快递）：
        // 已被淘宝/京东/拼多多认领的融合件绝不重复出现在「小米快递」Tab，小米只保留未被电商认领的兜底包裹
        val xiaomiOnly = ParcelOrderClassifier.groupOrdersByPlatform(all, OrderPlatformGroup.XIAOMI)
        assertEquals(listOf("xm_SF999"), xiaomiOnly.single().orders.map { it.id })

        val counts = ParcelOrderClassifier.countOrdersByPrimaryPlatform(all)
        assertEquals(1, counts[OrderPlatformGroup.TAOBAO])
        assertEquals(0, counts[OrderPlatformGroup.JD])
        assertEquals(1, counts[OrderPlatformGroup.PDD])
        assertEquals(1, counts[OrderPlatformGroup.XIAOMI])
        assertEquals(grouped.sumOf { it.orders.size }, counts.values.sum())

        // 全局搜索支持商品名、取件码、运单尾号、驿站与平台中文名
        assertEquals(listOf("fused-tb"), ParcelOrderClassifier.searchParcels(all, "8821").map { it.id })
        assertEquals(listOf("fused-tb"), ParcelOrderClassifier.searchParcels(all, "12-3-4567").map { it.id })
        assertEquals(listOf("pdd_order_261127-1"), ParcelOrderClassifier.searchParcels(all, "拼多多").map { it.id })
        assertEquals(listOf("xm_SF999"), ParcelOrderClassifier.searchParcels(all, "顺丰").map { it.id })

        // 订单页扁平视图：按待取件 → 运输中 → 已取件排序，计数严格不重复
        val flatAll = ParcelOrderClassifier.listFlatOrders(all)
        assertEquals(
            listOf("fused-tb", "pdd_order_261127-1", "xm_SF999", "jd_300188990011"),
            flatAll.map { it.id },
        )
        val flatCounts = ParcelOrderClassifier.countFlatOrdersByPrimaryPlatform(all)
        assertEquals(1, flatCounts[OrderPlatformGroup.TAOBAO])
        assertEquals(1, flatCounts[OrderPlatformGroup.JD])
        assertEquals(1, flatCounts[OrderPlatformGroup.PDD])
        assertEquals(1, flatCounts[OrderPlatformGroup.XIAOMI])
        assertEquals(flatAll.size, flatCounts.values.sum())
        assertEquals(
            listOf("jd_300188990011"),
            ParcelOrderClassifier.listFlatOrders(all, OrderPlatformGroup.JD).map { it.id },
        )
    }

    @Test
    fun refreshSchedule_defaultsNormalizeAndComputeNextTriggerAccurately() {
        assertEquals(
            listOf("00:00", "09:30", "11:30", "15:30", "17:00", "19:00"),
            ParcelRefreshTime.DEFAULTS.map { it.format() },
        )

        val normalized = ParcelRefreshTime.normalize(
            listOf(
                ParcelRefreshTime(19, 0),
                ParcelRefreshTime(9, 30),
                ParcelRefreshTime(9, 30),
                ParcelRefreshTime(25, 0),
                ParcelRefreshTime(-1, 10),
                ParcelRefreshTime(0, 0),
            )
        )
        assertEquals(
            listOf(
                ParcelRefreshTime(0, 0),
                ParcelRefreshTime(9, 30),
                ParcelRefreshTime(19, 0),
            ),
            normalized,
        )

        val zone = ZoneId.of("Asia/Shanghai")
        // 上午 08:15 -> 今日 09:30
        val morning = ZonedDateTime.of(2026, 4, 10, 8, 15, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 4, 10, 9, 30, 0, 0, zone),
            ParcelSyncScheduler.computeNextTriggerTime(morning, ParcelRefreshTime.DEFAULTS),
        )

        // 09:29:45（距离 09:30 不足 30 秒缓冲）-> 跳过 09:30，排程今日 11:30
        val nearSlot = ZonedDateTime.of(2026, 4, 10, 9, 29, 45, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 4, 10, 11, 30, 0, 0, zone),
            ParcelSyncScheduler.computeNextTriggerTime(nearSlot, ParcelRefreshTime.DEFAULTS),
        )

        // 19:05（今日所有时段已过）-> 顺延次日首个时段 00:00
        val evening = ZonedDateTime.of(2026, 4, 10, 19, 5, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 4, 11, 0, 0, 0, 0, zone),
            ParcelSyncScheduler.computeNextTriggerTime(evening, ParcelRefreshTime.DEFAULTS),
        )

        // 自定义时段测试 & 空列表返回 null
        val custom = listOf(ParcelRefreshTime(22, 15), ParcelRefreshTime(8, 5))
        assertEquals(
            ZonedDateTime.of(2026, 4, 10, 22, 15, 0, 0, zone),
            ParcelSyncScheduler.computeNextTriggerTime(evening, custom),
        )
        assertNull(ParcelSyncScheduler.computeNextTriggerTime(morning, emptyList()))
    }

    @Test
    fun hasAnyConfiguredSyncAccount_enablesAutoRemindForAnyActivePlatform() {
        assertFalse(ParcelUiState().hasAnyConfiguredSyncAccount)

        val taobaoOnly = ParcelUiState(
            ecommerceAccounts = mapOf(
                EcommerceSessionPlatform.TAOBAO to ParcelAccount(
                    id = EcommerceSessionPlatform.TAOBAO.accountId,
                    source = ParcelSource.TAOBAO,
                    displayName = "淘宝测试号",
                    enabled = true,
                    sessionExpired = false,
                ),
            ),
        )
        assertTrue(taobaoOnly.hasAnyConfiguredSyncAccount)

        val pausedTaobao = ParcelUiState(
            ecommerceAccounts = mapOf(
                EcommerceSessionPlatform.TAOBAO to ParcelAccount(
                    id = EcommerceSessionPlatform.TAOBAO.accountId,
                    source = ParcelSource.TAOBAO,
                    displayName = "淘宝测试号",
                    enabled = false,
                    sessionExpired = false,
                ),
            ),
        )
        assertFalse(pausedTaobao.hasAnyConfiguredSyncAccount)

        val expiredXiaomi = ParcelUiState(
            xiaomiAccount = ParcelAccount(
                id = "xiaomi_express",
                source = ParcelSource.XIAOMI,
                displayName = "小米账号",
                enabled = true,
                sessionExpired = true,
            ),
        )
        assertFalse(expiredXiaomi.hasAnyConfiguredSyncAccount)
    }

    @Test
    fun webLoginNavigationPolicy_handlesOfficialAppLinksUpgradesAndBlocksUnsupportedRedirects() {
        // 1. 拼多多：官方 HTTPS 放行、明文 HTTP 自动升 HTTPS；页面刚加载时无点击试探必须静默忽略（不弹跳转提示）
        val pdd = EcommerceSessionPlatform.PDD
        assertEquals(
            WebLoginNavigationAction.AllowInWebView,
            WebLoginNavigationPolicy.decide(
                rawUrl = "https://mobile.yangkeduo.com/login.html",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        assertEquals(
            WebLoginNavigationAction.UpgradeToHttps("https://mobile.yangkeduo.com/login.html"),
            WebLoginNavigationPolicy.decide(
                rawUrl = "http://mobile.yangkeduo.com/login.html",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        // 页面刚打开时自动试探 pinduoduo:// / intent:// / 下载回退页：未经用户点击一律静默忽略
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "pinduoduo://com.xunmeng.pinduoduo/login_auth?token=abc",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "intent://com.xunmeng.pinduoduo/login#Intent;scheme=pinduoduo;package=com.xunmeng.pinduoduo;end",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "https://a.app.qq.com/o/simple.jsp?pkgname=com.xunmeng.pinduoduo",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        // 仅当用户主动点击「打开拼多多 App」时才触发拉起官方应用
        assertTrue(
            WebLoginNavigationPolicy.decide(
                rawUrl = "pinduoduo://com.xunmeng.pinduoduo/login_auth?token=abc",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = true,
            ) is WebLoginNavigationAction.LaunchOfficialApp,
        )
        assertTrue(
            WebLoginNavigationPolicy.decide(
                rawUrl = "intent://com.xunmeng.pinduoduo/login#Intent;scheme=pinduoduo;package=com.xunmeng.pinduoduo;end",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = true,
            ) is WebLoginNavigationAction.LaunchOfficialApp,
        )
        // 已完成登录后不再跳出应用
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "pinduoduo://com.xunmeng.pinduoduo/promo_banner",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = true,
                userInitiated = true,
            ),
        )

        // 用户主动点击微信授权 / 触发应用宝下载回退：拦截并恢复登录页，不卡「正在跳转」
        val wechatAction = WebLoginNavigationPolicy.decide(
            rawUrl = "https://open.weixin.qq.com/connect/oauth2/authorize?appid=123",
            allowedRootDomains = pdd.allowedRootDomains,
            allowedAppSchemes = pdd.allowedAppSchemes,
            allowedAppPackages = pdd.allowedAppPackages,
            officialAppLabel = pdd.appDisplayName,
            authReady = false,
            userInitiated = true,
        )
        assertTrue(wechatAction is WebLoginNavigationAction.BlockUnsupportedRedirect && wechatAction.shouldRecoverLoginPage)

        val storeFallback = WebLoginNavigationPolicy.decide(
            rawUrl = "https://a.app.qq.com/o/simple.jsp?pkgname=com.xunmeng.pinduoduo",
            allowedRootDomains = pdd.allowedRootDomains,
            allowedAppSchemes = pdd.allowedAppSchemes,
            allowedAppPackages = pdd.allowedAppPackages,
            officialAppLabel = pdd.appDisplayName,
            authReady = false,
            userInitiated = true,
        )
        assertTrue(storeFallback is WebLoginNavigationAction.BlockUnsupportedRedirect && storeFallback.shouldRecoverLoginPage)

        // 2. 淘宝 / 支付宝 & 京东（含未转义 JSON 大括号）：仅用户主动点击后拉起，无点击试探静默忽略
        val taobao = EcommerceSessionPlatform.TAOBAO
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav",
                allowedRootDomains = taobao.allowedRootDomains,
                allowedAppSchemes = taobao.allowedAppSchemes,
                allowedAppPackages = taobao.allowedAppPackages,
                officialAppLabel = taobao.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        assertTrue(
            WebLoginNavigationPolicy.decide(
                rawUrl = "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav",
                allowedRootDomains = taobao.allowedRootDomains,
                allowedAppSchemes = taobao.allowedAppSchemes,
                allowedAppPackages = taobao.allowedAppPackages,
                officialAppLabel = taobao.appDisplayName,
                authReady = false,
                userInitiated = true,
            ) is WebLoginNavigationAction.LaunchOfficialApp,
        )
        assertTrue(
            WebLoginNavigationPolicy.decide(
                rawUrl = "alipays://platformapi/startapp?appId=20000067",
                allowedRootDomains = taobao.allowedRootDomains,
                allowedAppSchemes = taobao.allowedAppSchemes,
                allowedAppPackages = taobao.allowedAppPackages,
                officialAppLabel = taobao.appDisplayName,
                authReady = false,
                userInitiated = true,
            ) is WebLoginNavigationAction.LaunchOfficialApp,
        )
        val jd = EcommerceSessionPlatform.JD
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = """openapp.jdmobile://virtual?params={"category":"jump","des":"login"}""",
                allowedRootDomains = jd.allowedRootDomains,
                allowedAppSchemes = jd.allowedAppSchemes,
                allowedAppPackages = jd.allowedAppPackages,
                officialAppLabel = jd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
        assertTrue(
            WebLoginNavigationPolicy.decide(
                rawUrl = """openapp.jdmobile://virtual?params={"category":"jump","des":"login"}""",
                allowedRootDomains = jd.allowedRootDomains,
                allowedAppSchemes = jd.allowedAppSchemes,
                allowedAppPackages = jd.allowedAppPackages,
                officialAppLabel = jd.appDisplayName,
                authReady = false,
                userInitiated = true,
            ) is WebLoginNavigationAction.LaunchOfficialApp,
        )

        // 3. 安全校验：未知恶意包名 intent 不得拉起；about:blank 静默忽略
        val evilIntent = WebLoginNavigationPolicy.decide(
            rawUrl = "intent://attack#Intent;package=com.evil.app;end",
            allowedRootDomains = pdd.allowedRootDomains,
            allowedAppSchemes = pdd.allowedAppSchemes,
            allowedAppPackages = pdd.allowedAppPackages,
            officialAppLabel = pdd.appDisplayName,
            authReady = false,
            userInitiated = true,
        )
        assertTrue(evilIntent is WebLoginNavigationAction.BlockUnsupportedRedirect)
        assertEquals(
            WebLoginNavigationAction.IgnoreSilently,
            WebLoginNavigationPolicy.decide(
                rawUrl = "about:blank",
                allowedRootDomains = pdd.allowedRootDomains,
                allowedAppSchemes = pdd.allowedAppSchemes,
                allowedAppPackages = pdd.allowedAppPackages,
                officialAppLabel = pdd.appDisplayName,
                authReady = false,
                userInitiated = false,
            ),
        )
    }

    @Test
    fun hasValidXiaomiWebSession_requiresBothServiceTokenAndUserId() {
        assertFalse(hasValidXiaomiWebSession(""))
        assertFalse(hasValidXiaomiWebSession("userId=123456; passToken=abc"))
        assertFalse(hasValidXiaomiWebSession("serviceToken=tok_only"))
        assertTrue(hasValidXiaomiWebSession("userId=123456; serviceToken=tok_valid"))
        assertTrue(hasValidXiaomiWebSession("cUserId=c_999; assistant_serviceToken=tok_valid"))
    }

    @Test
    fun computePullVisualOffset_isMonotonicC1ContinuousAndBounded() {
        val dead = 10f
        val triggerFinger = 116f
        val triggerVisual = 56f
        val maxVisual = 84f

        assertEquals(0f, computePullVisualOffset(0f, dead, triggerFinger, triggerVisual, maxVisual), 0.001f)
        assertEquals(0f, computePullVisualOffset(dead, dead, triggerFinger, triggerVisual, maxVisual), 0.001f)
        assertEquals(
            triggerVisual,
            computePullVisualOffset(triggerFinger, dead, triggerFinger, triggerVisual, maxVisual),
            0.001f,
        )

        // 验证越过死区后单调递增且不超过上限
        var prev = 0f
        for (raw in 11..500) {
            val cur = computePullVisualOffset(raw.toFloat(), dead, triggerFinger, triggerVisual, maxVisual)
            assertTrue("Offset should increase monotonically at raw=$raw", cur > prev)
            assertTrue("Offset should stay below maxVisual at raw=$raw", cur < maxVisual)
            prev = cur
        }

        // 验证在阈值点左右斜率连续（C1 平滑过渡，无突变折点）
        val eps = 0.05f
        val leftSlope = (computePullVisualOffset(triggerFinger, dead, triggerFinger, triggerVisual, maxVisual) -
            computePullVisualOffset(triggerFinger - eps, dead, triggerFinger, triggerVisual, maxVisual)) / eps
        val rightSlope = (computePullVisualOffset(triggerFinger + eps, dead, triggerFinger, triggerVisual, maxVisual) -
            computePullVisualOffset(triggerFinger, dead, triggerFinger, triggerVisual, maxVisual)) / eps
        assertEquals(leftSlope, rightSlope, 0.01f)
    }
}
