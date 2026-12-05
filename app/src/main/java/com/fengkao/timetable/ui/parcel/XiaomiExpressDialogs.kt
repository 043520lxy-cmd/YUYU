package com.fengkao.timetable.ui.parcel

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fengkao.timetable.data.parcel.XiaomiExpressProvider
import com.fengkao.timetable.data.parcel.XiaomiQrLoginTicket
import com.fengkao.timetable.data.parcel.parseCookieHeaderMap
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.water.ServiceTone
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 小米智能助理本机扫码 / 网页登录弹窗：
 * - 100% 本地直连小米官方 Passport，凭据经 Crypto.kt 加密落盘；
 * - 二维码画布强制锁定 `#FFFFFF` 纯白底色，支持双模式（扫码轮询 + 单手机本机网页授权）。
 */
@Composable
fun XiaomiLoginDialog(
    dialogState: XiaomiQrDialogState,
    onRefreshQr: () -> Unit,
    onCompleteWebCookies: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        AdjustResizeDialogEffect()

        val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = if (isImeVisible) 8.dp else 16.dp),
            shape = RoundedRectangle(24.dp, RoundedCornerStyle.Continuous),
            color = CardWhite,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isImeVisible) 14.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 8.dp else 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "绑定小米智能助理",
                        fontSize = if (isImeVisible) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = InkMid, modifier = Modifier.size(20.dp))
                    }
                }

                // 登录方式切换条：扫码登录 vs 本机网页授权（软键盘弹出时临时隐藏释放网页高度）
                if (!isImeVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                            .background(SageBg)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ParcelSegmentTabButton(
                            label = "小米扫码登录",
                            selected = tabIndex == 0,
                            onClick = { tabIndex = 0 },
                            modifier = Modifier.weight(1f),
                            corner = 9.dp,
                            horizontalPadding = 0.dp,
                        )
                        ParcelSegmentTabButton(
                            label = "本机网页登录",
                            selected = tabIndex == 1,
                            onClick = { tabIndex = 1 },
                            modifier = Modifier.weight(1f),
                            corner = 9.dp,
                            horizontalPadding = 0.dp,
                        )
                    }
                }

                if (tabIndex == 0) {
                    XiaomiQrScanPane(
                        dialogState = dialogState,
                        onRefreshQr = onRefreshQr,
                    )
                } else {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                    ) {
                        val webHeight = (maxHeight - 86.dp).coerceIn(220.dp, 400.dp)
                        XiaomiWebAuthPane(
                            webViewHeight = webHeight,
                            onCompleteWebCookies = onCompleteWebCookies,
                        )
                    }
                }

                if (!isImeVisible) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.Security, contentDescription = null, tint = InkGray, modifier = Modifier.size(14.dp))
                        Text(
                            text = "登录令牌仅加密保存在您的手机本地，绝不经过任何第三方服务器。",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = InkGray,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun XiaomiQrScanPane(
    dialogState: XiaomiQrDialogState,
    onRefreshQr: () -> Unit,
) {
    val qrBitmap = remember(dialogState.ticket) {
        dialogState.ticket?.let(::decodeOrGenerateQrBitmap)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(18.dp, RoundedCornerStyle.Continuous))
            .background(PureQrCanvasWhite)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(216.dp)
                .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                .background(PureQrCanvasWhite),
            contentAlignment = Alignment.Center,
        ) {
            when {
                dialogState.loadingQr -> {
                    CircularProgressIndicator(color = BrandGreen, strokeWidth = 2.5.dp)
                }
                qrBitmap != null && !dialogState.expired -> {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "小米账号登录二维码",
                        modifier = Modifier.size(200.dp),
                    )
                }
                else -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCode2,
                            contentDescription = null,
                            tint = Color(0xFF757575),
                            modifier = Modifier.size(40.dp),
                        )
                        OutlinedButton(onClick = onRefreshQr) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = BrandGreen)
                            Spacer(Modifier.width(4.dp))
                            Text("刷新二维码", color = BrandGreen, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        val hintText = dialogState.error ?: dialogState.statusHint
        if (hintText.isNotBlank()) {
            Text(
                text = hintText,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = if (dialogState.error != null) Color(0xFFD64541) else PureQrCanvasInk,
                textAlign = TextAlign.Center,
            )
        }

        if (!dialogState.loadingQr) {
            TextButton(onClick = onRefreshQr) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp), tint = BrandGreen)
                Spacer(Modifier.width(4.dp))
                Text("重新获取二维码", fontSize = 12.sp, color = BrandGreen)
            }
        }
    }
}

internal fun hasValidXiaomiWebSession(rawCookies: String): Boolean {
    if (rawCookies.isBlank()) return false
    val cookieMap = parseCookieHeaderMap(rawCookies)
    val hasToken = !cookieMap["serviceToken"].isNullOrBlank() ||
        !cookieMap["assistant_serviceToken"].isNullOrBlank()
    val hasUserId = !cookieMap["userId"].isNullOrBlank() ||
        !cookieMap["cUserId"].isNullOrBlank()
    return hasToken && hasUserId
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun XiaomiWebAuthPane(
    webViewHeight: Dp,
    onCompleteWebCookies: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var autoCaptured by remember { mutableStateOf(false) }
    var authReady by remember { mutableStateOf(false) }
    var jumpNotice by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    val xiaomiAllowedDomains = remember {
        listOf("xiaomi.com", "mi.com", "miui.com", "xiaomi.net", "xiaomi.cn")
    }

    fun collectXiaomiCookies(flush: Boolean = false): String {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return ""
        if (flush) {
            runCatching { cm.flush() }
        }
        // account.xiaomi.com 在前提供 userId/passToken，api.assistant.miui.com 在后确保智能助理专属 serviceToken 优先覆盖
        val urls = listOf(
            "https://account.xiaomi.com",
            "https://assistant.miui.com",
            "https://api.assistant.miui.com",
        )
        return urls.mapNotNull { cm.getCookie(it)?.takeIf(String::isNotBlank) }.joinToString("; ")
    }

    fun refreshXiaomiAuthState(allowAutoCapture: Boolean) {
        val raw = collectXiaomiCookies(flush = allowAutoCapture)
        val valid = hasValidXiaomiWebSession(raw)
        authReady = valid
        if (valid) {
            jumpNotice = null
            if (allowAutoCapture && !autoCaptured) {
                autoCaptured = true
                onCompleteWebCookies(raw)
            }
        }
    }

    fun switchXiaomiAccount() {
        activeWebView?.let { wv ->
            wv.stopLoading()
            wv.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null)
            wv.clearCache(true)
            wv.clearHistory()
        }
        PlatformSessionCleaner.clearDomainCookies(
            hosts = listOf("account.xiaomi.com", "xiaomi.com", "api.assistant.miui.com", "assistant.miui.com", "miui.com"),
        )
        autoCaptured = false
        authReady = false
        jumpNotice = null
        reloadKey++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshXiaomiAuthState(allowAutoCapture = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(reloadKey) {
        refreshXiaomiAuthState(allowAutoCapture = false)
        while (isActive) {
            delay(700L)
            refreshXiaomiAuthState(allowAutoCapture = false)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "小米官方账号授权（sid=assistant）",
                fontSize = 11.sp,
                color = InkMid,
            )
            TextButton(
                onClick = ::switchXiaomiAccount,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp),
            ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(3.dp))
                Text("切换账号", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandGreen)
            }
        }

        jumpNotice?.let { notice ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedRectangle(10.dp, RoundedCornerStyle.Continuous))
                    .background(ServiceTone.Amber.container)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = ServiceTone.Amber.glyph,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = notice,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = ServiceTone.Amber.glyph,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "重载登录",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ParcelPrimaryInk,
                    modifier = Modifier
                        .clip(RoundedRectangle(6.dp, RoundedCornerStyle.Continuous))
                        .background(CardWhite)
                        .clickable {
                            jumpNotice = null
                            activeWebView?.loadUrl(XiaomiExpressProvider.WEB_SERVICE_LOGIN_URL) ?: run { reloadKey++ }
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }

        val effectiveWebHeight = if (jumpNotice != null) {
            (webViewHeight - 48.dp).coerceAtLeast(180.dp)
        } else {
            webViewHeight
        }

        key(reloadKey) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(effectiveWebHeight)
                    .clip(RoundedRectangle(16.dp, RoundedCornerStyle.Continuous))
                    .background(PureQrCanvasWhite),
            ) {
                val webView = remember {
                    WebView(context).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(android.graphics.Color.WHITE)
                        isVerticalScrollBarEnabled = true
                        setOnTouchListener { v, _ ->
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            false
                        }
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            userAgentString = userAgentString.replace("; wv", "")
                        }
                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val rawUrl = request.url?.toString() ?: return true
                                return when (
                                    val decision = WebLoginNavigationPolicy.decide(
                                        rawUrl = rawUrl,
                                        allowedRootDomains = xiaomiAllowedDomains,
                                        allowedAppSchemes = emptySet(),
                                        allowedAppPackages = emptySet(),
                                        officialAppLabel = "小米账号",
                                        authReady = authReady,
                                        userInitiated = request.hasGesture(),
                                    )
                                ) {
                                    WebLoginNavigationAction.AllowInWebView -> false
                                    is WebLoginNavigationAction.UpgradeToHttps -> {
                                        view.loadUrl(decision.httpsUrl)
                                        true
                                    }
                                    is WebLoginNavigationAction.LaunchOfficialApp -> true
                                    is WebLoginNavigationAction.BlockUnsupportedRedirect -> {
                                        jumpNotice = decision.reason
                                        if (decision.shouldRecoverLoginPage && !authReady) {
                                            view.loadUrl(XiaomiExpressProvider.WEB_SERVICE_LOGIN_URL)
                                        }
                                        true
                                    }
                                    WebLoginNavigationAction.IgnoreSilently -> true
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                refreshXiaomiAuthState(allowAutoCapture = false)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                refreshXiaomiAuthState(allowAutoCapture = true)
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?,
                            ) {
                                // STS 回调签发 serviceToken 后会跳至 api.assistant.miui.com 根路径（可能返回 404），此时应立即捕获令牌
                                if (request?.isForMainFrame == true) {
                                    refreshXiaomiAuthState(allowAutoCapture = true)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true && !authReady) {
                                    jumpNotice = "页面加载异常，请点击右侧重载登录页或切换扫码登录。"
                                }
                            }
                        }
                        activeWebView = this
                        loadUrl(XiaomiExpressProvider.WEB_SERVICE_LOGIN_URL)
                    }
                }

                DisposableEffect(webView) {
                    onDispose {
                        if (activeWebView === webView) activeWebView = null
                        webView.stopLoading()
                        webView.destroy()
                    }
                }

                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Button(
            onClick = { onCompleteWebCookies(collectXiaomiCookies(flush = true)) },
            enabled = authReady,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            shape = RoundedRectangle(12.dp, RoundedCornerStyle.Continuous),
            colors = ButtonDefaults.buttonColors(
                containerColor = BrandGreen,
                contentColor = Color.White,
                disabledContainerColor = ParcelDisabledButtonBg,
                disabledContentColor = InkGray,
            ),
        ) {
            Text(
                text = if (authReady) "已完成登录，保存授权" else "请先在上方完成小米账号登录",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * 绑定新收件手机号弹窗（支持小米智能助理短信验证码校验绑定，或添加已验证收件号）。
 */
@Composable
fun XiaomiBindPhoneDialog(
    busy: Boolean,
    onSendSms: (phone: String, onSent: () -> Unit) -> Unit,
    onConfirmBind: (phone: String, smsCode: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var phone by rememberSaveable { mutableStateOf("") }
    var smsCode by rememberSaveable { mutableStateOf("") }
    var smsSent by rememberSaveable { mutableStateOf(false) }

    val validPhone = phone.length == 11 && phone.startsWith("1") && phone.all(Char::isDigit)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = {
            Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = BrandGreen)
        },
        title = {
            Text("添加 / 绑定收件手机号", fontWeight = FontWeight.Bold, color = InkDark)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "支持在小米智能助理下绑定多个常用收件手机号（如副卡或家人手机号），合并拉取名下全部快递。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = InkMid,
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.filter(Char::isDigit).take(11) },
                    label = { Text("11 位收件手机号") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it.filter(Char::isDigit).take(8) },
                        label = { Text("验证码（已绑号可留空）") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { onSendSms(phone) { smsSent = true } },
                        enabled = validPhone && !busy,
                    ) {
                        Text(if (smsSent) "重新发送" else "获取验证码", fontSize = 12.sp, color = BrandGreen)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmBind(phone, smsCode) },
                enabled = validPhone && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(6.dp))
                }
                Text("确认绑定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("取消", color = InkMid)
            }
        },
        containerColor = CardWhite,
    )
}

private fun decodeOrGenerateQrBitmap(ticket: XiaomiQrLoginTicket): Bitmap? {
    ticket.qrImageBytes?.takeIf { it.isNotEmpty() }?.let { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
    }
    val payload = ticket.loginUrl.ifBlank { ticket.qrUrl }
    return runCatching {
        BarcodeEncoder().encodeBitmap(payload, BarcodeFormat.QR_CODE, 512, 512)
    }.getOrNull()
}
