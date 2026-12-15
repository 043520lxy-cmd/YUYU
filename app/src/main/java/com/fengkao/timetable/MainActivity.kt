package com.fengkao.timetable

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.fengkao.timetable.ui.MainScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.fengkao.timetable.ui.MainViewModel
import com.fengkao.timetable.ui.theme.TimetableTheme
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.welcome.WelcomeScreen
import com.fengkao.timetable.widget.WidgetClicks
import com.fengkao.timetable.widget.WidgetUpdater

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 尽早触发 MainViewModel 构造与后台 bootstrap，不等首帧组合
        val vm = viewModel
        handleWidgetIntent(intent)
        setContent {
            TimetableTheme {
                AppRoot(vm)
            }
        }
        // 将系统启动画面无缝保持到课表缓存就绪（通常 <50ms，设 600ms 安全上限），首帧直接呈现课表，消除白屏转圈闪烁
        val contentView: View = findViewById(android.R.id.content)
        val waitStartMs = SystemClock.uptimeMillis()
        contentView.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val ready = vm.state.value.bootstrapped ||
                        (SystemClock.uptimeMillis() - waitStartMs) > 600L
                    if (ready) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                    }
                    return ready
                }
            }
        )
        lifecycleScope.launch {
            vm.state.first { it.bootstrapped }
            contentView.invalidate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppForegrounded()
        // 异步回写全套 5 个桌面 Widget，避免主线程跨进程查询与读取加密存储造成卡顿
        val appCtx = applicationContext
        WidgetUpdater.requestUpdateAll(appCtx)
        com.fengkao.timetable.widget.LaundryWidgetUpdater.requestUpdateAll(appCtx)
        com.fengkao.timetable.widget.ParcelWidgetUpdater.requestUpdateAll(appCtx)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { com.fengkao.timetable.widget.ServiceWidgetUpdater.updateAll(appCtx) }
        }
    }

    /** 桌面 Widget / 通知深链 */
    private fun handleWidgetIntent(intent: Intent?) {
        when (intent?.action) {
            WidgetClicks.ACTION_OPEN_COURSE -> {
                val key = intent.getStringExtra(WidgetClicks.EXTRA_COURSE_KEY)
                if (!key.isNullOrBlank()) viewModel.openCourseFromWidget(key)
            }
            WidgetClicks.ACTION_OPEN_SHOWER -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "shower"
            }
            WidgetClicks.ACTION_OPEN_LAUNDRY -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "laundry"
                intent.getStringExtra(WidgetClicks.EXTRA_LAUNDRY_ORDER_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryOrderId = it }
            }
            WidgetClicks.ACTION_OPEN_LAUNDRY_SCAN -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "laundry"
                com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryScan = true
            }
            WidgetClicks.ACTION_OPEN_PARCEL -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "parcel"
            }
            WidgetClicks.ACTION_OPEN_PARCEL_IDENTITY -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "parcel"
                com.fengkao.timetable.ui.service.ServiceSelection.pendingParcelIdentity = true
            }
            com.fengkao.timetable.data.xuexitong.XuexitongNotifier.ACTION_OPEN_NOTICES ->
                viewModel.requestOpenNotices()
            com.fengkao.timetable.notify.NoteReminders.ACTION_OPEN_NOTES ->
                intent.getStringExtra(com.fengkao.timetable.notify.NoteReminders.EXTRA_COURSE)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { viewModel.openNotesForCourse(it) }
            com.fengkao.timetable.data.parcel.ParcelNotifier.ACTION_OPEN_PARCELS -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "parcel"
            }
            com.fengkao.timetable.data.laundry.LaundryNotifier.ACTION_OPEN_LAUNDRY -> {
                viewModel.setTab(1)
                com.fengkao.timetable.ui.service.ServiceSelection.activeId = "laundry"
                intent.getStringExtra(com.fengkao.timetable.data.laundry.LaundryNotifier.EXTRA_ORDER_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { com.fengkao.timetable.ui.service.ServiceSelection.pendingLaundryOrderId = it }
            }
            com.fengkao.timetable.data.update.ApkDownloadNotifier.ACTION_OPEN_UPDATE -> {
                viewModel.openUpdateDialog()
            }
        }
    }
}

private enum class RootDestination { BOOT, WELCOME, MAIN }

@Composable
private fun AppRoot(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val dest = when {
        !state.bootstrapped -> RootDestination.BOOT
        !state.settings.welcomeCompleted -> RootDestination.WELCOME
        else -> RootDestination.MAIN
    }
    AnimatedContent(
        targetState = dest,
        transitionSpec = {
            if (initialState == RootDestination.BOOT) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                (fadeIn(tween(340, easing = FastOutSlowInEasing)) +
                    scaleIn(tween(340, easing = FastOutSlowInEasing), initialScale = 0.985f)) togetherWith
                    fadeOut(tween(220, easing = FastOutSlowInEasing))
            }
        },
        label = "app-root",
    ) { target ->
        when (target) {
            RootDestination.BOOT -> Box(Modifier.fillMaxSize().background(appBackground()))
            RootDestination.WELCOME -> WelcomeScreen(viewModel)
            RootDestination.MAIN -> MainScaffold(viewModel)
        }
    }
    if (state.portalOpen) com.fengkao.timetable.ui.login.PortalImport(viewModel, state.loginBusy, state.loginError)
}
