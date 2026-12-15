package com.fengkao.timetable.ui.profile

import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.ParcelAccount
import com.fengkao.timetable.data.parcel.ParcelSource
import com.fengkao.timetable.ui.parcel.ParcelUiState
import org.junit.Assert.*
import org.junit.Test

class ProfileNavigationTest {
    @Test fun nestedBackReturnsToActualCaller() {
        val root = listOf(ProfilePage.HOME.name)
        val sync = pushProfilePage(root, ProfilePage.SYNC)
        val settings = pushProfilePage(sync, ProfilePage.TEACHING_SYNC)
        assertEquals(sync, popProfilePage(settings))
        val advanced = pushProfilePage(pushProfilePage(root, ProfilePage.APP), ProfilePage.ADVANCED)
        assertEquals(advanced, popProfilePage(pushProfilePage(advanced, ProfilePage.TEACHING_SYNC)))
    }
    @Test fun repeatedTapDoesNotAddDuplicatePage() {
        val stack = listOf(ProfilePage.HOME.name, ProfilePage.ACCOUNT.name)
        assertEquals(stack, pushProfilePage(stack, ProfilePage.ACCOUNT))
    }
    @Test fun backAtRootKeepsRoot() { assertEquals(listOf("HOME"), popProfilePage(listOf("HOME"))) }
    @Test fun savedRouteNamesRestoreAllDestinations() {
        ProfilePage.entries.forEach { page -> assertEquals(page, ProfilePage.valueOf(page.name)) }
    }
    @Test fun campusServiceRoutesPushAndPopCleanly() {
        val root = listOf(ProfilePage.HOME.name)
        val parcelStack = pushProfilePage(root, ProfilePage.PARCEL)
        assertEquals(listOf("HOME", "PARCEL"), parcelStack)
        assertEquals("快递账户", ProfilePage.PARCEL.title)
        assertEquals(root, popProfilePage(parcelStack))

        val laundryStack = pushProfilePage(root, ProfilePage.LAUNDRY)
        assertEquals(listOf("HOME", "LAUNDRY"), laundryStack)
        assertEquals("洗衣账户", ProfilePage.LAUNDRY.title)
        assertEquals(root, popProfilePage(laundryStack))

        val appStack = pushProfilePage(root, ProfilePage.APP)
        val notifyStack = pushProfilePage(appStack, ProfilePage.NOTIFICATIONS)
        assertEquals(listOf("HOME", "APP", "NOTIFICATIONS"), notifyStack)
        assertEquals("通知与后台提醒", ProfilePage.NOTIFICATIONS.title)
        assertEquals(appStack, popProfilePage(notifyStack))
    }
    @Test fun summarizeParcelAccountsFormatsBoundAndExpiredStates() {
        val empty = summarizeParcelAccounts(ParcelUiState())
        assertEquals(Triple("淘宝 · 京东 · 拼多多 · 小米", 0, false), empty)

        val bound = summarizeParcelAccounts(
            ParcelUiState(
                ecommerceAccounts = mapOf(
                    EcommerceSessionPlatform.TAOBAO to ParcelAccount(
                        id = EcommerceSessionPlatform.TAOBAO.accountId,
                        source = ParcelSource.TAOBAO,
                        displayName = "淘宝",
                    ),
                    EcommerceSessionPlatform.JD to ParcelAccount(
                        id = EcommerceSessionPlatform.JD.accountId,
                        source = ParcelSource.JD,
                        displayName = "京东",
                        sessionExpired = true,
                    ),
                ),
                xiaomiAccount = ParcelAccount(
                    id = "xiaomi_express",
                    source = ParcelSource.XIAOMI,
                    displayName = "小米",
                ),
            )
        )
        assertEquals(Triple("淘宝 · 小米", 2, true), bound)
    }
    @Test fun studentAndPhoneAccountsAreMasked() {
        assertEquals("2025****2208", maskAccount("202509512208"))
        assertEquals("138****8000", maskAccount("13800138000"))
        assertEquals("ab****ef", maskAccount("abcdef"))
        assertEquals("****", maskAccount("1234"))
        assertEquals("", maskAccount(""))
    }
}
