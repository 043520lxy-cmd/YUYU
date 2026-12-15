package com.fengkao.timetable

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.fengkao.timetable.data.ScheduleRepository
import com.fengkao.timetable.data.laundry.LaundryNotifier
import com.fengkao.timetable.data.laundry.LaundryReminderKind
import com.fengkao.timetable.data.laundry.LaundryReminderScheduler
import com.fengkao.timetable.data.laundry.LaundryRepository
import com.fengkao.timetable.data.laundry.LaundryStore
import com.fengkao.timetable.data.laundry.XiaolianApi
import com.fengkao.timetable.data.local.ScheduleCache
import com.fengkao.timetable.data.local.CourseChangeStore
import com.fengkao.timetable.data.local.CourseNoteStore
import com.fengkao.timetable.data.local.SettingsStore
import com.fengkao.timetable.data.parcel.HiddenWebViewJdFetcher
import com.fengkao.timetable.data.parcel.HiddenWebViewPddFetcher
import com.fengkao.timetable.data.parcel.JdSessionProvider
import com.fengkao.timetable.data.parcel.ParcelRepository
import com.fengkao.timetable.data.parcel.ParcelStore
import com.fengkao.timetable.data.parcel.ParcelSyncScheduler
import com.fengkao.timetable.data.parcel.PddSessionProvider
import com.fengkao.timetable.data.parcel.TaobaoSessionProvider
import com.fengkao.timetable.data.parcel.WebSessionVaultManager
import com.fengkao.timetable.data.parcel.XiaomiExpressProvider
import com.fengkao.timetable.data.update.ApkDownloadManager
import com.fengkao.timetable.data.update.AppBackendUpdateClient
import com.fengkao.timetable.data.update.DownloadStatsReporter
import com.fengkao.timetable.data.update.InstallationIdStore
import com.fengkao.timetable.data.feedback.FeedbackApiClient
import com.fengkao.timetable.data.feedback.FeedbackImageStager
import com.fengkao.timetable.data.xuexitong.XuexitongRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.lang.ref.WeakReference

/**
 * 弱引用追踪当前前台 Activity，供京东 / 拼多多隐藏 WebView 抓取器在应用前台时安全挂载至窗口底层
 * （离开前台或后台 Worker 运行时自动退回无窗口离屏模式，绝不泄漏 Activity 引用）。
 */
class ForegroundActivityTracker : Application.ActivityLifecycleCallbacks {
    @Volatile
    private var currentRef: WeakReference<Activity>? = null

    fun currentActivity(): Activity? = currentRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        currentRef = WeakReference(activity)
    }

    override fun onActivityStarted(activity: Activity) {
        currentRef = WeakReference(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        currentRef = WeakReference(activity)
    }

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (currentRef?.get() === activity) {
            currentRef = null
        }
    }
}

/** 手工依赖容器（规模小，不引入 Hilt）；非首屏课表必需的模块统一懒加载，避免冷启动阻塞主线程 */
class AppContainer(
    context: Context,
    val activityTracker: ForegroundActivityTracker = ForegroundActivityTracker(),
) {
    private val appContext = context.applicationContext
    val settings = SettingsStore(appContext)
    val cache = ScheduleCache(appContext)
    val changes by lazy { CourseChangeStore(appContext) }
    val notes by lazy { CourseNoteStore(appContext) }
    val repository by lazy { ScheduleRepository(settings, cache, changes) }
    val xuexitong by lazy { XuexitongRepository(appContext) }
    private val parcelStore by lazy { ParcelStore(appContext) }
    val webSessionVault by lazy { WebSessionVaultManager(parcelStore) }
    val xiaomiExpress by lazy { XiaomiExpressProvider(parcelStore, appContext) }
    val taobaoSession by lazy { TaobaoSessionProvider(parcelStore, webSessionVault) }
    val jdSession by lazy {
        JdSessionProvider(
            store = parcelStore,
            vault = webSessionVault,
            webFetcher = HiddenWebViewJdFetcher(appContext) { activityTracker.currentActivity() },
        )
    }
    val pddSession by lazy {
        PddSessionProvider(
            store = parcelStore,
            vault = webSessionVault,
            webFetcher = HiddenWebViewPddFetcher(appContext) { activityTracker.currentActivity() },
        )
    }
    val parcel by lazy {
        ParcelRepository(
            store = parcelStore,
            initialProviders = listOf(
                xiaomiExpress,
                taobaoSession,
                jdSession,
                pddSession,
            ),
            onParcelsChanged = {
                com.fengkao.timetable.widget.ParcelWidgetUpdater.requestUpdateAll(appContext)
            },
        )
    }
    val laundryStore by lazy { LaundryStore(appContext) }
    val installationIdStore by lazy { InstallationIdStore(appContext) }
    val updateClient by lazy { AppBackendUpdateClient() }
    val downloadStatsReporter by lazy { DownloadStatsReporter(appContext) }
    val apkDownloadManager by lazy {
        ApkDownloadManager(
            appContext = appContext,
            installationIdStore = installationIdStore,
            statsReporter = downloadStatsReporter,
        )
    }
    val feedbackApiClient by lazy { FeedbackApiClient() }
    val feedbackImageStager by lazy { FeedbackImageStager(appContext) }
    val laundry by lazy {
        LaundryRepository(
            store = laundryStore,
            api = XiaolianApi(laundryStore),
            onRemindersChanged = {
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    runCatching { LaundryReminderScheduler.reschedule(appContext, laundryStore) }
                    runCatching { com.fengkao.timetable.widget.LaundryWidgetUpdater.updateAll(appContext) }
                }
            },
            onReminderEvent = { order, kind ->
                when (kind) {
                    LaundryReminderKind.ALMOST_FINISHED -> LaundryNotifier.notifyAlmostFinished(appContext, order)
                    LaundryReminderKind.FINISHED -> LaundryNotifier.notifyFinished(appContext, order)
                    LaundryReminderKind.STATUS_CHANGED -> LaundryNotifier.notifyStatusChanged(appContext, order)
                }
            },
        )
    }
}

class TimetableApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val tracker = ForegroundActivityTracker()
        registerActivityLifecycleCallbacks(tracker)
        container = AppContainer(this, tracker)
        // 立刻在 IO 线程预热 DataStore 设置缓存，让 MainActivity 创建时 settings 已在内存中就绪
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { container.settings.first() }
        }
        // 延后到首屏课表渲染完成后再在后台恢复提醒与包裹轮询，避免与冷启动首帧抢 CPU/磁盘
        Thread {
            runCatching { Thread.sleep(1_500L) }
            runCatching { com.fengkao.timetable.notify.NoteReminders.reschedule(this) }
            runCatching { com.fengkao.timetable.data.xuexitong.XuexitongNoticeScheduler.reconcile(this@TimetableApp) }
            runCatching { runBlocking { ParcelSyncScheduler.reconcile(this@TimetableApp, container.parcel) } }
            runCatching { runBlocking { LaundryReminderScheduler.reschedule(this@TimetableApp, container.laundry.store) } }
            runCatching { container.apkDownloadManager.cleanupOldApks(BuildConfig.VERSION_CODE) }
            runCatching { runBlocking { container.downloadStatsReporter.flushPending() } }
        }.start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 深浅模式切换：同步重绘全套 5 个桌面小组件
        com.fengkao.timetable.widget.WidgetUpdater.requestUpdateAll(this)
        com.fengkao.timetable.widget.LaundryWidgetUpdater.requestUpdateAll(this)
        com.fengkao.timetable.widget.ParcelWidgetUpdater.requestUpdateAll(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { com.fengkao.timetable.widget.ServiceWidgetUpdater.updateAll(applicationContext) }
        }
    }
}
