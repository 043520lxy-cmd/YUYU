package com.fengkao.timetable

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.fengkao.timetable.data.ScheduleRepository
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

/** 手工依赖容器（规模小，不引入 Hilt） */
class AppContainer(
    context: Context,
    val activityTracker: ForegroundActivityTracker = ForegroundActivityTracker(),
) {
    private val appContext = context.applicationContext
    val settings = SettingsStore(appContext)
    val cache = ScheduleCache(appContext)
    val changes = CourseChangeStore(appContext)
    val notes = CourseNoteStore(appContext)
    val repository = ScheduleRepository(settings, cache, changes)
    val xuexitong = XuexitongRepository(appContext)
    private val parcelStore = ParcelStore(appContext)
    val webSessionVault = WebSessionVaultManager(parcelStore)
    val xiaomiExpress = XiaomiExpressProvider(parcelStore, appContext)
    val taobaoSession = TaobaoSessionProvider(parcelStore, webSessionVault)
    val jdSession = JdSessionProvider(
        store = parcelStore,
        vault = webSessionVault,
        webFetcher = HiddenWebViewJdFetcher(appContext) { activityTracker.currentActivity() },
    )
    val pddSession = PddSessionProvider(
        store = parcelStore,
        vault = webSessionVault,
        webFetcher = HiddenWebViewPddFetcher(appContext) { activityTracker.currentActivity() },
    )
    val parcel = ParcelRepository(
        store = parcelStore,
        initialProviders = listOf(
            xiaomiExpress,
            taobaoSession,
            jdSession,
            pddSession,
        ),
    )
    val laundryStore = LaundryStore(appContext)
    val laundry = LaundryRepository(
        store = laundryStore,
        api = XiaolianApi(laundryStore),
        onRemindersChanged = {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching { LaundryReminderScheduler.reschedule(appContext, laundryStore) }
            }
        },
    )

}

class TimetableApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val tracker = ForegroundActivityTracker()
        registerActivityLifecycleCallbacks(tracker)
        container = AppContainer(this, tracker)
        // 进程刚起来时把笔记提醒与活跃包裹轮询排上：强停/重启后也能按需恢复
        // 读的是几十条的小 JSON，仍放后台线程，避免拖慢冷启动首帧
        Thread {
            runCatching { com.fengkao.timetable.notify.NoteReminders.reschedule(this) }
            runCatching { runBlocking { ParcelSyncScheduler.reconcile(this@TimetableApp, container.parcel) } }
            runCatching { runBlocking { LaundryReminderScheduler.reschedule(this@TimetableApp, container.laundryStore) } }
        }.start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 深浅模式切换：玻璃底图按新配置重绘（进程存活时立即生效）
        com.fengkao.timetable.widget.WidgetUpdater.requestUpdateAll(this)
    }
}
