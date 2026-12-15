package com.fengkao.timetable.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

sealed interface InstallLaunchResult {
    data object Launched : InstallLaunchResult
    data object NeedsPermission : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

/**
 * 调用 Android 系统安装器安装本地已校验的 APK，并处理「允许安装未知应用」权限引导。
 * 不执行静默安装。
 */
object ApkInstaller {

    fun canInstallPackages(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun buildInstallIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val uri: Uri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun launchInstall(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists()) {
            return InstallLaunchResult.Failed("安装包文件不存在，请重新下载")
        }
        if (!canInstallPackages(context)) {
            return InstallLaunchResult.NeedsPermission
        }
        return runCatching {
            context.startActivity(buildInstallIntent(context, apkFile))
            InstallLaunchResult.Launched
        }.getOrElse {
            InstallLaunchResult.Failed("无法拉起系统安装器，请检查系统设置后重试")
        }
    }

    fun openInstallPermissionSettings(context: Context): Boolean =
        runCatching {
            context.startActivity(buildUnknownSourcesSettingsIntent(context))
            true
        }.getOrDefault(false)
}
