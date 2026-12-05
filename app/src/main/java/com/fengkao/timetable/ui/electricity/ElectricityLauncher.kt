package com.fengkao.timetable.ui.electricity

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.fengkao.timetable.data.electricity.ElectricityPortalConfig

enum class ElectricityWeChatLaunchResult {
    OPENED,
    NOT_INSTALLED,
    FAILED,
}

/**
 * 宿舍电费充值外部跳转工具：
 * 沿用与报修一致的极简模式——一键复制小程序名「校园e码通」并拉起微信粘贴搜索。
 */
object ElectricityLauncher {

    fun copyText(context: Context, label: String, text: String): Boolean {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        return runCatching {
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    /** 复制微信小程序名「校园e码通」并拉起微信 */
    fun openWeChatForMiniProgram(context: Context): ElectricityWeChatLaunchResult {
        copyText(context, "电费小程序", ElectricityPortalConfig.MINI_PROGRAM_NAME)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(ElectricityPortalConfig.WECHAT_PACKAGE)
            ?: return ElectricityWeChatLaunchResult.NOT_INSTALLED
        if (context !is Activity) launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            ElectricityWeChatLaunchResult.OPENED
        }.getOrDefault(ElectricityWeChatLaunchResult.FAILED)
    }
}
