package com.fengkao.timetable.ui.repair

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
import androidx.compose.material.icons.outlined.ContentCopy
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
import com.fengkao.timetable.data.repair.RepairGuideStep
import com.fengkao.timetable.data.repair.RepairGuideSteps
import com.fengkao.timetable.data.repair.RepairPortalConfig
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.theme.appBackground
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

private val ComicCardShape = RoundedRectangle(20.dp, RoundedCornerStyle.Continuous)
private val ActionButtonShape = RoundedRectangle(16.dp, RoundedCornerStyle.Continuous)
private val PillShape = RoundedRectangle(10.dp, RoundedCornerStyle.Continuous)

/**
 * 新余学院物业报修极简引导页：
 * - 5 步含真实界面内容的极简线条漫画引导图
 * - 第 4 步附固定业主信息一键复制胶囊
 * - 底部常驻「我要报修」按钮：一键复制公众号名「湘诚小智」并跳转微信粘贴搜索
 */
@Composable
fun RepairScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onBack)

    fun showTip(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun copyField(label: String, text: String) {
        if (RepairLauncher.copyText(context, label, text)) {
            showTip("已复制$label：$text")
        }
    }

    fun onStartRepair() {
        when (RepairLauncher.openWeChatForOfficialAccount(context)) {
            WeChatLaunchResult.OPENED ->
                showTip("已复制「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」，请在微信顶部粘贴搜索")
            WeChatLaunchResult.NOT_INSTALLED ->
                showTip("未检测到微信，已复制公众号名「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」")
            WeChatLaunchResult.FAILED ->
                showTip("打开微信失败，已复制「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」")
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
                    text = "物业报修",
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
                items(RepairGuideSteps, key = { it.number }) { step ->
                    ComicGuideStepCard(
                        step = step,
                        illustrationRes = illustrationForStep(step.number),
                        onCopyOwnerName = { copyField("业主姓名", RepairPortalConfig.FIXED_OWNER_NAME) },
                        onCopyOwnerPhone = { copyField("业主手机号", RepairPortalConfig.FIXED_OWNER_PHONE) },
                    )
                }

                item(key = "hotline_footer") {
                    Text(
                        text = "紧急报修可致电${RepairPortalConfig.PROPERTY_BRAND_NAME}物业热线 ${RepairPortalConfig.SERVICE_HOTLINE}",
                        fontSize = 12.sp,
                        color = InkGray,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!RepairLauncher.dialHotline(context)) {
                                    copyField("物业热线", RepairPortalConfig.SERVICE_HOTLINE)
                                }
                            }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }

        // 底部常驻「我要报修」按钮（仅复制公众号名并打开微信，极简零干扰）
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
                onClick = ::onStartRepair,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = ActionButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ServiceTone.Indigo.glyph,
                    contentColor = Color.White,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Launch,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "我要报修",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "点击自动复制「${RepairPortalConfig.OFFICIAL_ACCOUNT_NAME}」并跳转微信粘贴搜索",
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
private fun ComicGuideStepCard(
    step: RepairGuideStep,
    @DrawableRes illustrationRes: Int,
    onCopyOwnerName: () -> Unit,
    onCopyOwnerPhone: () -> Unit,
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
                    .background(ServiceTone.Indigo.container)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "STEP 0${step.number}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = ServiceTone.Indigo.glyph,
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

            if (step.showFixedOwnerCopy) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InlineCopyPill(
                        label = "业主：${RepairPortalConfig.FIXED_OWNER_NAME}",
                        onClick = onCopyOwnerName,
                        modifier = Modifier.weight(1f),
                    )
                    InlineCopyPill(
                        label = RepairPortalConfig.FIXED_OWNER_PHONE,
                        onClick = onCopyOwnerPhone,
                        modifier = Modifier.weight(1.15f),
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineCopyPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(ServiceTone.Amber.container)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = ServiceTone.Amber.glyph,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = "复制",
            modifier = Modifier.size(14.dp),
            tint = ServiceTone.Amber.glyph,
        )
    }
}

@DrawableRes
private fun illustrationForStep(stepNumber: Int): Int = when (stepNumber) {
    1 -> R.drawable.repair_guide_step_1
    2 -> R.drawable.repair_guide_step_2
    3 -> R.drawable.repair_guide_step_3
    4 -> R.drawable.repair_guide_step_4
    else -> R.drawable.repair_guide_step_5
}
