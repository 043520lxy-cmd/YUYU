package com.fengkao.timetable.data.electricity

/**
 * 新余学院宿舍电费充值（微信小程序「校园e码通」+ 线下窗口）固定配置与指引常量。
 */
object ElectricityPortalConfig {
    const val MINI_PROGRAM_NAME = "校园e码通"
    const val SCHOOL_NAME = "新余学院"
    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val OFFLINE_LOCATION_NAME = "学生事务中心"
    const val OFFLINE_WINDOW_TITLE = "学生事务中心二楼「学生公寓用电充值」窗口"
    const val OFFLINE_REQUIREMENT = "报身份证和房号即可"
    const val OFFLINE_HOURS_SUMMARY = "早 9:00–13:00 · 午 15:00–18:00 · 晚 18:30–21:00"
}

/** 线下充值窗口营业时段（分钟表示，0..1439） */
data class OfflineServiceSlot(
    val label: String,
    val startMinute: Int,
    val endMinute: Int,
) {
    fun formatRange(): String = "${formatMinute(startMinute)}–${formatMinute(endMinute)}"

    private fun formatMinute(totalMinutes: Int): String {
        val h = (totalMinutes / 60).coerceIn(0, 23)
        val m = (totalMinutes % 60).coerceIn(0, 59)
        return "%02d:%02d".format(h, m)
    }
}

/** 线下窗口营业时段：早 9:00-13:00、午 15:00-18:00、晚 18:30-21:00 */
val OfflineRechargeSlots: List<OfflineServiceSlot> = listOf(
    OfflineServiceSlot(label = "上午", startMinute = 9 * 60, endMinute = 13 * 60),
    OfflineServiceSlot(label = "下午", startMinute = 15 * 60, endMinute = 18 * 60),
    OfflineServiceSlot(label = "晚间", startMinute = 18 * 60 + 30, endMinute = 21 * 60),
)

/** 线下充值窗口当前开放状态 */
data class OfflineWindowStatus(
    val isOpen: Boolean,
    val statusBadge: String,
    val detailText: String,
)

/** 根据当天分钟数（0..1439）计算线下窗口实时开放状态 */
fun resolveOfflineWindowStatus(minuteOfDay: Int): OfflineWindowStatus {
    val safeMinute = minuteOfDay.coerceIn(0, 24 * 60 - 1)
    val current = OfflineRechargeSlots.firstOrNull {
        safeMinute >= it.startMinute && safeMinute < it.endMinute
    }
    if (current != null) {
        return OfflineWindowStatus(
            isOpen = true,
            statusBadge = "营业中",
            detailText = "当前${current.label}时段 ${current.formatRange()}",
        )
    }
    val next = OfflineRechargeSlots.firstOrNull { safeMinute < it.startMinute }
    return if (next != null) {
        val startText = "%02d:%02d".format(next.startMinute / 60, next.startMinute % 60)
        OfflineWindowStatus(
            isOpen = false,
            statusBadge = "休息中",
            detailText = "下一时段 ${next.label} $startText 开放",
        )
    } else {
        OfflineWindowStatus(
            isOpen = false,
            statusBadge = "已打烊",
            detailText = "明日 09:00 恢复办理",
        )
    }
}

/** 充电费引导步骤卡片数据 */
data class ElectricityGuideStep(
    val number: Int,
    val title: String,
    val description: String,
    val badge: String? = null,
    val ruleHints: List<String> = emptyList(),
)

/** 固定 6 步宿舍电费充值真实界面漫画指引（对应新余学院「校园e码通」微信小程序） */
val ElectricityGuideSteps: List<ElectricityGuideStep> = listOf(
    ElectricityGuideStep(
        number = 1,
        title = "微信粘贴搜索「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」",
        description = "点击下方「去充宿舍电费」自动复制小程序名并打开微信，在微信顶部搜索栏粘贴搜索「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」，点击中国建设银行「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」小程序进入。",
    ),
    ElectricityGuideStep(
        number = 2,
        title = "选择学校「${ElectricityPortalConfig.SCHOOL_NAME}」",
        description = "进入小程序后在学校列表中直接点击「${ElectricityPortalConfig.SCHOOL_NAME}」（若未置顶可在顶部搜索框搜索），进入身份验证页。",
    ),
    ElectricityGuideStep(
        number = 3,
        title = "输入学工号并勾选协议",
        description = "在「校园e码通身份验证」页按年级输入对应编号，勾选底部协议后点击「验证」（仅首次绑定需要）。",
        badge = "仅首次需要",
        ruleHints = listOf(
            "大一/大二：填学号",
            "大三/大四：身份证号（末尾 X 填 0）",
        ),
    ),
    ElectricityGuideStep(
        number = 4,
        title = "填写姓名与校园卡密码",
        description = "确认学工号后输入本人真实姓名（生僻字可点右侧「输入生僻字」）和校园卡密码，勾选协议并点击「验证」（仅首次绑定需要）。",
        badge = "仅首次需要",
        ruleHints = listOf(
            "初始密码：身份证后六位（末尾 X 填 0）",
        ),
    ),
    ElectricityGuideStep(
        number = 5,
        title = "下滑点击「缴费服务 → 电费」",
        description = "首次使用请先在上方开通电子钱包并绑定「银行卡」，随后向下滑动找到「缴费服务」，点击黄色闪电图标「电费」。",
    ),
    ElectricityGuideStep(
        number = 6,
        title = "核对寝室与余额并「立即缴费」",
        description = "依次选择校区、楼栋、楼层和房间号，确认剩余电量并选择充值金额，核对「电子钱包支付」后点击「立即缴费」即可。",
    ),
)
