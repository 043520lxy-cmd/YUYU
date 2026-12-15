package com.fengkao.timetable.ui.campus

import org.junit.Assert.assertEquals
import org.junit.Test

class CampusLocationPermissionPolicyTest {

    @Test
    fun decideOnMapEntry_requestsOnceWhenNotGrantedAndNotPermanentlyDenied() {
        // 首次进入地图且未授权：主动发起一次系统位置权限请求
        assertEquals(
            EntryLocationAction.RequestSystemPermission,
            CampusLocationPermissionPolicy.decideOnMapEntry(
                hasPermission = false,
                alreadyPromptedThisSession = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
            ),
        )
        // 之前拒绝过一次（系统仍允许再次弹窗），新会话进入地图时可先请求一次
        assertEquals(
            EntryLocationAction.RequestSystemPermission,
            CampusLocationPermissionPolicy.decideOnMapEntry(
                hasPermission = false,
                alreadyPromptedThisSession = false,
                hasRequestedBefore = true,
                shouldShowRationale = true,
            ),
        )
        // 本次会话已请求过一次且用户未同意：不再重复自动打扰，待点击定位按钮时再提醒
        assertEquals(
            EntryLocationAction.Skip,
            CampusLocationPermissionPolicy.decideOnMapEntry(
                hasPermission = false,
                alreadyPromptedThisSession = true,
                hasRequestedBefore = true,
                shouldShowRationale = true,
            ),
        )
        // 已被永久拒绝（不再询问）：入场不静默触发失败请求，留待点击定位时弹窗引导去设置
        assertEquals(
            EntryLocationAction.Skip,
            CampusLocationPermissionPolicy.decideOnMapEntry(
                hasPermission = false,
                alreadyPromptedThisSession = false,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
        // 已授权直接开启定位
        assertEquals(
            EntryLocationAction.StartTracking,
            CampusLocationPermissionPolicy.decideOnMapEntry(
                hasPermission = true,
                alreadyPromptedThisSession = false,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
    }

    @Test
    fun decideOnLocateClick_remindsUserWhenPermissionDenied() {
        // 已授权直接聚焦自己位置
        assertEquals(
            LocateClickAction.FocusLocation,
            CampusLocationPermissionPolicy.decideOnLocateClick(
                hasPermission = true,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
        // 尚未请求过权限时直接发起系统授权
        assertEquals(
            LocateClickAction.RequestSystemPermission,
            CampusLocationPermissionPolicy.decideOnLocateClick(
                hasPermission = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
            ),
        )
        // 用户首次进入地图未同意，点击自己位置时弹出提醒弹窗（可再次发起系统授权）
        assertEquals(
            LocateClickAction.ShowReminderDialog(openSettings = false),
            CampusLocationPermissionPolicy.decideOnLocateClick(
                hasPermission = false,
                hasRequestedBefore = true,
                shouldShowRationale = true,
            ),
        )
        // 用户多次拒绝或勾选不再询问，点击自己位置时弹出提醒弹窗并引导前往系统设置
        assertEquals(
            LocateClickAction.ShowReminderDialog(openSettings = true),
            CampusLocationPermissionPolicy.decideOnLocateClick(
                hasPermission = false,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
    }
}
