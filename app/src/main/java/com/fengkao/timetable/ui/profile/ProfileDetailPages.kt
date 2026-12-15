package com.fengkao.timetable.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fengkao.timetable.BuildConfig
import com.fengkao.timetable.R
import com.fengkao.timetable.data.laundry.formatCents
import com.fengkao.timetable.ui.MainUiState
import com.fengkao.timetable.ui.MainViewModel
import com.fengkao.timetable.ui.laundry.LaundryUiState
import com.fengkao.timetable.ui.laundry.LaundryViewModel
import com.fengkao.timetable.ui.shower.*
import com.fengkao.timetable.ui.water.*
import com.fengkao.timetable.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun LoadingHint(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandGreen)
        Text(text, color = InkGray, fontSize = 12.sp)
    }
}

@Composable
internal fun SyncSummary(state: MainUiState, onSync: () -> Unit) {
    val busy = state.syncing || state.backgroundSyncing
    val error = state.syncMessage ?: state.backgroundSyncError
    val status = when {
        busy -> "同步中"
        error != null -> "同步失败"
        state.settings.lastSyncAt > 0 -> "已同步"
        else -> "未同步"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(BrandGreenSoft).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Sync, null, tint = BrandGreen, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text("当前状态：$status", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val at = state.settings.lastSyncAt
            val time = if (at > 0) Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)) else "从未同步"
            Text("上次同步：$time", color = InkGray, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        }
        TextButton(onClick = onSync, enabled = !busy) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandGreen)
            else Text("立即同步", fontSize = 12.sp)
        }
    }
    error?.takeUnless { busy }?.let { SettingsHint(it, error = true) }
}

@Composable
internal fun WaterAccountPage(state: WaterUiState, model: WaterViewModel, confirm: (String) -> Unit) {
    if (state.loggedIn) {
        ServiceAccountDetails(maskAccount(state.phone), state.busy, "喝水", { confirm("water-login") }, { confirm("water") })
    } else WaterLogin(state, model)
    if (state.busy) LoadingHint("正在处理喝水账户…")
    state.message?.let { SettingsHint(it, state.error) }
}

@Composable
internal fun ShowerAccountPage(state: ShowerUiState, model: ShowerViewModel, confirm: (String) -> Unit) {
    if (state.loggedIn) {
        val activePhone = state.selectedAccountPhone.ifBlank { state.phone }
        val activeBalance = state.balance ?: state.accountBalances[activePhone]
        SettingsSection {
            SettingsValue("当前账号", maskAccount(activePhone))
            if (state.accounts.size > 1) {
                SettingsValue("已绑定账户", "${state.accounts.size} 个")
            }
            if (activeBalance != null) {
                SettingsValue(activeBalance.source, "¥ ${activeBalance.amount}")
            }
            SettingsValue("账户状态", "已登录")
            SettingsItem("重新登录", Icons.AutoMirrored.Outlined.Login, enabled = !state.busy) { confirm("shower-login") }
        }
        SettingsSection(danger = true) {
            SettingsItem("退出洗澡账户", Icons.AutoMirrored.Outlined.Logout, enabled = !state.busy, danger = true) { confirm("shower") }
        }
    } else ShowerLogin(state, model)
    if (state.busy) LoadingHint("正在处理洗澡账户…")
    state.message?.let { SettingsHint(it, state.error) }
}

@Composable
internal fun LaundryAccountPage(state: LaundryUiState, model: LaundryViewModel, confirm: (String) -> Unit) {
    val auth = state.authState
    if (auth.loggedIn) {
        SettingsSection {
            SettingsValue("服务平台", "智慧笑联")
            SettingsValue("账号", auth.maskedMobile.ifBlank { maskAccount(auth.mobile) })
            if (auth.nickName.isNotBlank()) SettingsValue("昵称", auth.nickName)
            if (auth.schoolName.isNotBlank()) SettingsValue("学校", auth.schoolName)
            SettingsValue("账户余额", formatCents(auth.balanceCents), valueColor = ServiceTone.Green.glyph)
            if (auth.frozenCents > 0L) SettingsValue("冻结金额", formatCents(auth.frozenCents))
            SettingsItem(
                title = "刷新账户信息",
                icon = Icons.Outlined.Refresh,
                value = if (state.accountRefreshing) "刷新中" else null,
                enabled = !state.busy && !state.accountRefreshing,
            ) { model.refreshAccount() }
        }
        SettingsSection(danger = true) {
            SettingsItem(
                title = "退出洗衣账户",
                icon = Icons.AutoMirrored.Outlined.Logout,
                enabled = !state.busy,
                danger = true,
            ) { confirm("laundry") }
        }
    } else {
        var mobile by rememberSaveable { mutableStateOf(auth.mobile) }
        var password by remember { mutableStateOf("") }
        var showPassword by rememberSaveable { mutableStateOf(false) }
        LifeCard {
            Text("登录智慧笑联", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(6.dp))
            Text("查看空机、扫码下单与洗护完成提醒", color = InkGray, fontSize = 12.sp)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = mobile,
                onValueChange = { mobile = it.filter(Char::isDigit).take(11) },
                label = { Text("手机号") },
                singleLine = true,
                enabled = !state.busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码") },
                singleLine = true,
                enabled = !state.busy,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            if (showPassword) "隐藏密码" else "显示密码",
                            tint = InkGray,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { model.login(mobile, password) },
                enabled = !state.busy && mobile.length == 11 && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("登录洗衣账户", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "密码仅用于本次智慧笑联认证，不会以明文保存在本地。",
                color = InkGray,
                fontSize = 11.sp,
                lineHeight = 17.sp,
            )
        }
    }
    if (state.busy || state.accountRefreshing) LoadingHint("正在处理洗衣账户…")
    state.message?.let { SettingsHint(it, state.isError) }
}

@Composable
private fun ServiceAccountDetails(account: String, busy: Boolean, name: String, relogin: () -> Unit, logout: () -> Unit) {
    SettingsSection {
        SettingsValue("账号", account); SettingsValue("账户状态", "已登录")
        SettingsItem("重新登录", Icons.AutoMirrored.Outlined.Login, enabled = !busy, onClick = relogin)
    }
    SettingsSection(danger = true) {
        SettingsItem("退出${name}账户", Icons.AutoMirrored.Outlined.Logout, enabled = !busy, danger = true, onClick = logout)
    }
}

@Composable
internal fun AboutPage(
    openLicenses: () -> Unit,
    openFeedback: () -> Unit,
    state: MainUiState,
    downloadState: com.fengkao.timetable.data.update.ApkDownloadState,
    onUpdateAction: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.ic_yuyu_logo), "余屿图标", Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)))
        Text("余屿", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = InkDark)
        Text("版本 ${BuildConfig.VERSION_NAME}", color = InkGray, fontSize = 13.sp)
    }
    com.fengkao.timetable.ui.update.UpdateRow(
        checking = state.updateChecking,
        backendUpdate = state.backendUpdate,
        fallbackUpdate = state.fallbackUpdate,
        downloadState = downloadState,
        hint = state.updateHint,
        hintError = state.updateHintError,
        onAction = onUpdateAction,
    )
    SettingsSection {
        SettingsItem("意见反馈", Icons.Outlined.Feedback, "问题反馈与功能建议", divider = true, onClick = openFeedback)
        SettingsItem("开源许可", Icons.Outlined.Description, onClick = openLicenses)
    }
    SettingsHint("课表数据来自新版正方教务系统。教务凭据仅保存在本机，课表同步直连学校；喝水与洗澡登录分别连接对应校园服务。")
}

@Composable
internal fun LicensesPage(model: ProfileInfoViewModel) {
    val state by model.licenses.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.loadLicenses() }
    if (state.loading) LoadingHint("正在读取开源许可…")
    state.error?.let {
        SettingsHint(it, error = true)
        TextButton(onClick = model::loadLicenses) { Text("重试") }
    }
    if (state.text.isNotBlank()) Text(state.text, fontSize = 12.sp, lineHeight = 19.sp, color = InkMid)
    if (!state.loading && state.error == null && state.text.isBlank()) SettingsHint("暂无许可信息")
}

@Composable
internal fun CourseManagement(state: MainUiState, model: MainViewModel) {
    val courses = state.schedule?.courses.orEmpty().sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
    val custom = state.settings.customCourses
    val hidden = state.settings.hiddenCourses
    var pendingDelete by remember { mutableStateOf<com.fengkao.timetable.data.model.CustomCourse?>(null) }
    SettingsHint("教务课程隐藏仅影响本地显示，不影响同步数据")
    if (hidden.isNotEmpty()) TextButton(onClick = model::restoreAllCourses) { Text("恢复全部隐藏课程") }
    if (courses.isEmpty() && custom.isEmpty()) SettingsHint(if (state.syncing || state.backgroundSyncing) "正在同步课程…" else "暂无课程数据，可先同步或在首页添加课程")
    if (courses.isNotEmpty()) SettingsSection("教务课程 · ${courses.size} 项") {
        courses.forEach { course ->
            val isHidden = course.stableKey in hidden
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(course.name, color = if (isHidden) InkGray else InkDark, fontSize = 14.sp,
                        textDecoration = if (isHidden) TextDecoration.LineThrough else null)
                    val day = listOf("一", "二", "三", "四", "五", "六", "日").getOrElse(course.dayOfWeek - 1) { "?" }
                    Text("周$day 第${course.startPeriod}-${course.endPeriod}节 · ${course.place.ifBlank { "待定" }} · ${course.teacher.ifBlank { "—" }} · ${course.weeksText}",
                        color = InkGray, fontSize = 11.sp, lineHeight = 16.sp)
                }
                TextButton(onClick = { model.toggleCourseHidden(course.stableKey) }) { Text(if (isHidden) "显示" else "隐藏") }
            }
        }
    }
    if (custom.isNotEmpty()) SettingsSection("手动添加 · ${custom.size} 项") {
        custom.forEach { course ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val day = listOf("一", "二", "三", "四", "五", "六", "日").getOrElse(course.dayOfWeek - 1) { "?" }
                    Text(course.name, color = InkDark, fontSize = 14.sp)
                    Text("周$day 第${course.startPeriod}-${course.endPeriod}节 · ${course.weeksLabel()}", color = InkGray, fontSize = 11.sp)
                }
                TextButton(onClick = { pendingDelete = course }) { Text("删除", color = DangerFg) }
            }
        }
    }
    pendingDelete?.let { course ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("删除手动课程？") },
            text = { Text(course.name) }, confirmButton = { TextButton(onClick = { model.removeCustomCourse(course); pendingDelete = null }) { Text("删除", color = DangerFg) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }, containerColor = CardWhite)
    }
}
