package com.fengkao.timetable.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fengkao.timetable.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 桌面小组件统一中心（面向用户的预览 + 一键添加到桌面，同时兼容 QA 演示 Intent）：
 * - 通过真实 RemoteViews 管线同屏渲染全套 5 款组件（课表 4×2、课表 2×2、洗澡 2×2、洗衣 2×2、快递 2×2）；
 * - 支持在「实时数据」与「演示效果」之间一键切换，自动跟随系统浅色/深色模式；
 * - 针对小米 HyperOS / MIUI 等默认关闭「桌面快捷方式」权限导致静默拦截的场景，自动检测并提供直达权限设置与手动添加引导。
 */
class WidgetPreviewActivity : ComponentActivity() {

    private var initialDemoKind by mutableStateOf<String?>(null)
    private var screenshotMode by mutableStateOf(false)
    private var windowFocused by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntent(intent)
        setContent {
            TimetableTheme {
                WidgetCenterScreen(
                    forcedDemoKind = initialDemoKind,
                    screenshotMode = screenshotMode,
                    windowFocused = { windowFocused },
                    onBack = ::finish,
                )
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowFocused = hasFocus
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        initialDemoKind = intent?.getStringExtra("demo")
        screenshotMode = intent?.getBooleanExtra("screenshot", false) == true
    }
}

private data class WidgetPreviewBundle(
    val course4x2: RemoteViews,
    val course2x2: RemoteViews,
    val shower2x2: RemoteViews,
    val laundry2x2: RemoteViews,
    val parcel2x2: RemoteViews,
)

private data class PinGuidePrompt(
    val widgetTitle: String,
    val outcome: PinOutcome,
)

@Composable
private fun WidgetCenterScreen(
    forcedDemoKind: String?,
    screenshotMode: Boolean,
    windowFocused: () -> Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val mediumWidthDp = (screenWidthDp - 40).coerceIn(280, 420)
    var useDemo by remember(forcedDemoKind) { mutableStateOf(forcedDemoKind != null) }
    var bundle by remember { mutableStateOf<WidgetPreviewBundle?>(null) }
    var pinGuide by remember { mutableStateOf<PinGuidePrompt?>(null) }
    var activePinJob by remember { mutableStateOf<Job?>(null) }
    var lastPinCallbackProvider by remember { mutableStateOf<String?>(null) }
    var lastRequestedTitleByProvider by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(Unit) {
        WidgetPinHelper.pinSuccessEvents.collect { providerName ->
            lastPinCallbackProvider = providerName
            val title = lastRequestedTitleByProvider[providerName] ?: "小组件"
            Toast.makeText(context, "「$title」已添加到桌面", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerPin(title: String, providerClass: Class<*>, previewViews: RemoteViews?) {
        activePinJob?.cancel()
        lastPinCallbackProvider = null
        lastRequestedTitleByProvider = lastRequestedTitleByProvider + (providerClass.name to title)
        val beforeCount = WidgetPinHelper.widgetCount(context, providerClass)
        val accepted = WidgetPinHelper.requestPin(context, providerClass, previewViews)
        if (!accepted) {
            pinGuide = PinGuidePrompt(title, PinOutcome.UNSUPPORTED)
            return
        }
        activePinJob = scope.launch {
            var lostFocus = false
            var callbackHit = false
            var countGrew = false
            for (step in 0 until 8) {
                delay(150L)
                if (!windowFocused()) {
                    lostFocus = true
                    break
                }
                if (lastPinCallbackProvider == providerClass.name) {
                    callbackHit = true
                    break
                }
                if (WidgetPinHelper.widgetCount(context, providerClass) > beforeCount) {
                    countGrew = true
                    break
                }
            }
            when (WidgetPinHelper.classifyPinResult(true, callbackHit, countGrew, lostFocus)) {
                PinOutcome.ADDED -> {
                    if (!callbackHit) {
                        Toast.makeText(context, "「$title」已添加到桌面", Toast.LENGTH_SHORT).show()
                    }
                }
                PinOutcome.DIALOG_SHOWN -> Unit
                PinOutcome.SILENTLY_BLOCKED, PinOutcome.UNSUPPORTED -> {
                    pinGuide = PinGuidePrompt(title, PinOutcome.SILENTLY_BLOCKED)
                }
            }
        }
    }

    LaunchedEffect(useDemo, forcedDemoKind, mediumWidthDp, IsDark) {
        bundle = withContext(Dispatchers.IO) {
            val courseSnap = if (useDemo) {
                WidgetData.demoSnapshot(forcedDemoKind ?: "soon")
            } else {
                WidgetData.load(context)
            }
            val weather = if (useDemo) WidgetWeather.Info(code = 0, temp = 24) else WidgetWeather.cached(context)
            val laundrySnap = if (useDemo) {
                LaundryWidgetData.demoSnapshot(LaundryWidgetPhase.RUNNING)
            } else {
                LaundryWidgetUpdater.loadSnapshot(context)
            }
            val parcelSnap = if (useDemo) {
                ParcelWidgetData.demoSnapshot(ParcelWidgetPhase.PENDING_PICKUP, multi = true)
            } else {
                ParcelWidgetUpdater.loadSnapshot(context)
            }
            val showerVisual = if (useDemo) {
                ServiceWidgetUpdater.demoVisual(ShowerWidgetPhase.READY)
            } else {
                loadRealShowerPreview(context)
            }
            WidgetPreviewBundle(
                course4x2 = WidgetRenderer.render(context, medium = true, courseSnap, weather, mediumWidthDp),
                course2x2 = WidgetRenderer.render(context, medium = false, courseSnap, weather, 180),
                shower2x2 = ServiceWidgetUpdater.render(context, showerVisual),
                laundry2x2 = LaundryWidgetRenderer.render(context, laundrySnap, interactive = false),
                parcel2x2 = ParcelWidgetRenderer.render(context, parcelSnap, interactive = false),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = InkDark,
                )
            }
            Text(
                text = "桌面小组件",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            if (!screenshotMode) {
                Row(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardWhite)
                        .padding(3.dp),
                ) {
                    ModePill("实时", !useDemo) { useDemo = false }
                    ModePill("演示", useDemo) { useDemo = true }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                text = "全套 5 款组件统一采用纯净底卡与语义主色，自动跟随系统浅色 / 深色模式。点击下方按钮可直接添加到桌面。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = InkMid,
            )

            val b = bundle
            if (b == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = BrandGreen)
                }
            } else {
                // 1. 课表 4×2
                WidgetPreviewSection(
                    title = "下一节课 · 4×2",
                    subtitle = "左侧倒计时 + 右侧今日课程时间轴",
                    screenshotMode = screenshotMode,
                    onPin = { triggerPin("下一节课 · 4×2", Widget4x2Provider::class.java, b.course4x2) },
                ) {
                    RemoteViewsHost(
                        views = b.course4x2,
                        width = mediumWidthDp.dp,
                        height = (mediumWidthDp / 2).coerceIn(168, 196).dp,
                    )
                }

                // 2. 课表 2×2
                WidgetPreviewSection(
                    title = "下一节课 · 2×2",
                    subtitle = "核心倒计时、教室、新余校园天气与下节预告",
                    screenshotMode = screenshotMode,
                    onPin = { triggerPin("下一节课 · 2×2", Widget2x2Provider::class.java, b.course2x2) },
                ) {
                    RemoteViewsHost(views = b.course2x2, width = 180.dp, height = 180.dp)
                }

                // 3. 洗衣 2×2
                WidgetPreviewSection(
                    title = "洗衣 · 2×2",
                    subtitle = "洗护进行中倒计时与进度环，空闲一键扫码洗衣",
                    screenshotMode = screenshotMode,
                    onPin = { triggerPin("洗衣 · 2×2", LaundryWidgetProvider::class.java, b.laundry2x2) },
                ) {
                    RemoteViewsHost(views = b.laundry2x2, width = 180.dp, height = 180.dp)
                }

                // 4. 快递 2×2
                WidgetPreviewSection(
                    title = "快递 · 2×2",
                    subtitle = "焦点取件码、多件原地翻页与一键亮身份码",
                    screenshotMode = screenshotMode,
                    onPin = { triggerPin("快递 · 2×2", ParcelWidgetProvider::class.java, b.parcel2x2) },
                ) {
                    RemoteViewsHost(views = b.parcel2x2, width = 180.dp, height = 180.dp)
                }

                // 5. 洗澡 2×2
                WidgetPreviewSection(
                    title = "洗澡 · 2×2",
                    subtitle = "显式绑定热水器与账户，蓝牙一键开关水",
                    screenshotMode = screenshotMode,
                    onPin = { triggerPin("洗澡 · 2×2", ShowerControlWidgetProvider::class.java, b.shower2x2) },
                ) {
                    RemoteViewsHost(views = b.shower2x2, width = 180.dp, height = 180.dp)
                }
            }
        }
    }

    pinGuide?.let { prompt ->
        val xiaomi = remember { WidgetPinHelper.isXiaomiDevice() }
        val bodyText = if (xiaomi) {
            "小米 / 澎湃 OS 默认会拦截应用内直接添加小组件，你可以：\n\n" +
                "1. 点击下方「前往权限设置」，开启「桌面快捷方式」权限后返回重试；\n" +
                "2. 若开启后系统桌面仍限制，可在桌面双指捏合 → 点「添加小部件」→ 拉到底部「安卓小部件 / 支持小部件的应用」→ 找到「余屿」添加「${prompt.widgetTitle}」。"
        } else {
            "当前系统桌面未响应应用内一键添加，你可以：\n\n" +
                "1. 点击下方「前往权限设置」确认已允许创建桌面快捷方式；\n" +
                "2. 或返回手机桌面长按空白处 → 进入「小组件」列表 → 找到「余屿」添加「${prompt.widgetTitle}」。"
        }
        AlertDialog(
            onDismissRequest = { pinGuide = null },
            containerColor = CardWhite,
            title = {
                Text(
                    text = "未能自动添加到桌面",
                    color = InkDark,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
            },
            text = {
                Text(
                    text = bodyText,
                    color = InkMid,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pinGuide = null
                        WidgetPinHelper.openShortcutPermissionSettings(context)
                    },
                ) {
                    Text("前往权限设置", color = BrandGreen, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pinGuide = null }) {
                    Text("知道了", color = InkGray)
                }
            },
        )
    }
}

@Composable
private fun ModePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) BrandGreen else CardWhite)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) androidx.compose.ui.graphics.Color.White else InkMid,
        )
    }
}

@Composable
private fun WidgetPreviewSection(
    title: String,
    subtitle: String,
    screenshotMode: Boolean,
    onPin: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = InkGray,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (!screenshotMode) {
                FilledTonalButton(
                    onClick = onPin,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = BrandGreenSoft,
                        contentColor = BrandGreen,
                    ),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加到桌面", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
        ) {
            preview()
        }
    }
}

@Composable
private fun RemoteViewsHost(
    views: RemoteViews,
    width: Dp,
    height: Dp,
) {
    AndroidView(
        factory = { ctx -> FrameLayout(ctx) },
        update = { container ->
            container.removeAllViews()
            val applied = views.apply(container.context, container)
            container.addView(
                applied,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        },
        modifier = Modifier.size(width = width, height = height),
    )
}

private fun loadRealShowerPreview(context: Context): ServiceWidgetVisual {
    val shower = com.fengkao.timetable.data.shower.ShowerStore(context)
    val device = shower.devices().firstOrNull()
    val account = shower.accounts().firstOrNull()
    if (device == null || account == null) {
        return ServiceWidgetUpdater.demoVisual(ShowerWidgetPhase.UNBOUND)
    }
    val label = com.fengkao.timetable.data.shower.showerAccountDisplayName(
        account.phone,
        shower.accountNotes()[account.phone],
    )
    return ServiceWidgetVisual(
        phase = ShowerWidgetPhase.READY,
        badgeLabel = "蓝牙就绪",
        deviceName = device.name,
        accountLabel = label,
        statusHint = "添加后点击绑定设备",
        actionLabel = "开启热水",
    )
}
