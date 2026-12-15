package com.fengkao.timetable.data.parcel

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fengkao.timetable.TimetableApp
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * 物流状态跃迁检测器（纯函数，便于单元测试验证）：
 * - 首次同步仅建立基线（`firstBaseline = true`），绝不补推历史状态通知；
 * - 后续同步仅在包裹**新变为**「派送中」或「已到站/待取件」时生成通知事件。
 */
object ParcelTransitionDetector {

    fun hasActiveParcels(parcels: List<ParcelRecord>): Boolean =
        parcels.any { !it.manualPickedUp && (it.status == ParcelStatus.IN_TRANSIT || it.status == ParcelStatus.PENDING_PICKUP) }

    fun isDelivering(record: ParcelRecord): Boolean =
        record.status == ParcelStatus.IN_TRANSIT &&
            (record.deliveryStage == DeliveryStage.DELIVERING ||
                (record.latestTrace != null && DELIVERING_TRACE_HINT_REGEX.containsMatchIn(record.latestTrace)))

    fun detectAlerts(
        previous: List<ParcelRecord>,
        current: List<ParcelRecord>,
        firstBaseline: Boolean,
    ): List<ParcelStatusAlert> {
        if (firstBaseline || current.isEmpty()) return emptyList()

        val prevById = previous.associateBy { it.id }
        val prevByTracking = previous
            .mapNotNull { r -> ParcelNormalizer.normalizeTrackingNo(r.trackingNo)?.let { it to r } }
            .toMap()

        val alerts = mutableListOf<ParcelStatusAlert>()
        for (after in current) {
            if (after.manualPickedUp || after.status == ParcelStatus.PICKED_UP) continue

            val normTracking = ParcelNormalizer.normalizeTrackingNo(after.trackingNo)
            val before = prevById[after.id] ?: normTracking?.let(prevByTracking::get)

            when {
                // 1. 新变为「已到站 / 待取件」
                after.status == ParcelStatus.PENDING_PICKUP -> {
                    val wasAlreadyPendingOrPicked = before != null &&
                        (before.status == ParcelStatus.PENDING_PICKUP || before.status == ParcelStatus.PICKED_UP || before.manualPickedUp)
                    if (!wasAlreadyPendingOrPicked) {
                        alerts += ParcelStatusAlert(after, ParcelAlertType.ARRIVED_PENDING_PICKUP)
                    }
                }

                // 2. 在途中新进入「派送中」阶段
                isDelivering(after) -> {
                    val wasAlreadyDeliveringOrLater = before != null &&
                        (isDelivering(before) || before.status.stage >= ParcelStatus.PENDING_PICKUP.stage || before.manualPickedUp)
                    if (!wasAlreadyDeliveringOrLater) {
                        alerts += ParcelStatusAlert(after, ParcelAlertType.DELIVERING)
                    }
                }
            }
        }
        return alerts
    }
}

/**
 * 校园快递每日定点后台同步 Worker（基于 WorkManager 单次任务链式调度）：
 * - 按用户自定义的每日时间点（默认 00:00、09:30、11:30、15:30、17:00、19:00）自动触发；
 * - 只要绑定任意同步平台且开启「到站自动提醒」即可按时运行，执行完毕后自动排程下一个时间点；
 * - 若所有平台登录态均失效（`NEED_LOGIN`），自动停止后续排程，避免后台无效重试。
 */
class ParcelSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TimetableApp ?: return Result.failure()
        val repository = app.container.parcel
        val store = repository.store

        val eligibility = ParcelSyncScheduler.evaluateEligibility(repository)
        if (!eligibility.shouldRun) {
            ParcelSyncScheduler.cancel(app)
            return Result.success()
        }
        val beforeParcels = eligibility.parcels
        val firstBaseline = eligibility.firstBaseline

        val report = repository.syncAll()
        val allNeedLogin = report.logs.isNotEmpty() && report.logs.all { it.outcome == SyncOutcome.NEED_LOGIN }
        if (allNeedLogin) {
            ParcelSyncScheduler.cancel(app)
            return Result.success()
        }

        val anyFailed = report.logs.isNotEmpty() &&
            report.syncedSources.isEmpty() &&
            report.logs.any { it.outcome == SyncOutcome.FAILURE }
        if (anyFailed) {
            if (runAttemptCount < 2) {
                return Result.retry()
            }
            ParcelSyncScheduler.reconcile(app, repository)
            return Result.success()
        }

        val afterParcels = store.parcels()
        if (report.syncedSources.isNotEmpty()) {
            store.setXiaomiBaselineDone(true)
        }

        val alerts = ParcelTransitionDetector.detectAlerts(
            previous = beforeParcels,
            current = afterParcels,
            firstBaseline = firstBaseline,
        )
        if (alerts.isNotEmpty()) {
            ParcelNotifier.notifyAlerts(app, alerts)
        }

        // 本轮完成后刷新桌面快递小组件并排程下一个自定义刷新时间点
        runCatching { com.fengkao.timetable.widget.ParcelWidgetUpdater.updateAll(app) }
        ParcelSyncScheduler.reconcile(app, repository)
        return Result.success()
    }
}

object ParcelSyncScheduler {

    const val WORK_NAME = "parcel_scheduled_sync"
    private const val LEGACY_PERIODIC_WORK_NAME = "parcel_active_logistics_poll"
    private const val MIN_LEAD_SECONDS = 30L

    /**
     * 计算距离 [now] 最近的下一次触发时刻（纯函数，便于单元测试）。
     * 若今日剩余时间点均已过（或距离不足 [minLeadSeconds] 秒），则顺延至次日首个时间点。
     */
    fun computeNextTriggerTime(
        now: ZonedDateTime,
        schedule: List<ParcelRefreshTime>,
        minLeadSeconds: Long = MIN_LEAD_SECONDS,
    ): ZonedDateTime? {
        val normalized = ParcelRefreshTime.normalize(schedule)
        if (normalized.isEmpty()) return null

        val threshold = now.plusSeconds(minLeadSeconds)
        val today = now.toLocalDate()
        for (slot in normalized) {
            val candidate = today.atTime(LocalTime.of(slot.hour, slot.minute)).atZone(now.zone)
            if (!candidate.isBefore(threshold)) {
                return candidate
            }
        }
        val first = normalized.first()
        return today.plusDays(1).atTime(LocalTime.of(first.hour, first.minute)).atZone(now.zone)
    }

    fun formatNextTriggerLabel(
        schedule: List<ParcelRefreshTime>,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): String? {
        val next = computeNextTriggerTime(now, schedule) ?: return null
        val dayPrefix = if (next.toLocalDate() == now.toLocalDate()) "今天" else "明天"
        return "$dayPrefix ${ParcelRefreshTime(next.hour, next.minute).format()}"
    }

    fun scheduleNext(
        context: Context,
        schedule: List<ParcelRefreshTime>,
        now: ZonedDateTime = ZonedDateTime.now(),
    ) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)

        val nextTrigger = computeNextTriggerTime(now, schedule)
        if (nextTrigger == null) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }

        val delayMillis = Duration.between(now, nextTrigger).toMillis().coerceAtLeast(MIN_LEAD_SECONDS * 1000L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ParcelSyncWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        wm.enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(LEGACY_PERIODIC_WORK_NAME)
        wm.cancelUniqueWork(WORK_NAME)
    }

    internal data class SyncEligibility(
        val shouldRun: Boolean,
        val firstBaseline: Boolean = false,
        val parcels: List<ParcelRecord> = emptyList(),
        val schedule: List<ParcelRefreshTime> = emptyList(),
    )

    internal suspend fun evaluateEligibility(repository: ParcelRepository): SyncEligibility {
        val store = repository.store
        if (!store.isBackgroundSyncEnabled()) return SyncEligibility(shouldRun = false)
        val configured = repository.registeredProviders().any {
            runCatching { it.isConfigured() }.getOrDefault(false)
        }
        if (!configured) return SyncEligibility(shouldRun = false)
        val schedule = store.autoRefreshTimes()
        if (schedule.isEmpty()) return SyncEligibility(shouldRun = false)
        val firstBaseline = !store.isXiaomiBaselineDone()
        val parcels = store.parcels()
        return SyncEligibility(
            shouldRun = true,
            firstBaseline = firstBaseline,
            parcels = parcels,
            schedule = schedule,
        )
    }

    /**
     * 根据当前开关、已绑定平台与自定义刷新时间点，动态排程下一次后台同步或取消任务。
     */
    suspend fun reconcile(context: Context, repository: ParcelRepository) {
        val eligibility = evaluateEligibility(repository)
        if (eligibility.shouldRun) {
            scheduleNext(context, eligibility.schedule)
        } else {
            cancel(context)
        }
    }
}
