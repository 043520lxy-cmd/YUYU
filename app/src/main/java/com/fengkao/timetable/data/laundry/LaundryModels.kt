package com.fengkao.timetable.data.laundry

import kotlinx.serialization.Serializable

/**
 * 智慧笑联洗护设备品类：4 洗衣机、7 干衣机、11 洗鞋机。
 */
@Serializable
enum class LaundryDeviceType(
    val apiCode: Int,
    val label: String,
    val modeFieldLabel: String,
    val notifyTitlePrefix: String,
) {
    WASHER(
        apiCode = 4,
        label = "洗衣机",
        modeFieldLabel = "洗衣模式",
        notifyTitlePrefix = "洗衣通知",
    ),
    DRYER(
        apiCode = 7,
        label = "烘干机",
        modeFieldLabel = "干衣模式",
        notifyTitlePrefix = "烘干通知",
    ),
    SHOE_WASHER(
        apiCode = 11,
        label = "洗鞋机",
        modeFieldLabel = "洗鞋模式",
        notifyTitlePrefix = "洗鞋通知",
    );

    companion object {
        val ALL_API_CODES: Set<Int> = setOf(4, 7, 11)

        fun fromApiCode(code: Int): LaundryDeviceType? = entries.firstOrNull { it.apiCode == code }
    }
}

/**
 * 设备状态：0 空闲、1 使用中、-1 离线、2 停用、3 清洁中、10 故障。
 */
@Serializable
enum class LaundryDeviceStatus(val apiCode: Int, val label: String) {
    IDLE(0, "空闲"),
    RUNNING(1, "使用中"),
    OFFLINE(-1, "离线"),
    DISABLED(2, "停用"),
    CLEANING(3, "清洁中"),
    FAULT(10, "故障"),
    UNKNOWN(-99, "待确认");

    companion object {
        fun fromApiCode(code: Int): LaundryDeviceStatus = entries.firstOrNull { it.apiCode == code } ?: UNKNOWN
    }
}

/**
 * 订单状态：0 待付款、1 已支付、2 进行中、3 已完成、4 系统退单、5 手动退单、
 * 6 系统取消、7 手动取消、8 扣款中、9 异常、10 待使用。
 */
@Serializable
enum class LaundryOrderStatus(val apiCode: Int, val label: String) {
    PENDING_PAY(0, "待付款"),
    PAID(1, "已支付"),
    RUNNING(2, "进行中"),
    COMPLETED(3, "已完成"),
    SYSTEM_REFUND(4, "系统退单"),
    MANUAL_REFUND(5, "手动退单"),
    SYSTEM_CANCELLED(6, "系统取消"),
    MANUAL_CANCELLED(7, "手动取消"),
    DEDUCTING(8, "扣款中"),
    ABNORMAL(9, "异常"),
    PENDING_USE(10, "待使用");

    val isActive: Boolean
        get() = this == PENDING_PAY || this == PAID || this == RUNNING || this == DEDUCTING || this == PENDING_USE

    companion object {
        fun fromApiCode(code: Int): LaundryOrderStatus = entries.firstOrNull { it.apiCode == code } ?: ABNORMAL
    }
}

object LaundryReservation {
    /** 现场扫码 */
    const val QR_SCAN = 0

    /** 列表选择 */
    const val LIST_SELECT = 5
}

@Serializable
data class LaundryTokens(
    val accessToken: String = "",
    val refreshToken: String = "",
) {
    val valid: Boolean get() = accessToken.isNotBlank()
}

@Serializable
data class LaundryAuthState(
    val loggedIn: Boolean = false,
    val nickName: String = "",
    val mobile: String = "",
    val schoolName: String = "",
    val schoolId: Long = 0L,
    val campusId: Long = 0L,
    val balanceCents: Long = 0L,
    val frozenCents: Long = 0L,
) {
    val maskedMobile: String
        get() = if (mobile.length == 11) "${mobile.take(3)}****${mobile.takeLast(4)}" else mobile
}

@Serializable
data class LaundryBuilding(
    val id: Long,
    val name: String,
)

@Serializable
data class LaundryRoom(
    val id: Long,
    val floorName: String = "",
    val roomName: String = "",
    val buildingName: String = "",
    val entName: String = "",
) {
    val displayName: String
        get() = listOf(floorName, roomName).filter { it.isNotBlank() }.joinToString(" · ")
            .ifBlank { if (id == 0L) "全部房间" else "洗衣房 #$id" }
}

data class LaundryDevicePage(
    val devices: List<LaundryDevice>,
    val freeNum: Int,
    val deviceNum: Int,
)

@Serializable
data class LaundryDevice(
    val deviceId: String,
    val deviceCode: String,
    val name: String,
    val type: LaundryDeviceType,
    val buildingId: Long = 0L,
    val roomId: Long = 0L,
    val storeName: String = "",
    val floorName: String = "",
    val location: String = "",
    val macAddress: String = "",
    val status: LaundryDeviceStatus = LaundryDeviceStatus.UNKNOWN,
    val runStatus: Int = 0,
    val remainingSeconds: Int = 0,
    val expectedFinishAtMillis: Long? = null,
    val openOptional: Boolean = false,
    val inService: Boolean = true,
    val activeOrderId: String? = null,
    val updatedAtMillis: Long = 0L,
) {
    /** 仅空闲、允许列表选择且未关闭服务的设备开放列表选用，否则需现场扫码。 */
    val canSelectFromList: Boolean
        get() = status == LaundryDeviceStatus.IDLE && openOptional && inService

    fun remainingSecondsAt(nowMillis: Long): Int? {
        val finishAt = expectedFinishAtMillis ?: return remainingSeconds.takeIf { it > 0 }
        return ((finishAt - nowMillis) / 1000L).toInt().coerceAtLeast(0)
    }

    fun effectiveStatusAt(nowMillis: Long): LaundryDeviceStatus {
        if (status != LaundryDeviceStatus.RUNNING) return status
        val finishAt = expectedFinishAtMillis ?: return status
        return if (finishAt <= nowMillis) LaundryDeviceStatus.IDLE else LaundryDeviceStatus.RUNNING
    }

    fun isRunningAt(nowMillis: Long): Boolean = effectiveStatusAt(nowMillis) == LaundryDeviceStatus.RUNNING
}

@Serializable
data class LaundryMode(
    val id: String,
    val name: String,
    val durationMinutes: Int,
    val priceCents: Int = 0,
    val originalPriceCents: Int = priceCents,
    val activityId: String = "",
    val isVariableDry: Boolean = false,
    val minDryMinutes: Int = durationMinutes,
    val maxDryMinutes: Int = durationMinutes,
    val stepMinutes: Int = 10,
    val unitPriceCents: Int = 0,
    val isFold: Boolean = false,
    val isCleanSelf: Boolean = false,
    val description: String = "",
) {
    fun priceForDryMinutes(minutes: Int): Int {
        if (!isVariableDry) return priceCents
        val step = stepMinutes.coerceAtLeast(1)
        return if (unitPriceCents > 0) {
            ((minutes.coerceIn(minDryMinutes, maxDryMinutes) / step) * unitPriceCents).coerceAtLeast(0)
        } else if (durationMinutes > 0 && priceCents > 0) {
            (priceCents * minutes / durationMinutes).coerceAtLeast(0)
        } else {
            priceCents
        }
    }

    fun formatPrice(customMinutes: Int? = null): String {
        val cents = if (customMinutes != null) priceForDryMinutes(customMinutes) else priceCents
        return formatCents(cents)
    }
}

data class LaundryDeviceContent(
    val deviceId: String,
    val deviceName: String,
    val deviceType: LaundryDeviceType,
    val reservation: Int,
    val modes: List<LaundryMode>,
    val cleanSelfModes: List<LaundryMode>,
    val verificationCodeStatus: Int = 0,
    val needButton: Boolean = false,
    val location: String = "",
) {
    val requiresPreOrderVerifyCode: Boolean get() = verificationCodeStatus == 1 || verificationCodeStatus == 3
}

data class LaundryQrResolveInfo(
    val deviceId: String,
    val deviceType: LaundryDeviceType,
    val deviceMacAddress: String = "",
    val changeSchool: Boolean = false,
    val appId: String = "",
    val url: String = "",
)

@Serializable
data class LaundryOrder(
    val orderId: String,
    val orderNo: String,
    val status: LaundryOrderStatus,
    val serviceProviderName: String = "智慧笑联",
    val deviceId: String,
    val deviceCode: String,
    val deviceInfo: String,
    val deviceType: LaundryDeviceType,
    val phoneMasked: String = "",
    val modeName: String,
    val durationMinutes: Int,
    val createdAtMillis: Long,
    val paidAtMillis: Long? = null,
    val expectedFinishAtMillis: Long? = null,
    val finishedAtMillis: Long? = null,
    val originalPriceCents: Int = 0,
    val couponDiscountCents: Int = 0,
    val memberDiscountCents: Int = 0,
    val coinDiscountCents: Int = 0,
    val actualPayCents: Int = 0,
    val pendingAmountCents: Int = 0,
    val paymentMethod: String = "",
    val reminderEnabled: Boolean = true,
    val preReminderSent: Boolean = false,
    val finishReminderSent: Boolean = false,
) {
    fun remainingSecondsAt(nowMillis: Long): Int? {
        if (status != LaundryOrderStatus.RUNNING) return null
        val finishAt = expectedFinishAtMillis ?: return null
        return ((finishAt - nowMillis) / 1000L).toInt().coerceAtLeast(0)
    }

    fun isRunningAt(nowMillis: Long): Boolean {
        if (status != LaundryOrderStatus.RUNNING) return false
        val finishAt = expectedFinishAtMillis ?: return true
        return finishAt > nowMillis
    }
}

data class LaundryPaymentChannel(
    val channel: Int,
    val channelName: String,
    val status: Int,
    val jumpType: Int,
) {
    val isAlipayAppSupported: Boolean get() = channel == 1 && status == 1 && jumpType == 0
    val isWeChat: Boolean get() = channel == 2
}

data class LaundryAlipayPrepared(
    val orderId: String,
    val fundsId: String,
    val amountFen: Int,
    val reqArgs: String,
)

data class LaundryCombinedOrderDetail(
    val order: LaundryOrder,
    val platformStatus: LaundryOrderStatus,
    val deviceStatus: LaundryOrderStatus?,
    val remainingSeconds: Int = 0,
    val needButton: Boolean = false,
    val verificationCodeStatus: Int = 0,
    val cleanSelfPhase: Int = 0,
    val selfCleaningStatus: Int = 0,
) {
    /** 启动前必须核对两侧订单状态一致且为 1（已支付）。 */
    val bothSidesPaid: Boolean
        get() = platformStatus == LaundryOrderStatus.PAID && deviceStatus == LaundryOrderStatus.PAID

    /** 是否处于桶自洁进行中（等待结束后再单独确认正式洗护启动）。 */
    val isSelfCleaningInProgress: Boolean
        get() = selfCleaningStatus == 1 || cleanSelfPhase == 1

    /** 是否需要付款后下发设备验证码并本地比对。 */
    val requiresPostPayVerifyCode: Boolean
        get() = verificationCodeStatus == 1 || verificationCodeStatus == 2

    val payableAmountFen: Int
        get() = order.pendingAmountCents.takeIf { it > 0 } ?: order.actualPayCents.coerceAtLeast(0)
}

@Serializable
data class LaundryReminderPrefs(
    val enabled: Boolean = true,
    val preNotifyMinutes: Int = 3,
    val notifyOnFinish: Boolean = true,
)

fun formatCents(cents: Int): String = formatCents(cents.toLong())

fun formatCents(cents: Long): String {
    val safe = cents.coerceAtLeast(0L)
    val yuan = safe / 100L
    val fen = safe % 100L
    return "¥$yuan.%02d".format(fen)
}

fun formatRemainingDuration(remainingSeconds: Int): String {
    val clamped = remainingSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return when {
        clamped == 0 -> "即将完成"
        minutes >= 60 -> "${minutes / 60}小时${minutes % 60}分"
        minutes > 0 -> "${minutes}分%02d秒".format(seconds)
        else -> "${seconds}秒"
    }
}
