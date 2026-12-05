package com.fengkao.timetable.ui.electricity

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.R
import com.fengkao.timetable.data.electricity.ElectricityGuideStep
import com.fengkao.timetable.data.electricity.ElectricityGuideSteps
import com.fengkao.timetable.data.electricity.ElectricityPortalConfig
import com.fengkao.timetable.data.electricity.OfflineWindowStatus
import com.fengkao.timetable.data.electricity.resolveOfflineWindowStatus
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch
import java.util.Calendar

private val ComicCardShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val ActionButtonShape = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)
private val PillShape = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)

/**
 * 新余学院宿舍电费充值引导页（沿用物业报修极简漫画指引 + 跳转微信模式）：
 * - 6 步含真实界面内容的极简线条漫画引导图，对应微信小程序「校园e码通」
 * - 底部附学生事务中心二楼线下窗口实时营业状态，并可一键跳转到校园地图定位
 * - 底部常驻「去充宿舍电费」按钮：一键复制小程序名「校园e码通」并跳转微信粘贴搜索
 */
@Composable
fun ElectricityScreen(
    onBack: () -> Unit,
    onOpenCampusMap: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val offlineStatus = remember {
        val now = Calendar.getInstance()
        val minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        resolveOfflineWindowStatus(minuteOfDay)
    }

    BackHandler(onBack = onBack)

    fun showTip(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun onStartRecharge() {
        when (ElectricityLauncher.openWeChatForMiniProgram(context)) {
            ElectricityWeChatLaunchResult.OPENED ->
                showTip("已复制「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」，请在微信顶部粘贴搜索进入小程序")
            ElectricityWeChatLaunchResult.NOT_INSTALLED ->
                showTip("未检测到微信，已复制小程序名「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」")
            ElectricityWeChatLaunchResult.FAILED ->
                showTip("打开微信失败，已复制「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 极简顶栏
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
                        modifier = Modifier.size(24.dp),
                        tint = InkDark,
                    )
                }
                Text(
                    text = "充电费",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    modifier = Modifier.weight(1f),
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 4.dp,
                    bottom = 206.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(ElectricityGuideSteps, key = { it.number }) { step ->
                    ElectricityGuideStepCard(
                        step = step,
                        illustrationRes = illustrationForStep(step.number),
                    )
                }

                item(key = "offline_window_card") {
                    OfflineRechargeCard(
                        status = offlineStatus,
                        onOpenCampusMap = {
                            onOpenCampusMap(ElectricityPortalConfig.OFFLINE_LOCATION_NAME)
                        },
                    )
                }
            }
        }

        // 底部常驻「去充宿舍电费」按钮（一键复制小程序名并跳转微信粘贴搜索）
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, SageBg.copy(alpha = 0.94f), SageBg),
                    )
                )
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 86.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = ::onStartRecharge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = ActionButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ServiceTone.Amber.glyph,
                    contentColor = if (IsDark) ServiceTone.Amber.container else Color.White,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Launch,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "去充宿舍电费",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "点击自动复制「${ElectricityPortalConfig.MINI_PROGRAM_NAME}」并跳转微信粘贴搜索",
                fontSize = 11.sp,
                color = InkGray,
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 168.dp),
        )
    }
}

@Composable
private fun ElectricityGuideStepCard(
    step: ElectricityGuideStep,
    @DrawableRes illustrationRes: Int,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ComicCardShape)
            .background(CardWhite),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            Image(
                painter = painterResource(id = illustrationRes),
                contentDescription = "第 ${step.number} 步：${step.title}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(PillShape)
                    .background(ServiceTone.Amber.container)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "STEP 0${step.number}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = ServiceTone.Amber.glyph,
                    letterSpacing = 0.5.sp,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = step.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                step.badge?.let { badge ->
                    Box(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(ServiceTone.Amber.container)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = badge,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ServiceTone.Amber.glyph,
                        )
                    }
                }
            }

            Text(
                text = step.description,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = InkMid,
            )

            if (step.ruleHints.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    step.ruleHints.forEach { hint ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(PillShape)
                                .background(ServiceTone.Amber.container)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = hint,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ServiceTone.Amber.glyph,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineRechargeCard(
    status: OfflineWindowStatus,
    onOpenCampusMap: () -> Unit,
) {
    val statusTone = if (status.isOpen) ServiceTone.Green else ServiceTone.Amber
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ComicCardShape)
            .background(CardWhite)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "线下充值窗口",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Box(
                modifier = Modifier
                    .clip(PillShape)
                    .background(statusTone.container)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = status.statusBadge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusTone.glyph,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = ElectricityPortalConfig.OFFLINE_WINDOW_TITLE,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = InkGray,
                )
                Text(
                    text = ElectricityPortalConfig.OFFLINE_HOURS_SUMMARY,
                    fontSize = 12.sp,
                    color = InkMid,
                )
            }
            Text(
                text = "${status.detailText} · ${ElectricityPortalConfig.OFFLINE_REQUIREMENT}",
                fontSize = 12.sp,
                color = InkGray,
            )
        }

        Row(
            modifier = Modifier
                .clip(PillShape)
                .background(ServiceTone.Green.container)
                .clickable(onClick = onOpenCampusMap)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Place,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = ServiceTone.Green.glyph,
            )
            Text(
                text = "在校园地图查看「${ElectricityPortalConfig.OFFLINE_LOCATION_NAME}」",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ServiceTone.Green.glyph,
            )
        }
    }
}

@DrawableRes
private fun illustrationForStep(stepNumber: Int): Int = when (stepNumber) {
    1 -> R.drawable.electricity_guide_step_1
    2 -> R.drawable.electricity_guide_step_2
    3 -> R.drawable.electricity_guide_step_3
    4 -> R.drawable.electricity_guide_step_4
    5 -> R.drawable.electricity_guide_step_5
    else -> R.drawable.electricity_guide_step_6
}
