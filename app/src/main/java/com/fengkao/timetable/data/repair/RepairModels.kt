package com.fengkao.timetable.data.repair

/**
 * 新余学院物业报修（湘诚小智）固定配置与指引常量。
 */
object RepairPortalConfig {
    const val OFFICIAL_ACCOUNT_NAME = "湘诚小智"
    const val PROPERTY_BRAND_NAME = "湘诚现代"
    const val PROPERTY_UNIT_NAME = "新余学院"
    const val FIXED_OWNER_NAME = "新余学院"
    const val FIXED_OWNER_PHONE = "13888888888"
    const val SERVICE_HOTLINE = "400-007-3100"
    const val WECHAT_PACKAGE = "com.tencent.mm"
}

/** 报修引导步骤卡片数据 */
data class RepairGuideStep(
    val number: Int,
    val title: String,
    val description: String,
    val badge: String? = null,
    val showFixedOwnerCopy: Boolean = false,
)

/** 固定 5 步校园报修真实界面漫画指引 */
val RepairGuideSteps: List<RepairGuideStep> = listOf(
    RepairGuideStep(
        number = 1,
        title = "微信粘贴搜索「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」",
        description = "点击下方「我要报修」自动复制公众号名并打开微信，在微信顶部粘贴搜索「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」，点击服务号下方的「物业服务」。",
    ),
    RepairGuideStep(
        number = 2,
        title = "选择项目「${RepairPortalConfig.PROPERTY_UNIT_NAME}」",
        description = "在项目列表中搜索或直接点击「${RepairPortalConfig.PROPERTY_UNIT_NAME}」。",
    ),
    RepairGuideStep(
        number = 3,
        title = "点击「物业服务」并注册登录",
        description = "进入「物业基础服务」页点击第一个「物业服务」图标，首次进入需点击「立即注册」或使用本人手机号验证码登录。",
    ),
    RepairGuideStep(
        number = 4,
        title = "填写「申请认证」房屋信息",
        description = "选择需认证的楼栋房号，预留业主信息按下方固定值填写，再填写真实姓名和手机号提交（仅首次需要，后续免填）。",
        badge = "仅首次需要",
        showFixedOwnerCopy = true,
    ),
    RepairGuideStep(
        number = 5,
        title = "选择维修类型并拍照提交",
        description = "认证通过后选择对应的维修类型，写明具体位置与故障问题并拍照上传，点击提交即可等待物业师傅上门。",
    ),
)
