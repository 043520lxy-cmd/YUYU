package com.fengkao.timetable.ui.repair

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.fengkao.timetable.data.repair.RepairPortalConfig

enum class WeChatLaunchResult {
    OPENED,
    NOT_INSTALLED,
    FAILED,
}

/**
 * 物业报修外部跳转工具：
 * 仅保留「复制公众号名称 → 跳转微信粘贴搜索」及物业热线拨号，极简直观。
 */
object RepairLauncher {

    fun copyText(context: Context, label: String, text: String): Boolean {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        return runCatching {
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    /** 复制公众号名「湘诚小智」并拉起微信 */
    fun openWeChatForOfficialAccount(context: Context): WeChatLaunchResult {
        copyText(context, "报修公众号", RepairPortalConfig.OFFICIAL_ACCOUNT_NAME)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(RepairPortalConfig.WECHAT_PACKAGE)
            ?: return WeChatLaunchResult.NOT_INSTALLED
        if (context !is Activity) launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            WeChatLaunchResult.OPENED
        }.getOrDefault(WeChatLaunchResult.FAILED)
    }

    /** 调起系统拨号盘联系物业热线 */
    fun dialHotline(
        context: Context,
        phone: String = RepairPortalConfig.SERVICE_HOTLINE,
    ): Boolean {
        val clean = phone.trim()
        if (clean.isEmpty()) return false
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
