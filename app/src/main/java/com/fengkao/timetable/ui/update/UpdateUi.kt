package com.fengkao.timetable.ui.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.fengkao.timetable.BuildConfig
import com.fengkao.timetable.data.update.ApkDownloadNotifier
import com.fengkao.timetable.data.update.ApkDownloadState
import com.fengkao.timetable.data.update.UpdateCheckResult
import com.fengkao.timetable.data.update.UpdateInfo
import com.fengkao.timetable.ui.glass.liquidPress
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid

/**
 * 自建后端应用内更新弹窗：
 * - 支持可选更新（可收起后台下载、稍后再说 24h 冷却）与强制更新（不可跳过，保留重试、安装说明与退出入口）；
 * - 内置下载进度、暂停/断点续传、SHA-256 校验态、未知来源权限引导与系统安装器拉起。
 */
@Composable
fun AppUpdateDialog(
    update: UpdateCheckResult.Available,
    downloadState: ApkDownloadState,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onMoveToBackground: () -> Unit,
    onInstall: () -> Unit,
    onOpenInstallPermission: () -> Unit,
    onRecheck: () -> Unit,
    onLater: () -> Unit,
    onExitApp: () -> Unit,
) {
    val release = update.release
    val force = update.forceUpdate
    val activeForThisRelease = when (downloadState) {
        is ApkDownloadState.Downloading -> downloadState.release.id == release.id
        is ApkDownloadState.Verifying -> downloadState.release.id == release.id
        is ApkDownloadState.ReadyToInstall -> downloadState.release.id == release.id
        is ApkDownloadState.Paused -> downloadState.release.id == release.id
        is ApkDownloadState.Error -> downloadState.release.id == release.id
        ApkDownloadState.Idle -> false
    }
    val effectiveDownload = if (activeForThisRelease) downloadState else ApkDownloadState.Idle

    AlertDialog(
        onDismissRequest = {
            if (!force) {
                if (effectiveDownload is ApkDownloadState.Downloading || effectiveDownload is ApkDownloadState.Verifying) {
                    onMoveToBackground()
                } else {
                    onLater()
                }
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !force,
            dismissOnClickOutside = !force,
        ),
        containerColor = CardWhite,
        shape = RoundedCornerShape(22.dp),
        title = {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (force) "重要版本更新 ${release.versionName}" else "发现新版本 ${release.versionName}",
                        color = InkDark,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    "当前版本 ${BuildConfig.VERSION_NAME} · 安装包 ${ApkDownloadNotifier.formatBytes(release.fileSize)}",
                    color = InkGray,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (force) {
                    Text(
                        "当前版本已低于最低支持版本，需要完成更新后才能继续使用。",
                        color = BrandGreen,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(BrandGreenSoft)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }

                val notes = if (release.releaseNotes.isNotBlank()) {
                    cleanNotes(release.releaseNotes)
                } else {
                    "这个版本带来了一些体验优化与问题修复。"
                }
                Text(notes, color = InkMid, fontSize = 13.sp, lineHeight = 20.sp)

                when (effectiveDownload) {
                    ApkDownloadState.Idle -> Unit
                    is ApkDownloadState.Downloading -> {
                        val total = effectiveDownload.totalBytes.coerceAtLeast(1L)
                        val progress = (effectiveDownload.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        val percent = (progress * 100f).toInt()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandGreenSoft)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("正在下载… $percent%", color = InkDark, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                if (effectiveDownload.bytesPerSecond > 0L) {
                                    Text(
                                        "${ApkDownloadNotifier.formatBytes(effectiveDownload.bytesPerSecond)}/s",
                                        color = InkGray,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                                color = BrandGreen,
                                trackColor = Color.White.copy(alpha = 0.55f),
                            )
                            Text(
                                "${ApkDownloadNotifier.formatBytes(effectiveDownload.downloadedBytes)} / ${ApkDownloadNotifier.formatBytes(effectiveDownload.totalBytes)}",
                                color = InkGray,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    is ApkDownloadState.Paused -> {
                        val total = effectiveDownload.totalBytes.coerceAtLeast(1L)
                        val progress = (effectiveDownload.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandGreenSoft)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("下载已暂停（支持断点续传）", color = InkDark, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                                color = BrandGreen,
                                trackColor = Color.White.copy(alpha = 0.55f),
                            )
                            Text(
                                "已下载 ${ApkDownloadNotifier.formatBytes(effectiveDownload.downloadedBytes)} / ${ApkDownloadNotifier.formatBytes(effectiveDownload.totalBytes)}",
                                color = InkGray,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    is ApkDownloadState.Verifying -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandGreenSoft)
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = BrandGreen)
                            Text("正在校验安装包完整性（SHA-256）…", color = InkDark, fontSize = 13.sp)
                        }
                    }
                    is ApkDownloadState.ReadyToInstall -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandGreenSoft)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("安装包已校验通过", color = BrandGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (effectiveDownload.needsInstallPermission) {
                                    "安装前需在系统设置中开启「允许安装未知应用」权限，开启后返回本页点击「立即安装」即可。"
                                } else {
                                    "点击下方「立即安装」将调用系统安装器完成升级，不会覆盖本地课表数据。"
                                },
                                color = InkMid,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                            effectiveDownload.installError?.let { err ->
                                Text(err, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                            }
                        }
                    }
                    is ApkDownloadState.Error -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                if (effectiveDownload.isChecksumMismatch) "校验未通过" else "下载未完成",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(effectiveDownload.message, color = InkMid, fontSize = 12.sp, lineHeight = 18.sp)
                        }
                    }
                }

                if (force) {
                    Text(
                        "安装说明：下载校验完成后将调起系统安装器。如遇系统拦截，请在「设置 → 应用管理 → 余屿 → 安装未知应用」中开启权限后重试。",
                        color = InkGray,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        },
        confirmButton = {
            when (effectiveDownload) {
                ApkDownloadState.Idle -> {
                    Button(
                        onClick = onStartOrResume,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                    ) {
                        Text("立即更新", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                is ApkDownloadState.Downloading -> {
                    if (!force) {
                        Button(
                            onClick = onMoveToBackground,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                        ) {
                            Text("后台下载", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        TextButton(onClick = onPause) {
                            Text("暂停", color = BrandGreen, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                is ApkDownloadState.Paused -> {
                    Button(
                        onClick = onStartOrResume,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                    ) {
                        Text("继续下载", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                is ApkDownloadState.Verifying -> {
                    TextButton(onClick = {}, enabled = false) {
                        Text("校验中…", color = InkGray, fontSize = 14.sp)
                    }
                }
                is ApkDownloadState.ReadyToInstall -> {
                    if (effectiveDownload.needsInstallPermission) {
                        Button(
                            onClick = onOpenInstallPermission,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                        ) {
                            Text("去开启权限", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onInstall,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                        ) {
                            Text("立即安装", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                is ApkDownloadState.Error -> {
                    Button(
                        onClick = if (effectiveDownload.is404Revoked) onRecheck else onStartOrResume,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                    ) {
                        Text(
                            if (effectiveDownload.is404Revoked) "重新检查" else "重试下载",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (effectiveDownload is ApkDownloadState.Downloading && !force) {
                    TextButton(onClick = onPause) { Text("暂停", color = InkGray, fontSize = 13.sp) }
                }
                if (effectiveDownload is ApkDownloadState.ReadyToInstall && effectiveDownload.needsInstallPermission) {
                    TextButton(onClick = onInstall) { Text("立即安装", color = BrandGreen, fontSize = 13.sp) }
                }
                if (force) {
                    TextButton(onClick = onExitApp) { Text("退出应用", color = InkGray, fontSize = 13.sp) }
                } else if (effectiveDownload !is ApkDownloadState.Downloading) {
                    TextButton(onClick = onLater) { Text("以后再说", color = InkGray, fontSize = 13.sp) }
                }
            }
        },
    )
}

/**
 * GitHub 降级通道的新版本弹窗（仅提示与外链打开，不触发强更、不产生下载统计）。
 */
@Composable
fun UpdateDialog(
    info: UpdateInfo,
    onDownload: () -> Unit,
    onLater: () -> Unit,
    onSkipVersion: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = CardWhite,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column {
                Text("发现新版本 ${info.version}", color = InkDark, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "当前版本 ${BuildConfig.VERSION_NAME} · 备用通道",
                    color = InkGray,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                if (info.notes.isNotBlank()) {
                    Text(cleanNotes(info.notes), color = InkMid, fontSize = 13.sp, lineHeight = 20.sp)
                } else {
                    Text("这个版本带来了一些改进与修复。", color = InkMid, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDownload) {
                Text(
                    if (info.apkUrl != null) "去下载" else "查看发布页",
                    color = BrandGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onLater) { Text("以后再说", color = InkGray, fontSize = 13.sp) }
                TextButton(onClick = onSkipVersion) { Text("不再提示", color = InkGray, fontSize = 13.sp) }
            }
        },
    )
}

/**
 * 关于页里的「检查更新 / 下载进度 / 安装就绪」入口行。
 */
@Composable
fun UpdateRow(
    checking: Boolean,
    backendUpdate: UpdateCheckResult.Available?,
    fallbackUpdate: UpdateInfo?,
    downloadState: ApkDownloadState,
    hint: String?,
    hintError: Boolean,
    onAction: () -> Unit,
) {
    val activeVersion = backendUpdate?.release?.versionName ?: fallbackUpdate?.version
    val title = when {
        downloadState is ApkDownloadState.Downloading -> {
            val pct = if (downloadState.totalBytes > 0L) {
                ((downloadState.downloadedBytes * 100L) / downloadState.totalBytes).toInt().coerceIn(0, 100)
            } else 0
            "正在下载新版本 $pct%"
        }
        downloadState is ApkDownloadState.Verifying -> "正在校验安装包…"
        downloadState is ApkDownloadState.ReadyToInstall -> "新版本 ${downloadState.release.versionName} 已就绪"
        checking -> "正在检查更新…"
        activeVersion != null -> "发现新版本 $activeVersion"
        else -> "检查更新"
    }
    val sub = when {
        downloadState is ApkDownloadState.Downloading ->
            "${ApkDownloadNotifier.formatBytes(downloadState.downloadedBytes)} / ${ApkDownloadNotifier.formatBytes(downloadState.totalBytes)} · 点击查看进度"
        downloadState is ApkDownloadState.Verifying -> "正在校验文件完整性"
        downloadState is ApkDownloadState.ReadyToInstall -> "校验通过 · 点击立即安装"
        checking -> "正在检查最新版本"
        activeVersion != null -> "当前 ${BuildConfig.VERSION_NAME} · 点击查看更新内容"
        hint != null -> hint
        else -> "当前版本 ${BuildConfig.VERSION_NAME}"
    }
    val actionLabel = when {
        downloadState is ApkDownloadState.Downloading || downloadState is ApkDownloadState.Verifying -> "查看"
        downloadState is ApkDownloadState.ReadyToInstall -> "安装"
        activeVersion != null -> "更新"
        else -> "检查"
    }
    val highlight = activeVersion != null || downloadState !is ApkDownloadState.Idle

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlight) BrandGreen else InkDark,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                sub,
                color = if (hintError && !highlight) MaterialTheme.colorScheme.error else InkGray,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Spacer(Modifier.padding(horizontal = 4.dp))
        Text(
            text = actionLabel,
            color = if (checking && !highlight) InkGray else BrandGreen,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .liquidPress(enabled = !checking || highlight, pressedScale = 0.94f, onClick = onAction)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/** 退出整个应用（强制更新场景下保留的安全退出入口）。 */
fun exitAppGracefully(context: android.content.Context) {
    (context as? Activity)?.finishAffinity()
}

/** 打开发布页 / 直连 APK：供 GitHub 降级通道使用。 */
fun openUpdatePage(context: android.content.Context, info: UpdateInfo) {
    val url = info.apkUrl ?: info.pageUrl
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private val mdLink = Regex("""\[([^\]]*)]\(([^)]*)\)""")

internal fun cleanNotes(raw: String): String = raw.lineSequence()
    .map { line ->
        line
            // 列表符号必须先转成「·」，否则下一步会把 `*` 当强调符号吃掉
            .replace(Regex("""^\s*[-*+]\s+"""), "· ")
            .replace(Regex("""^\s*#{1,6}\s*"""), "")
            .let { mdLink.replace(it, "$1") }
            .replace(Regex("""(\*\*|__|\*|`|~~)"""), "")
            .trim()
    }
    .filter { it.isNotBlank() }
    .joinToString("\n")
