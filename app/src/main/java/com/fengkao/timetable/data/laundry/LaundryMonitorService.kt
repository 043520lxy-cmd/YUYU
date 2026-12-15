package com.fengkao.timetable.data.laundry

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.fengkao.timetable.TimetableApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 校园洗衣进行中实时倒计时与状态核对前台服务。
 *
 * 解决无服务端推送场景下 Doze / 国产系统后台冻结导致「洗完不通知、打开 App 才弹出」的问题：
 * - 仅在存在进行中且开启提醒的洗护订单时启动；
 * - 显示静音常驻进度条通知，倒计时归零后每 30 秒核对服务端状态，期间每 3 分钟轻度校准防提前完成；
 * - 订单变为已完成 / 异常 / 取消，或超过轮询窗口后立即调用 [stopSelf] 自动销毁，闲时零耗电。
 */
class LaundryMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS_LIVE) {
            scope.launch {
                val app = applicationContext as? TimetableApp
                val store = app?.container?.laundryStore ?: LaundryStore(applicationContext)
                val now = System.currentTimeMillis()
                val active = LaundryReminderPlanner.activeMonitoredOrders(
                    orders = store.orders(),
                    prefs = store.reminderPrefs(),
                    nowMillis = now,
                )
                dismissedOrderIds.addAll(active.map { it.orderId })
                LaundryReminderScheduler.reschedule(applicationContext, store)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val initialOrders = runCatching {
            val app = applicationContext as? TimetableApp
            val store = app?.container?.laundryStore ?: LaundryStore(applicationContext)
            runBlocking {
                LaundryReminderPlanner.activeMonitoredOrders(
                    orders = store.orders(),
                    prefs = store.reminderPrefs(),
                    nowMillis = System.currentTimeMillis(),
                )
            }
        }.getOrDefault(emptyList())

        val started = promoteForeground(
            LaundryNotifier.buildLiveProgressNotification(this, initialOrders),
        )
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        running.set(true)
        ensureMonitorLoop()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ dataSync 前台服务时长到达系统上限时，优雅退回精确闹钟兜底并立即停止服务。
        monitorJob?.cancel()
        running.set(false)
        val app = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { LaundryReminderScheduler.reschedule(app, startLiveIfNeeded = false) }
        }
        stopSelf()
    }

    override fun onDestroy() {
        running.set(false)
        monitorJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun promoteForeground(notification: android.app.Notification): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    LaundryNotifier.LIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(LaundryNotifier.LIVE_NOTIFICATION_ID, notification)
            }
            true
        }.getOrDefault(false)

    private fun ensureMonitorLoop() {
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch {
            val serviceStartedAt = System.currentTimeMillis()
            var lastServerSyncAt = 0L
            try {
                while (isActive) {
                    val app = applicationContext as? TimetableApp
                    val repo = app?.container?.laundry
                    val store = repo?.store ?: LaundryStore(applicationContext)
                    val prefs = store.reminderPrefs()
                    val now = System.currentTimeMillis()
                    val active = LaundryReminderPlanner.activeMonitoredOrders(
                        orders = store.orders(),
                        prefs = prefs,
                        nowMillis = now,
                    ).filterNot { it.orderId in dismissedOrderIds }

                    if (!prefs.enabled || !prefs.liveMonitorEnabled || active.isEmpty()) {
                        break
                    }

                    updateNotification(active, now)

                    val decision = LaundryReminderPlanner.computeNextLiveLoopDecision(
                        orders = active,
                        prefs = prefs,
                        nowMillis = now,
                        lastServerSyncMillis = lastServerSyncAt,
                        serviceStartedAtMillis = serviceStartedAt,
                    )

                    if (decision.syncKind != LaundryLiveSyncKind.NONE && repo != null) {
                        lastServerSyncAt = now
                        runCatching {
                            when (decision.syncKind) {
                                LaundryLiveSyncKind.DUE_CHECK -> repo.checkDueOrdersForReminders(now)
                                LaundryLiveSyncKind.CALIBRATE -> {
                                    if (store.authState().loggedIn) {
                                        repo.refreshOrders(page = 1)
                                    }
                                }
                                LaundryLiveSyncKind.NONE -> Unit
                            }
                        }
                        runCatching { com.fengkao.timetable.widget.LaundryWidgetUpdater.updateAll(applicationContext) }

                        val afterNow = System.currentTimeMillis()
                        val remainingActive = LaundryReminderPlanner.activeMonitoredOrders(
                            orders = store.orders(),
                            prefs = store.reminderPrefs(),
                            nowMillis = afterNow,
                        ).filterNot { it.orderId in dismissedOrderIds }
                        if (remainingActive.isEmpty()) {
                            break
                        }
                        updateNotification(remainingActive, afterNow)
                        val nextAfterSync = LaundryReminderPlanner.computeNextLiveLoopDecision(
                            orders = remainingActive,
                            prefs = store.reminderPrefs(),
                            nowMillis = afterNow,
                            lastServerSyncMillis = lastServerSyncAt,
                            serviceStartedAtMillis = serviceStartedAt,
                        )
                        delay(nextAfterSync.delayMillis)
                    } else {
                        delay(decision.delayMillis)
                    }
                }
            } catch (_: CancellationException) {
                // 正常取消
            } finally {
                running.set(false)
                stopSelf()
            }
        }
    }

    private fun updateNotification(activeOrders: List<LaundryOrder>, nowMillis: Long) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.notify(
                LaundryNotifier.LIVE_NOTIFICATION_ID,
                LaundryNotifier.buildLiveProgressNotification(this, activeOrders, nowMillis),
            )
        }
    }

    companion object {
        const val ACTION_DISMISS_LIVE = "com.fengkao.timetable.LAUNDRY_DISMISS_LIVE"

        private val running = AtomicBoolean(false)
        private val dismissedOrderIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

        fun isRunning(): Boolean = running.get()

        fun isOrderDismissed(orderId: String): Boolean = orderId in dismissedOrderIds

        fun clearDismissedOrders() {
            dismissedOrderIds.clear()
        }

        fun pruneDismissedOrders(activeOrderIds: Set<String>) {
            dismissedOrderIds.retainAll(activeOrderIds)
        }

        fun syncState(context: Context, shouldRun: Boolean) {
            val app = context.applicationContext
            if (shouldRun) {
                if (!running.get()) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            app,
                            Intent(app, LaundryMonitorService::class.java),
                        )
                    }
                }
            } else if (running.get()) {
                runCatching {
                    app.stopService(Intent(app, LaundryMonitorService::class.java))
                }
                running.set(false)
            }
        }
    }
}
