package com.fengkao.timetable.ui.feedback

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fengkao.timetable.BuildConfig
import com.fengkao.timetable.data.feedback.FeedbackReceipt
import com.fengkao.timetable.data.feedback.FeedbackType
import com.fengkao.timetable.data.feedback.FeedbackValidator
import com.fengkao.timetable.data.feedback.StagedFeedbackImage
import com.fengkao.timetable.data.update.ApkDownloadNotifier
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun FeedbackPageContent(
    onBack: () -> Unit,
    feedbackModel: FeedbackViewModel = viewModel(),
) {
    val state by feedbackModel.state.collectAsStateWithLifecycle()
    val receipt = state.receipt
    if (receipt != null) {
        FeedbackReceiptSection(
            receipt = receipt,
            onBack = onBack,
            onSubmitAnother = feedbackModel::startAnotherFeedback,
        )
        return
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(FeedbackValidator.MAX_ATTACHMENTS),
    ) { uris ->
        if (uris.isNotEmpty()) {
            feedbackModel.addImages(uris)
        }
    }

    // 1. 反馈类型
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("反馈类型", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FeedbackType.entries.forEach { item ->
                val selected = state.type == item
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) BrandGreenSoft else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) BrandGreen else Hairline,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable(enabled = !state.submitting) { feedbackModel.setType(item) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        item.label,
                        color = if (selected) BrandGreen else InkMid,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }

    // 2. 反馈正文
    val cpCount = state.contentCodePoints
    val overLimit = cpCount > FeedbackValidator.MAX_CONTENT_CODE_POINTS
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("问题描述或建议", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "$cpCount / ${FeedbackValidator.MAX_CONTENT_CODE_POINTS}",
                color = if (overLimit) MaterialTheme.colorScheme.error else InkGray,
                fontSize = 12.sp,
            )
        }
        OutlinedTextField(
            value = state.content,
            onValueChange = feedbackModel::setContent,
            enabled = !state.submitting,
            isError = overLimit,
            minLines = 5,
            maxLines = 10,
            placeholder = {
                Text(
                    "请尽量说明遇到的页面、操作步骤或希望新增的功能…",
                    color = InkGray,
                    fontSize = 13.sp,
                )
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        )
    }

    // 3. 图片附件（0–5 张）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("相关截图（选填）", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "${state.attachments.size}/${FeedbackValidator.MAX_ATTACHMENTS} · ${ApkDownloadNotifier.formatBytes(state.totalAttachmentsBytes)}",
                color = InkGray,
                fontSize = 12.sp,
            )
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(state.attachments, key = { it.id }) { img ->
                StagedImageThumbnail(
                    image = img,
                    enabled = !state.submitting,
                    onRemove = { feedbackModel.removeImage(img.id) },
                )
            }
            if (state.attachments.size < FeedbackValidator.MAX_ATTACHMENTS) {
                item(key = "add_image_tile") {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(BrandGreenSoft.copy(alpha = 0.6f))
                            .border(1.dp, Hairline, RoundedCornerShape(14.dp))
                            .clickable(enabled = !state.submitting && !state.stagingImages) {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.stagingImages) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = BrandGreen)
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = "添加图片",
                                    tint = BrandGreen,
                                    modifier = Modifier.size(24.dp),
                                )
                                Text("添加图片", color = BrandGreen, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
        Text(
            "最多 5 张，支持 JPEG / PNG / WebP，单张 ≤ 5 MiB（大图与 HEIC 会在选图时自动优化）。",
            color = InkGray,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
    }

    // 4. 联系方式（选填）
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("联系方式（选填）", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = state.contact,
            onValueChange = feedbackModel::setContact,
            enabled = !state.submitting,
            singleLine = true,
            placeholder = {
                Text("QQ / 微信 / 邮箱或手机号（最多 100 字）", color = InkGray, fontSize = 13.sp)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        )
    }

    // 5. 排障信息隐私授权开关
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !state.submitting) {
                    feedbackModel.setIncludeDiagnostics(!state.includeDiagnostics)
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.PhoneAndroid, null, tint = BrandGreen, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text("附带设备排障信息", color = InkDark, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("帮助定位特定机型与系统的兼容问题", color = InkGray, fontSize = 12.sp)
            }
            Switch(
                checked = state.includeDiagnostics,
                onCheckedChange = feedbackModel::setIncludeDiagnostics,
                enabled = !state.submitting,
                colors = SwitchDefaults.colors(checkedTrackColor = BrandGreen),
            )
        }
        Text(
            if (state.includeDiagnostics) {
                "将附带：${state.deviceModelPreview} · ${state.androidVersionPreview} · 应用版本 ${BuildConfig.VERSION_NAME} · 匿名安装标识（绝不收集 IMEI、位置或通讯录）"
            } else {
                "已关闭：仅附带应用版本 ${BuildConfig.VERSION_NAME}，不上传机型、系统版本与安装标识"
            },
            color = InkGray,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
    }

    state.infoMessage?.let { msg ->
        Text(
            msg,
            color = BrandGreen,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
    state.errorMessage?.let { err ->
        Text(
            err,
            color = MaterialTheme.colorScheme.error,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }

    Button(
        onClick = feedbackModel::submit,
        enabled = !state.submitting && !state.stagingImages && cpCount in 1..FeedbackValidator.MAX_CONTENT_CODE_POINTS,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
    ) {
        if (state.submitting) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.size(10.dp))
            Text("正在提交…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Text(
                if (state.canRetryFrozen) "重试提交" else "提交反馈",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun StagedImageThumbnail(
    image: StagedFeedbackImage,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = image.file.absolutePath) {
        value = withContext(Dispatchers.IO) { decodeThumbnail(image.file, 240) }
    }
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(BrandGreenSoft),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = "已选截图",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(enabled = enabled, onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "移除图片",
                tint = Color.White,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            ApkDownloadNotifier.formatBytes(image.sizeBytes),
            color = Color.White,
            fontSize = 9.sp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun FeedbackReceiptSection(
    receipt: FeedbackReceipt,
    onBack: () -> Unit,
    onSubmitAnother: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardWhite)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = BrandGreen,
            modifier = Modifier.size(56.dp),
        )
        Text("已收到反馈", color = InkDark, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "感谢你的反馈与建议，我们会尽快查看并持续优化体验。",
            color = InkMid,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BrandGreenSoft)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("反馈回执编号", color = InkGray, fontSize = 11.sp)
                    Text(
                        receipt.receiptNo,
                        color = InkDark,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardWhite)
                        .clickable {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("反馈回执编号", receipt.receiptNo))
                            copied = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, null, tint = BrandGreen, modifier = Modifier.size(14.dp))
                    Text(if (copied) "已复制" else "复制", color = BrandGreen, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            if (receipt.submittedAt.isNotBlank()) {
                Text(
                    "提交时间：${formatSubmittedAt(receipt.submittedAt)}",
                    color = InkGray,
                    fontSize = 11.sp,
                )
            }
        }

        Text(
            "回执编号仅作为本次提交记录，不作为账号或登录凭据。",
            color = InkGray,
            fontSize = 11.sp,
        )

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
        ) {
            Text("完成并返回", fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onSubmitAnother,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text("继续提交新反馈", color = BrandGreen, fontWeight = FontWeight.Medium)
        }
    }
}

private fun decodeThumbnail(file: File, targetPx: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while ((bounds.outWidth / sample) > targetPx * 2 && (bounds.outHeight / sample) > targetPx * 2) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
}.getOrNull()

private fun formatSubmittedAt(iso: String): String = runCatching {
    Instant.parse(iso)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.CHINA))
}.getOrDefault(iso)
