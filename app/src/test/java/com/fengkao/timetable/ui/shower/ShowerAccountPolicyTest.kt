package com.fengkao.timetable.ui.shower

import org.junit.Assert.*
import org.junit.Test

class ShowerAccountPolicyTest {
    @Test fun ownRunningOrderKeepsCredentials() { assertFalse(canLogoutShower(true, true, false, false)) }
    @Test fun unknownControlKeepsCredentials() { assertFalse(canLogoutShower(false, false, true, false)) }
    @Test fun persistedPendingControlKeepsCredentialsAfterRestart() { assertFalse(canLogoutShower(false, false, false, true)) }
    @Test fun idleAccountCanLogout() { assertTrue(canLogoutShower(false, false, false, false)) }
    @Test fun OtherUsersOrderDoesNotPreventLogout() { assertTrue(canLogoutShower(true, false, false, false)) }
    @Test fun accountSwitchRequiresIdleAndConfirmedControl() {
        assertTrue(canChangeShowerAccount(false, false, false, false, false))
        assertFalse(canChangeShowerAccount(true, false, false, false, false))
        assertFalse(canChangeShowerAccount(false, true, false, false, false))
        assertFalse(canChangeShowerAccount(false, false, true, false, false))
        assertFalse(canChangeShowerAccount(false, false, false, true, false))
        assertFalse(canChangeShowerAccount(false, false, false, false, true))
    }

    @Test fun enterPreservesTypedPhoneWhileLoggedOutAndSyncsWhenLoggedIn() {
        // 未登录状态下切去短信复制验证码后返回，不得用空的本地 activePhone 清空已输入的手机号
        assertEquals(
            "13800138000",
            resolveShowerEnterPhone(loggedIn = false, currentPhone = "13800138000", storedActivePhone = ""),
        )
        // 未登录但本地记住旧手机号时，若用户已手动输入新手机号，同样保留用户输入
        assertEquals(
            "13911112222",
            resolveShowerEnterPhone(loggedIn = false, currentPhone = "13911112222", storedActivePhone = "13800138000"),
        )
        // 未登录且输入框为空时，可回填本地记住的手机号
        assertEquals(
            "13800138000",
            resolveShowerEnterPhone(loggedIn = false, currentPhone = "", storedActivePhone = "13800138000"),
        )
        // 已登录状态下返回前台时，与桌面组件同步当前生效的账户手机号
        assertEquals(
            "13911112222",
            resolveShowerEnterPhone(loggedIn = true, currentPhone = "13800138000", storedActivePhone = "13911112222"),
        )
    }
}
