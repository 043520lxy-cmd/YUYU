package com.fengkao.timetable.ui.scan

import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.CaptureManager
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.ScanOptions
import com.journeyapps.barcodescanner.camera.CenterCropStrategy

internal const val DEFAULT_QR_SCAN_PROMPT = "将二维码放入框内，即可自动扫描"

internal fun resolveQrScanPrompt(raw: String?): String =
    raw?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_QR_SCAN_PROMPT

/**
 * 统一构造竖屏二维码扫描参数，供饮水、洗澡、洗衣等所有「扫一扫」入口复用。
 *
 * - 使用 [QrScanActivity] 替代 ZXing 默认的横屏 `CaptureActivity`；
 * - 关闭 `orientationLocked` 以避免 `CaptureManager.lockOrientation()` 在方形/折叠屏上回退到横屏，
 *   竖屏方向由 Manifest 中 `android:screenOrientation="portrait"` 统一保障。
 */
fun createQrScanOptions(prompt: String = DEFAULT_QR_SCAN_PROMPT): ScanOptions =
    ScanOptions()
        .setCaptureActivity(QrScanActivity::class.java)
        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt(prompt)
        .setBeepEnabled(false)
        .setOrientationLocked(false)

/**
 * 余屿统一竖屏二维码扫描页。
 *
 * 修复 ZXing 默认 `CaptureActivity` 的两个体验缺陷：
 * 1. Manifest 固定 `sensorLandscape` 导致启动扫一扫时强制横屏；
 * 2. 默认 `ViewfinderView` 在取景框中央绘制闪烁红线，且旧版全屏主题与现代系统手势栏冲突。
 */
class QrScanActivity : ComponentActivity() {

    private lateinit var capture: CaptureManager
    private lateinit var barcodeScannerView: DecoratedBarcodeView
    private var hasFlash: Boolean = false
    private var torchEnabled by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )

        val prompt = resolveQrScanPrompt(intent?.getStringExtra(Intents.Scan.PROMPT_MESSAGE))
        hasFlash = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)

        barcodeScannerView = DecoratedBarcodeView(this).apply {
            barcodeView.isUseTextureView = true
            barcodeView.previewScalingStrategy = CenterCropStrategy()
            // 彻底隐藏 ZXing 默认 ViewfinderView（移除中央闪烁红线与旧版遮罩）和未适配手势栏的底部提示
            viewFinder.setLaserVisibility(false)
            viewFinder.visibility = View.GONE
            statusView?.visibility = View.GONE
            setTorchListener(object : DecoratedBarcodeView.TorchListener {
                override fun onTorchOn() {
                    torchEnabled = true
                }

                override fun onTorchOff() {
                    torchEnabled = false
                }
            })
        }

        val overlayView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                QrScanOverlay(
                    prompt = prompt,
                    hasFlash = hasFlash,
                    torchEnabled = torchEnabled,
                    onBack = ::finish,
                    onToggleTorch = {
                        if (torchEnabled) barcodeScannerView.setTorchOff()
                        else barcodeScannerView.setTorchOn()
                    },
                )
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(AndroidColor.BLACK)
            addView(
                barcodeScannerView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                overlayView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        setContentView(root)

        capture = CaptureManager(this, barcodeScannerView)
        capture.initializeFromIntent(intent, savedInstanceState)
        capture.decode()
    }

    override fun onResume() {
        super.onResume()
        capture.onResume()
    }

    override fun onPause() {
        if (torchEnabled) {
            barcodeScannerView.setTorchOff()
        }
        super.onPause()
        capture.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        capture.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        capture.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        capture.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!hasFlash && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            return super.onKeyDown(keyCode, event)
        }
        return barcodeScannerView.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun QrScanOverlay(
    prompt: String,
    hasFlash: Boolean,
    torchEnabled: Boolean,
    onBack: () -> Unit,
    onToggleTorch: () -> Unit,
) {
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val topBarBottom = statusBarTop + 64.dp
        val bottomReserved = navBarBottom + if (hasFlash) 172.dp else 96.dp
        val availableHeight = (maxHeight - topBarBottom - bottomReserved).coerceAtLeast(160.dp)
        val frameSize = minOf(maxWidth * 0.68f, availableHeight, 268.dp).coerceAtLeast(150.dp)
        val frameTop = topBarBottom + ((availableHeight - frameSize) * 0.48f).coerceAtLeast(12.dp)

        // 半透明遮罩 + 圆角透明取景镂空 + 四角纯白引导折角（无中央红线）
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            val boxPx = frameSize.toPx()
            val left = (size.width - boxPx) / 2f
            val top = frameTop.toPx()
            val right = left + boxPx
            val bottom = top + boxPx
            val cornerPx = 22.dp.toPx()
            val armPx = 30.dp.toPx()

            drawRect(color = Color.Black.copy(alpha = 0.48f))

            drawRoundRect(
                color = Color.Transparent,
                topLeft = Offset(left, top),
                size = Size(boxPx, boxPx),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                blendMode = BlendMode.Clear,
            )

            // 细微边框勾勒取景框边界
            drawRoundRect(
                color = Color.White.copy(alpha = 0.24f),
                topLeft = Offset(left, top),
                size = Size(boxPx, boxPx),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = 1.dp.toPx()),
            )

            // 四角圆润白色折角
            val bracketStroke = Stroke(
                width = 3.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            val cornerDiameter = cornerPx * 2f

            val topLeftCorner = Path().apply {
                moveTo(left, top + armPx)
                lineTo(left, top + cornerPx)
                arcTo(
                    rect = Rect(left, top, left + cornerDiameter, top + cornerDiameter),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                lineTo(left + armPx, top)
            }
            val topRightCorner = Path().apply {
                moveTo(right - armPx, top)
                lineTo(right - cornerPx, top)
                arcTo(
                    rect = Rect(right - cornerDiameter, top, right, top + cornerDiameter),
                    startAngleDegrees = 270f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                lineTo(right, top + armPx)
            }
            val bottomRightCorner = Path().apply {
                moveTo(right, bottom - armPx)
                lineTo(right, bottom - cornerPx)
                arcTo(
                    rect = Rect(right - cornerDiameter, bottom - cornerDiameter, right, bottom),
                    startAngleDegrees = 0f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                lineTo(right - armPx, bottom)
            }
            val bottomLeftCorner = Path().apply {
                moveTo(left + armPx, bottom)
                lineTo(left + cornerPx, bottom)
                arcTo(
                    rect = Rect(left, bottom - cornerDiameter, left + cornerDiameter, bottom),
                    startAngleDegrees = 90f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                lineTo(left, bottom - armPx)
            }

            drawPath(topLeftCorner, color = Color.White, style = bracketStroke)
            drawPath(topRightCorner, color = Color.White, style = bracketStroke)
            drawPath(bottomRightCorner, color = Color.White, style = bracketStroke)
            drawPath(bottomLeftCorner, color = Color.White, style = bracketStroke)
        }

        // 顶部返回栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.36f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(
                text = "扫一扫",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Spacer(Modifier.size(40.dp))
        }

        // 取景框下方提示文案与手电筒开关
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = frameTop + frameSize + 24.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = prompt,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )

            if (hasFlash) {
                Spacer(Modifier.height(28.dp))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onToggleTorch)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(
                                if (torchEnabled) Color.White
                                else Color.White.copy(alpha = 0.16f),
                            )
                            .border(
                                width = 1.dp,
                                color = if (torchEnabled) Color.White else Color.White.copy(alpha = 0.28f),
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                            contentDescription = if (torchEnabled) "关闭手电筒" else "打开手电筒",
                            tint = if (torchEnabled) Color(0xFF1D1D1F) else Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = if (torchEnabled) "轻触关闭" else "轻触照亮",
                        color = Color.White.copy(alpha = if (torchEnabled) 1f else 0.80f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
