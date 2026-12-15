package com.fengkao.timetable.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import com.fengkao.timetable.data.TermCalculator
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.notify.BackgroundHealth
import com.fengkao.timetable.ui.MainViewModel
import com.fengkao.timetable.ui.discover.DiscoverScreen
import com.fengkao.timetable.ui.laundry.LaundryViewModel
import com.fengkao.timetable.ui.login.TeachingLoginForm
import com.fengkao.timetable.ui.parcel.ParcelPlatformAccountsPage
import com.fengkao.timetable.ui.parcel.ParcelUiState
import com.fengkao.timetable.ui.parcel.ParcelViewModel
import com.fengkao.timetable.ui.shower.ShowerViewModel
import com.fengkao.timetable.ui.water.WaterViewModel
import com.fengkao.timetable.ui.xuexitong.XuexitongAccountPage
import com.fengkao.timetable.ui.xuexitong.XuexitongViewModel
import com.fengkao.timetable.ui.theme.*
import com.fengkao.timetable.ui.navigation.PageStack

@Composable
fun ProfileScreen(
    viewModel: MainViewModel,
    waterModel: WaterViewModel,
    showerModel: ShowerViewModel,
    laundryModel: LaundryViewModel,
    parcelModel: ParcelViewModel,
    xuexitongModel: XuexitongViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val downloadState by viewModel.apkDownloadState.collectAsStateWithLifecycle()
    val water by waterModel.state.collectAsStateWithLifecycle()
    val shower by showerModel.state.collectAsStateWithLifecycle()
    val laundry by laundryModel.state.collectAsStateWithLifecycle()
    val parcel by parcelModel.state.collectAsStateWithLifecycle()
    val xuexitong by xuexitongModel.state.collectAsStateWithLifecycle()
    val infoModel: ProfileInfoViewModel = composeViewModel()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var backgroundHealth by remember { mutableStateOf(BackgroundHealth.inspect(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                backgroundHealth = BackgroundHealth.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val pageStateHolder = rememberSaveableStateHolder()
    var stack by rememberSaveable { mutableStateOf(listOf(ProfilePage.HOME.name)) }
    fun go(next: ProfilePage) { stack = pushProfilePage(stack, next) }
    fun back() { stack = popProfilePage(stack) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    val s = state.settings
    val student = state.schedule?.student
    val name = student?.name?.takeIf { it.isNotBlank() } ?: s.account.ifBlank { "当前用户" }
    val studentId = student?.studentId?.takeIf { it.isNotBlank() } ?: s.account
    val term = state.term ?: TermCalculator.autoTerm()
    val start = viewModel.termStartOf(s, term)
    val today = TermCalculator.today()
    val week = TermCalculator.weekOf(start, today)
    val weekText = when {
        today.isBefore(start) -> "尚未开学 · 共 ${s.termWeeks} 周"
        week > s.termWeeks -> "学期已结束 · 共 ${s.termWeeks} 周"
        else -> "当前第 $week 周 · 共 ${s.termWeeks} 周"
    }
    SettingsTheme {
        PageStack(stack, ::back) { key ->
        val page = ProfilePage.valueOf(key)
        if (page == ProfilePage.INSIGHTS) DiscoverScreen(viewModel, onBack = ::back)
        else pageStateHolder.SaveableStateProvider(page.name) {
        SettingsPage(page.title, if (page == ProfilePage.HOME) null else ::back) {
            when (page) {
                ProfilePage.HOME -> {
                    val avatarLabel = if (state.loggedIn) name else "余"
                    val homeTitle = if (state.loggedIn) name else "未登录教务"
                    val homeSubtitle = if (state.loggedIn) "学号 ${studentId.ifBlank { "暂无信息" }}" else "点击绑定新余学院门户账户"
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardWhite)
                        .clickable { go(if (state.loggedIn) ProfilePage.ACCOUNT else ProfilePage.TEACHING_ACCOUNT) }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        StudentAvatar(avatarLabel)
                        Column(Modifier.weight(1f)) {
                            Text(homeTitle, color = InkDark, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(homeSubtitle, color = InkGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = InkGray)
                    }
                    SettingsSection("课程与同步") {
                        SettingsItem("课程表设置", Icons.Outlined.CalendarMonth, "学期、上课时间、显示设置", divider = true) { go(ProfilePage.SCHEDULE) }
                        SettingsItem("同步与数据", Icons.Outlined.Sync, "教务同步、自动更新") { go(ProfilePage.SYNC) }
                    }
                    val laundryAccountText = if (laundry.loggedIn) {
                        listOf(laundry.authState.nickName, laundry.authState.maskedMobile)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                            .ifBlank { "智慧笑联" }
                    } else ""
                    val (parcelSubtitle, parcelConnectedCount, parcelHasExpired) = summarizeParcelAccounts(parcel)
                    val parcelBadge = when {
                        parcelConnectedCount > 0 -> "已绑 $parcelConnectedCount 个"
                        parcelHasExpired -> "需重登"
                        else -> "未绑定"
                    }
                    SettingsSection("校园服务") {
                        AccountItem("洗澡账户", Icons.Outlined.Shower, maskAccount(shower.phone), shower.loggedIn, shower.busy, { go(ProfilePage.SHOWER) }, divider = true)
                        AccountItem("洗衣账户", Icons.Outlined.LocalLaundryService, laundryAccountText, laundry.loggedIn, laundry.busy || laundry.accountRefreshing, { go(ProfilePage.LAUNDRY) }, divider = true)
                        AccountItem("学习通账户", Icons.Outlined.Notifications, maskAccount(xuexitong.phone), xuexitong.loggedIn && !xuexitong.sessionExpired, xuexitong.busy, { go(ProfilePage.XUEXITONG) }, divider = true)
                        AccountItem("快递账户", Icons.Outlined.Inventory2, parcelSubtitle, parcelConnectedCount > 0, parcel.isSyncing, { go(ProfilePage.PARCEL) }, divider = true, statusText = parcelBadge)
                        AccountItem("喝水账户", Icons.Outlined.WaterDrop, maskAccount(water.phone), water.loggedIn, water.busy, { go(ProfilePage.WATER) })
                    }
                    SettingsSection("其他") {
                        SettingsItem(
                            title = "应用设置",
                            icon = Icons.Outlined.Settings,
                            subtitle = if (!backgroundHealth.allOptimal) "后台提醒${backgroundHealth.summaryLabel()}" else null,
                            divider = true,
                        ) { go(ProfilePage.APP) }
                        SettingsItem("意见反馈", Icons.Outlined.Feedback, "问题反馈与功能建议", divider = true) { go(ProfilePage.FEEDBACK) }
                        SettingsItem("关于", Icons.Outlined.Info) { go(ProfilePage.ABOUT) }
                    }
                }
                ProfilePage.ACCOUNT -> {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudentAvatar(name, large = true)
                        Text(name, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = InkDark)
                        Text("学号 ${studentId.ifBlank { "暂无信息" }}", color = InkGray, fontSize = 13.sp)
                    }
                    SettingsSection {
                        SettingsItem("个人信息", Icons.Outlined.Person, divider = true) { go(ProfilePage.PERSONAL_INFO) }
                        SettingsItem("教务系统账户", Icons.Outlined.School) { go(ProfilePage.TEACHING_ACCOUNT) }
                    }
                    if (state.loggedIn) {
                        SettingsSection(danger = true) {
                            SettingsItem("退出当前用户", Icons.AutoMirrored.Outlined.Logout, danger = true,
                                enabled = !state.syncing && !state.backgroundSyncing) { confirm = "user" }
                        }
                        if (state.syncing || state.backgroundSyncing) SettingsHint("正在同步，完成后可退出当前用户")
                    }
                }
                ProfilePage.PERSONAL_INFO -> {
                    SettingsSection {
                        SettingsValue("姓名", student?.name.orEmpty()); SettingsValue("学号", studentId)
                        SettingsValue("专业", student?.major.orEmpty()); SettingsValue("年级", student?.grade.orEmpty())
                        SettingsValue("学院", student?.department.orEmpty()); SettingsValue("班级", student?.className.orEmpty())
                    }
                    SettingsHint(if (student == null) "暂无学生信息，完成教务同步后会自动显示" else "个人信息来自教务系统，本页仅展示当前学生身份")
                }
                ProfilePage.TEACHING_ACCOUNT -> {
                    if (state.loggedIn) {
                        SettingsSection {
                            SettingsValue("账号", maskAccount(s.account)); SettingsValue("账户状态", "已绑定")
                            SettingsValue("登录方式", "新余学院手机门户")
                        }
                        SettingsHint("更换当前用户请返回个人账户退出后重新登录；喝水和洗澡账户独立保存。")
                    } else {
                        TeachingLoginForm(viewModel)
                        SettingsHint("输入新余学院手机门户账号密码自动同步课表，或改用网页导入。凭据仅在本机加密保存。")
                    }
                }
                ProfilePage.SCHEDULE -> {
                    SettingsSection {
                        SettingsItem("学期设置", Icons.Outlined.CalendarMonth, weekText, divider = true) { go(ProfilePage.TERM) }
                        SettingsItem("上课时间", Icons.Outlined.Schedule, divider = true) { go(ProfilePage.PERIODS) }
                        SettingsSwitchItem("显示周末", Icons.Outlined.DateRange, "在课程表中显示周六 / 周日", s.showWeekend, viewModel::setShowWeekend)
                    }
                    SettingsSection { SettingsItem("管理已添加课程", Icons.AutoMirrored.Outlined.List) { go(ProfilePage.COURSES) } }
                }
                ProfilePage.TERM -> {
                    SettingsSection {
                        SettingsValue("当前学期", term.label)
                        state.schedule?.activities.orEmpty().forEach { SettingsValue("未排节次课程", it) }
                        SettingsItem("第一周第一天", Icons.Outlined.Event, value = start.toString(), divider = true) { editor = "date" }
                        SettingsItem("学期周数", Icons.Outlined.DateRange, value = "${s.termWeeks} 周") { editor = "weeks" }
                    }
                    SettingsHint(weekText)
                }
                ProfilePage.PERIODS -> {
                    SettingsSection {
                        s.periodTimes().forEach { SettingsValue("第 ${it.period} 节", "${it.startText()} – ${it.endText()}") }
                        SettingsItem("编辑上课时间", Icons.Outlined.Edit) { editor = "periods" }
                    }
                }
                ProfilePage.COURSES -> CourseManagement(state, viewModel)
                ProfilePage.SYNC -> {
                    SyncSummary(state, viewModel::refresh)
                    SettingsSection {
                        SettingsItem("教务同步设置", Icons.Outlined.School, divider = true) { go(ProfilePage.TEACHING_SYNC) }
                        SettingsItem("课程表洞察", Icons.Outlined.Insights, "课程异动 · 课表统计") { go(ProfilePage.INSIGHTS) }
                    }
                }
                ProfilePage.TEACHING_SYNC -> {
                    SettingsSection {
                        SettingsValue("同步账号", maskAccount(s.account))
                        SettingsValue("同步方式", if (s.passwordEnc.isNotBlank()) "手机门户自动同步" else "网页手动导入")
                        SettingsValue("数据来源", "新版正方教务系统")
                        SettingsValue("教务系统地址", "zfjwxt.xyc.edu.cn")
                    }
                    SettingsSection {
                        SettingsItem("通过门户网页导入", Icons.Outlined.OpenInBrowser,
                            "需要验证码或手动切换学期时使用", divider = s.passwordEnc.isNotBlank()) {
                            viewModel.openPortal()
                        }
                        if (s.passwordEnc.isNotBlank()) {
                            SettingsItem("清除已保存的门户密码", Icons.Outlined.DeleteOutline,
                                "清除后刷新课表将改用网页导入") {
                                viewModel.clearSavedPassword()
                            }
                        }
                    }
                    SettingsHint("已保存门户密码时点击「立即同步」将自动登录门户并同步正方课表。")
                }
                ProfilePage.SERVICES -> {
                    val laundryAccountText = if (laundry.loggedIn) {
                        listOf(laundry.authState.nickName, laundry.authState.maskedMobile)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                            .ifBlank { "智慧笑联" }
                    } else ""
                    val (parcelSubtitle, parcelConnectedCount, parcelHasExpired) = summarizeParcelAccounts(parcel)
                    val parcelBadge = when {
                        parcelConnectedCount > 0 -> "已绑 $parcelConnectedCount 个"
                        parcelHasExpired -> "需重登"
                        else -> "未绑定"
                    }
                    SettingsSection {
                        AccountItem("洗澡账户", Icons.Outlined.Shower, maskAccount(shower.phone), shower.loggedIn, shower.busy, { go(ProfilePage.SHOWER) }, divider = true)
                        AccountItem("洗衣账户", Icons.Outlined.LocalLaundryService, laundryAccountText, laundry.loggedIn, laundry.busy || laundry.accountRefreshing, { go(ProfilePage.LAUNDRY) }, divider = true)
                        AccountItem("学习通账户", Icons.Outlined.Notifications, maskAccount(xuexitong.phone), xuexitong.loggedIn && !xuexitong.sessionExpired, xuexitong.busy, { go(ProfilePage.XUEXITONG) }, divider = true)
                        AccountItem("快递账户", Icons.Outlined.Inventory2, parcelSubtitle, parcelConnectedCount > 0, parcel.isSyncing, { go(ProfilePage.PARCEL) }, divider = true, statusText = parcelBadge)
                        AccountItem("喝水账户", Icons.Outlined.WaterDrop, maskAccount(water.phone), water.loggedIn, water.busy, { go(ProfilePage.WATER) })
                    }
                    SettingsHint("分别管理洗澡、洗衣、学习通、快递与喝水账户")
                }
                ProfilePage.WATER -> WaterAccountPage(water, waterModel) { confirm = it }
                ProfilePage.SHOWER -> ShowerAccountPage(shower, showerModel) { confirm = it }
                ProfilePage.LAUNDRY -> LaundryAccountPage(laundry, laundryModel) { confirm = it }
                ProfilePage.XUEXITONG -> XuexitongAccountPage(
                    state = xuexitong,
                    model = xuexitongModel,
                    onOpenNotificationHealth = { go(ProfilePage.NOTIFICATIONS) },
                )
                ProfilePage.PARCEL -> ParcelPlatformAccountsPage(parcel, parcelModel)
                ProfilePage.APP -> {
                    SettingsSection {
                        SettingsItem("外观", Icons.Outlined.DarkMode, value = ThemeMode.of(s.themeMode).label,
                            divider = true) { editor = "theme" }
                        SettingsItem(
                            title = "通知与后台提醒",
                            icon = Icons.Outlined.NotificationsActive,
                            subtitle = "系统权限检查、洗衣实时监听与学习通极速提醒",
                            value = backgroundHealth.summaryLabel(),
                            valueColor = if (backgroundHealth.allOptimal) BrandGreen else DangerFg,
                            divider = true,
                        ) { go(ProfilePage.NOTIFICATIONS) }
                        SettingsItem("桌面小组件", Icons.Outlined.Widgets,
                            "预览全套 5 款组件并一键添加到桌面", divider = true) {
                            context.startActivity(
                                android.content.Intent(context, com.fengkao.timetable.widget.WidgetPreviewActivity::class.java),
                            )
                        }
                        SettingsItem("欢迎页与功能介绍", Icons.Outlined.WavingHand,
                            "重新浏览余屿核心功能", divider = true, onClick = viewModel::reopenWelcome)
                        SettingsItem("高级设置", Icons.Outlined.Settings) { go(ProfilePage.ADVANCED) }
                    }
                }
                ProfilePage.NOTIFICATIONS -> NotificationHealthPage(
                    laundry = laundry,
                    laundryModel = laundryModel,
                    xuexitong = xuexitong,
                    xuexitongModel = xuexitongModel,
                )
                ProfilePage.ADVANCED -> {
                    SettingsSection {
                        SettingsItem("教务连接设置", Icons.Outlined.Language, "地址与数据来源", divider = true) { go(ProfilePage.TEACHING_SYNC) }
                        SettingsSwitchItem("预测性返回手势", Icons.Outlined.Swipe, "返回时随手势预览上一页，可取消返回", s.predictiveBack, viewModel::setPredictiveBack)
                    }
                    SettingsHint("连接设置与同步与数据使用同一份配置")
                    if (com.fengkao.timetable.BuildConfig.DEBUG) {
                        val effectiveApiBase = com.fengkao.timetable.data.update.AppBackendConfig.resolveApiBase(s.debugApiBaseOverride)
                        SettingsSection("开发联调（仅 Debug）") {
                            SettingsItem(
                                title = "更新与反馈接口基址",
                                icon = Icons.Outlined.Dns,
                                subtitle = effectiveApiBase,
                                value = if (s.debugApiBaseOverride.isBlank()) "默认" else "自定义",
                            ) { editor = "api_base" }
                        }
                        SettingsHint("仅 Debug 包生效，用于本地或测试环境联调更新检查、下载统计与反馈提交。")
                    }
                }
                ProfilePage.FEEDBACK -> com.fengkao.timetable.ui.feedback.FeedbackPageContent(onBack = ::back)
                ProfilePage.ABOUT -> AboutPage(
                    openLicenses = { go(ProfilePage.LICENSES) },
                    openFeedback = { go(ProfilePage.FEEDBACK) },
                    state = state,
                    downloadState = downloadState,
                    onUpdateAction = {
                        if (state.backendUpdate != null || state.fallbackUpdate != null ||
                            downloadState !is com.fengkao.timetable.data.update.ApkDownloadState.Idle
                        ) {
                            viewModel.openUpdateDialog()
                        } else {
                            viewModel.checkUpdate(manual = true)
                        }
                    },
                )
                ProfilePage.LICENSES -> LicensesPage(infoModel)
                ProfilePage.INSIGHTS -> Unit
            }
        }
        }
        }
        ProfileEditors(editor, s, start, viewModel) { editor = null }
        confirm?.let { action ->
            val user = action == "user"
            val waterAction = action.startsWith("water")
            val laundryAction = action == "laundry"
            val relogin = action.endsWith("login")
            val service = when {
                waterAction -> "喝水"
                laundryAction -> "洗衣"
                else -> "洗澡"
            }
            val busy = when {
                user -> state.syncing || state.backgroundSyncing
                waterAction -> water.busy
                laundryAction -> laundry.busy
                else -> shower.busy
            }
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text(if (user) "确认退出当前用户？" else if (relogin) "重新登录${service}账户？" else "退出${service}账户？") },
                text = { Text(when {
                    user -> "将退出学校门户并清除课表缓存，之后可重新导入。校园服务账户不受影响。"
                    laundryAction -> "将清除智慧笑联本地登录凭据，其他校园服务账户不受影响。"
                    else -> "仅移除${service}服务的登录凭据，保留同一账户的默认设备，其他账户不受影响。"
                }) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    confirm = null
                    when {
                        user -> viewModel.logout()
                        waterAction -> waterModel.logout()
                        laundryAction -> laundryModel.logout()
                        else -> showerModel.logout()
                    }
                }) { Text(if (relogin) "重新登录" else "退出", color = DangerFg) } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } }, containerColor = CardWhite)
        }
    }
}

internal fun summarizeParcelAccounts(state: ParcelUiState): Triple<String, Int, Boolean> {
    val connectedNames = mutableListOf<String>()
    var hasExpired = false
    val ecommerceLabels = listOf(
        EcommerceSessionPlatform.TAOBAO to "淘宝",
        EcommerceSessionPlatform.JD to "京东",
        EcommerceSessionPlatform.PDD to "拼多多",
    )
    ecommerceLabels.forEach { (platform, shortName) ->
        val acc = state.ecommerceAccounts[platform]
        if (acc != null) {
            if (acc.sessionExpired) hasExpired = true else connectedNames += shortName
        }
    }
    state.xiaomiAccount?.let { xm ->
        if (xm.sessionExpired) hasExpired = true else connectedNames += "小米"
    }
    val subtitle = when {
        connectedNames.isNotEmpty() -> connectedNames.joinToString(" · ")
        hasExpired -> "登录态已失效，点击重新绑定"
        else -> "淘宝 · 京东 · 拼多多 · 小米"
    }
    return Triple(subtitle, connectedNames.size, hasExpired)
}

private fun hostOf(url: String) = runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)
