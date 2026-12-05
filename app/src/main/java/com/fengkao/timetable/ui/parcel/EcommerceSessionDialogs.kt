package com.fengkao.timetable.ui.parcel

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.PddSessionProvider
import com.fengkao.timetable.data.parcel.parseCookieHeaderEntries
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SageBg
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.net.URLDecoder
import kotlin.math.abs

private const val USER_WEB_TAP_VALID_MS = 3_000L

private const val DETECT_STUCK_JUMP_JS = """
(function(){
  try {
    var t = (document.body && document.body.innerText) ? document.body.innerText : '';
    var compact = t.replace(/\s+/g, '');
    return compact.indexOf('正在跳转') >= 0 || compact.indexOf('跳转中') >= 0 || compact.indexOf('正在打开') >= 0;
  } catch (e) {
    return false;
  }
})()
"""

private const val WAKE_H5_AUTH_POLL_JS = """
(function(){
  try {
    window.dispatchEvent(new Event('focus'));
    window.dispatchEvent(new Event('pageshow'));
    document.dispatchEvent(new Event('visibilitychange'));
  } catch (e) {}
})()
"""

/**
 * 电商平台独立 WebView 登录授权弹窗：
 * - 实时检测官方登录态 Cookie：未登录前底部导入按钮呈灰色禁用态，登录成功后立即点亮可点；
 * - 支持白名单内官方客户端深链（拼多多/淘宝/支付宝/京东）跳转授权，同时具备防「正在跳转」卡死自动回退机制；
 * - 顶部提供「切换账号」一键清空当前平台 Cookie / LocalStorage 并直跳标准短信/密码登录页；
 * - 严格按 [EcommerceSessionPlatform.allowedRootDomains] 白名单限制网络访问与 Cookie 采集。
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun EcommerceSessionLoginDialog(
    platform: EcommerceSessionPlatform,
    onCompleteCookies: (EcommerceSessionPlatform, Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reloadKey by remember { mutableIntStateOf(0) }
    var forceSwitchAccountUrl by remember(platform) { mutableStateOf(false) }
    var authReady by remember(platform) { mutableStateOf(false) }
    var detectedUserHint by remember(platform) { mutableStateOf<String?>(null) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }
    var jumpNotice by remember(platform) { mutableStateOf<String?>(null) }
    var showRecoverAction by remember(platform) { mutableStateOf(false) }
    var externalJumpPending by remember(platform) { mutableStateOf(false) }
    var leftForegroundForExternalJump by remember(platform) { mutableStateOf(false) }
    var externalJumpSeq by remember(platform) { mutableIntStateOf(0) }
    var lastExternalLaunchAtMs by remember(platform) { mutableLongStateOf(0L) }
    var lastUserWebTapAtMs by remember(platform) { mutableLongStateOf(0L) }
    var isHostResumed by remember { mutableStateOf(true) }

    val targetIdentityPlatform = platform.toIdentityPlatform()

    fun harvestScopedDomainCookies(syncBridge: Boolean = true): Map<String, String> =
        IdentityWebCookieSync.harvestLiveDomainCookies(platform, syncBridgeFirst = syncBridge)

    fun refreshDetectedAuthState(syncBridge: Boolean = false) {
        val domainCookies = harvestScopedDomainCookies(syncBridge = syncBridge)
        val mergedPairs = parseMergedCookiePairs(domainCookies)
        val valid = platform.hasValidAuthCookies(mergedPairs)
        authReady = valid
        detectedUserHint = if (valid) previewLoggedAccountName(platform, mergedPairs) else null
        if (valid) {
            externalJumpPending = false
            leftForegroundForExternalJump = false
            jumpNotice = null
            showRecoverAction = false
        }
    }

    fun recoverToLoginPage(notice: String? = null) {
        externalJumpPending = false
        leftForegroundForExternalJump = false
        lastUserWebTapAtMs = 0L
        showRecoverAction = false
        if (notice != null) {
            jumpNotice = notice
        }
        forceSwitchAccountUrl = true
        val wv = activeWebView
        if (wv != null) {
            wv.stopLoading()
            wv.loadUrl(platform.switchAccountUrl)
        } else {
            reloadKey++
        }
    }

    fun resetSessionToSwitchAccount() {
        activeWebView?.let { wv ->
            wv.stopLoading()
            wv.evaluateJavascript(
                "try{window.localStorage.clear();window.sessionStorage.clear();}catch(e){}",
                null,
            )
            wv.clearCache(true)
            wv.clearHistory()
        }
        PlatformSessionCleaner.clearPlatformWebSession(targetIdentityPlatform)
        authReady = false
        detectedUserHint = null
        externalJumpPending = false
        leftForegroundForExternalJump = false
        lastUserWebTapAtMs = 0L
        jumpNotice = null
        showRecoverAction = false
        forceSwitchAccountUrl = true
        reloadKey++
    }

    // 监听宿主前后台切换：从官方 App 授权返回后主动唤醒 WebView 轮询并复查 Cookie 状态
    DisposableEffect(lifecycleOwner, platform) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isHostResumed = true
                    activeWebView?.let { wv ->
                        runCatching {
                            wv.onResume()
                            wv.resumeTimers()
                            wv.evaluateJavascript(WAKE_H5_AUTH_POLL_JS, null)
                        }
                    }
                    runCatching { CookieManager.getInstance().flush() }
                    refreshDetectedAuthState(syncBridge = true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isHostResumed = false
                    if (externalJumpPending) {
                        leftForegroundForExternalJump = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 轻量化实时登录态检测 + 兜底检测页面长时间卡在「正在跳转」
    LaunchedEffect(platform, reloadKey) {
        refreshDetectedAuthState(syncBridge = false)
        var stuckTextChecks = 0
        var tick = 0
        while (isActive) {
            delay(700L)
            refreshDetectedAuthState(syncBridge = false)
            tick++
            if (!authReady && isHostResumed && !externalJumpPending && !leftForegroundForExternalJump && tick % 2 == 0) {
                val wv = activeWebView
                if (wv != null) {
                    wv.evaluateJavascript(DETECT_STUCK_JUMP_JS) { raw ->
                        val isStuck = raw?.trim()?.equals("true", ignoreCase = true) == true
                        if (isStuck) {
                            stuckTextChecks++
                            if (stuckTextChecks >= 3) {
                                stuckTextChecks = 0
                                recoverToLoginPage(
                                    "检测到页面停留在「正在跳转」，已自动回到登录页，请改用手机号验证码登录。"
                                )
                            }
                        } else {
                            stuckTextChecks = 0
                        }
                    }
                }
            } else {
                stuckTextChecks = 0
            }
        }
    }

    // 外跳官方 App 后的回传监听与防卡死看门狗：
    // - 若确实切出并已返回（leftForegroundForExternalJump=true）：给 H5 轮询留足 6 秒并主动唤醒，不抢跑清空页面；
    // - 若始终未切出前台（系统拦截或用户取消跳转）：3.5 秒后检测是否卡在「正在跳转」并自动回到登录页。
    LaunchedEffect(externalJumpPending, externalJumpSeq, isHostResumed, leftForegroundForExternalJump, authReady) {
        if (!externalJumpPending || !isHostResumed || authReady) return@LaunchedEffect
        if (leftForegroundForExternalJump) {
            jumpNotice = "已返回应用，正在等待${platform.appDisplayName}回传登录态…"
            showRecoverAction = true
            repeat(10) { round ->
                delay(600L)
                if (round == 2) {
                    activeWebView?.let { wv ->
                        runCatching { wv.evaluateJavascript(WAKE_H5_AUTH_POLL_JS, null) }
                    }
                }
                refreshDetectedAuthState(syncBridge = true)
                if (authReady) return@LaunchedEffect
            }
            if (authReady) return@LaunchedEffect
            val fallbackMsg =
                "${platform.appDisplayName}未将登录态回传至内置网页（部分 App 授权仅回跳系统浏览器），请直接使用手机号验证码登录。"
            val wv = activeWebView
            if (wv != null) {
                wv.evaluateJavascript(DETECT_STUCK_JUMP_JS) { raw ->
                    if (authReady) return@evaluateJavascript
                    val isStuck = raw?.trim()?.equals("true", ignoreCase = true) == true
                    if (isStuck) {
                        recoverToLoginPage(fallbackMsg)
                    } else {
                        externalJumpPending = false
                        leftForegroundForExternalJump = false
                        jumpNotice = fallbackMsg
                        showRecoverAction = true
                    }
                }
            } else {
                externalJumpPending = false
                leftForegroundForExternalJump = false
                jumpNotice = fallbackMsg
                showRecoverAction = true
            }
        } else {
            repeat(5) {
                delay(700L)
                if (leftForegroundForExternalJump || !isHostResumed) return@LaunchedEffect
                refreshDetectedAuthState(syncBridge = true)
                if (authReady) return@LaunchedEffect
            }
            if (authReady || leftForegroundForExternalJump || !isHostResumed) return@LaunchedEffect
            val blockedMsg = "未能打开${platform.appDisplayName}（可能已取消或被系统拦截），请改用手机号验证码登录。"
            val wv = activeWebView
            if (wv != null) {
                wv.evaluateJavascript(DETECT_STUCK_JUMP_JS) { raw ->
                    if (authReady || leftForegroundForExternalJump) return@evaluateJavascript
                    val isStuck = raw?.trim()?.equals("true", ignoreCase = true) == true
                    if (isStuck) {
                        recoverToLoginPage(blockedMsg)
                    } else {
                        externalJumpPending = false
                        jumpNotice = blockedMsg
                        showRecoverAction = true
                    }
                }
            } else {
                externalJumpPending = false
                jumpNotice = blockedMsg
                showRecoverAction = true
            }
        }
    }

    val targetUrl = if (forceSwitchAccountUrl) platform.switchAccountUrl else platform.loginUrl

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
                .padding(horizontal = 16.dp, vertical = if (isImeVisible) 8.dp else 16.dp),
            shape = RoundedRectangle(24.dp, RoundedCornerStyle.Continuous),
            color = CardWhite,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isImeVisible) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 6.dp else 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "绑定${platform.displayName}",
                        fontSize = if (isImeVisible) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        modifier = Modifier.weight(1f),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = ::resetSessionToSwitchAccount,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                tint = BrandGreen,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("切换账号", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BrandGreen)
                        }
                        IconButton(
                            onClick = {
                                externalJumpPending = false
                                leftForegroundForExternalJump = false
                                lastUserWebTapAtMs = 0L
                                jumpNotice = null
                                showRecoverAction = false
                                reloadKey++
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = InkMid, modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = InkMid, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // 状态提示栏：软键盘弹出时临时收起，释放空间确保短信验证码与登录按钮不被遮挡
                if (!isImeVisible) {
                    val isWarningNotice = !authReady && jumpNotice != null
                    val bannerBg = when {
                        authReady -> BrandGreenSoft
                        isWarningNotice -> ServiceTone.Amber.container
                        else -> SageBg
                    }
                    val bannerInk = when {
                        authReady -> BrandGreen
                        isWarningNotice -> ServiceTone.Amber.glyph
                        else -> InkMid
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                            .background(bannerBg)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                authReady -> Icons.Outlined.CheckCircle
                                isWarningNotice -> Icons.Outlined.WarningAmber
                                else -> Icons.Outlined.Info
                            },
                            contentDescription = null,
                            tint = bannerInk,
                            modifier = Modifier.size(16.dp),
                        )
                        val bannerText = when {
                            authReady && detectedUserHint != null ->
                                "当前已登录：$detectedUserHint。确认无误请点下方按钮导入；如需换绑其他手机号请点右上角「切换账号」。"
                            authReady ->
                                "已检测到登录态。确认是目标账号请点下方导入；如需换绑其他手机号请点右上角「切换账号」。"
                            jumpNotice != null -> jumpNotice!!
                            platform == EcommerceSessionPlatform.TAOBAO ->
                                "若页面默认弹出「本机号码一键登录」，请点网页下方「其他账号 / 短信或密码登录」，或暂时关闭移动数据仅用 Wi-Fi 即可输入任意手机号。"
                            platform == EcommerceSessionPlatform.PDD ->
                                "建议使用手机号验证码登录（副号可关联大号收件手机号，避免与手机拼多多主客户端互踢）。"
                            else ->
                                "请在下方页面输入手机号或账号密码完成登录，检测到登录态后底部按钮将自动点亮。"
                        }
                        Text(
                            text = bannerText,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = bannerInk,
                            modifier = Modifier.weight(1f),
                        )
                        if (showRecoverAction && !authReady) {
                            Text(
                                text = "返回登录页",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ParcelPrimaryInk,
                                modifier = Modifier
                                    .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                                    .background(CardWhite)
                                    .clickable {
                                        recoverToLoginPage("已回到登录页，请使用手机号验证码登录。")
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    val webHeight = maxHeight.coerceIn(220.dp, 420.dp)
                    key(platform, reloadKey, targetUrl) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(webHeight)
                                .clip(RoundedRectangle(16.dp, RoundedCornerStyle.Continuous))
                                .background(Color.White),
                        ) {
                            val webView = remember {
                                WebView(context).apply {
                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    setBackgroundColor(android.graphics.Color.WHITE)
                                    isVerticalScrollBarEnabled = true
                                    lastUserWebTapAtMs = 0L
                                    var touchDownX = 0f
                                    var touchDownY = 0f
                                    val tapSlopPx = ViewConfiguration.get(context).scaledTouchSlop
                                    setOnTouchListener { v, event ->
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                        when (event.actionMasked) {
                                            MotionEvent.ACTION_DOWN -> {
                                                touchDownX = event.x
                                                touchDownY = event.y
                                            }
                                            MotionEvent.ACTION_UP -> {
                                                if (abs(event.x - touchDownX) <= tapSlopPx &&
                                                    abs(event.y - touchDownY) <= tapSlopPx
                                                ) {
                                                    lastUserWebTapAtMs = System.currentTimeMillis()
                                                }
                                            }
                                        }
                                        false
                                    }
                                    settings.apply {
                                        javaScriptEnabled = true
                                        javaScriptCanOpenWindowsAutomatically = true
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
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView,
                                            request: WebResourceRequest,
                                        ): Boolean {
                                            val rawUrl = request.url?.toString() ?: return true
                                            val now = System.currentTimeMillis()
                                            val hasRecentUserTap = lastUserWebTapAtMs > 0L &&
                                                (now - lastUserWebTapAtMs) <= USER_WEB_TAP_VALID_MS
                                            val userInitiated = request.hasGesture() || hasRecentUserTap
                                            val decision = WebLoginNavigationPolicy.decide(
                                                rawUrl = rawUrl,
                                                allowedRootDomains = platform.allowedRootDomains,
                                                allowedAppSchemes = platform.allowedAppSchemes,
                                                allowedAppPackages = platform.allowedAppPackages,
                                                officialAppLabel = platform.appDisplayName,
                                                authReady = authReady,
                                                userInitiated = userInitiated,
                                            )
                                            return when (decision) {
                                                WebLoginNavigationAction.AllowInWebView -> {
                                                    if (!WebLoginNavigationPolicy.isAppJumpIntermediateUrl(rawUrl)) {
                                                        lastUserWebTapAtMs = 0L
                                                    }
                                                    IdentityWebCookieSync.applyBridgeSync(targetIdentityPlatform)
                                                    false
                                                }
                                                is WebLoginNavigationAction.UpgradeToHttps -> {
                                                    if (!WebLoginNavigationPolicy.isAppJumpIntermediateUrl(decision.httpsUrl)) {
                                                        lastUserWebTapAtMs = 0L
                                                    }
                                                    IdentityWebCookieSync.applyBridgeSync(targetIdentityPlatform)
                                                    view.loadUrl(decision.httpsUrl)
                                                    true
                                                }
                                                is WebLoginNavigationAction.LaunchOfficialApp -> {
                                                    lastUserWebTapAtMs = 0L
                                                    if (now - lastExternalLaunchAtMs < 1_500L) {
                                                        return true
                                                    }
                                                    lastExternalLaunchAtMs = now
                                                    val launched = launchAllowedOfficialAppIntent(
                                                        context = context,
                                                        rawUrl = decision.uriString,
                                                        allowedSchemes = platform.allowedAppSchemes,
                                                        allowedPackages = platform.allowedAppPackages,
                                                    )
                                                    if (launched) {
                                                        externalJumpPending = true
                                                        leftForegroundForExternalJump = false
                                                        externalJumpSeq++
                                                        jumpNotice = "正在拉起${decision.appLabel}完成授权；若返回后未自动回传，请改用手机号验证码登录。"
                                                        showRecoverAction = true
                                                    } else {
                                                        recoverToLoginPage(
                                                            "未检测到${decision.appLabel} App 或跳转被系统拦截，已返回登录页，请改用手机号验证码登录。"
                                                        )
                                                    }
                                                    true
                                                }
                                                is WebLoginNavigationAction.BlockUnsupportedRedirect -> {
                                                    lastUserWebTapAtMs = 0L
                                                    if (decision.shouldRecoverLoginPage && !authReady) {
                                                        recoverToLoginPage(decision.reason)
                                                    } else {
                                                        jumpNotice = decision.reason
                                                        showRecoverAction = !authReady
                                                    }
                                                    true
                                                }
                                                WebLoginNavigationAction.IgnoreSilently -> true
                                            }
                                        }

                                        override fun doUpdateVisitedHistory(
                                            view: WebView?,
                                            url: String?,
                                            isReload: Boolean,
                                        ) {
                                            refreshDetectedAuthState(syncBridge = false)
                                        }

                                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                                            refreshDetectedAuthState(syncBridge = false)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            refreshDetectedAuthState(syncBridge = true)
                                            if (!authReady &&
                                                url != null &&
                                                lastUserWebTapAtMs > 0L &&
                                                WebLoginNavigationPolicy.isAppJumpIntermediateUrl(url)
                                            ) {
                                                externalJumpPending = true
                                                externalJumpSeq++
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?,
                                        ) {
                                            if (request?.isForMainFrame == true && !authReady) {
                                                val code = error?.errorCode
                                                if (code == ERROR_UNSUPPORTED_SCHEME) {
                                                    recoverToLoginPage(
                                                        "该跳转方式在内置网页中不受支持，已返回登录页，请改用手机号验证码登录。"
                                                    )
                                                } else {
                                                    jumpNotice = "页面加载异常，请点击右上角刷新或返回登录页重试。"
                                                    showRecoverAction = true
                                                }
                                            }
                                        }
                                    }
                                    activeWebView = this
                                    loadUrl(targetUrl)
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
                }

                Button(
                    onClick = { onCompleteCookies(platform, harvestScopedDomainCookies(syncBridge = true)) },
                    enabled = authReady,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isImeVisible) 42.dp else 46.dp),
                    shape = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BrandGreen,
                        contentColor = Color.White,
                        disabledContainerColor = ParcelDisabledButtonBg,
                        disabledContentColor = InkGray,
                    ),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            !authReady -> "请先在上方完成账号登录"
                            detectedUserHint != null -> "确认导入当前账号（$detectedUserHint）"
                            else -> "已完成登录，导入当前账号会话"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (!isImeVisible) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.Security, contentDescription = null, tint = InkGray, modifier = Modifier.size(14.dp))
                        Text(
                            text = "会话按平台独立加密保存，仅用于向该平台官方域名查询您本人的包裹信息。",
                            fontSize = 11.sp,
                            color = InkGray,
                        )
                    }
                }
            }
        }
    }
}

internal val EcommerceSessionPlatform.appDisplayName: String
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO -> "淘宝 / 支付宝"
        EcommerceSessionPlatform.JD -> "京东"
        EcommerceSessionPlatform.PDD -> "拼多多"
    }

internal val EcommerceSessionPlatform.allowedAppSchemes: Set<String>
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO -> setOf("tbopen", "taobao", "alipays", "alipayqr", "cainiao")
        EcommerceSessionPlatform.JD -> setOf("openapp.jdmobile", "openjd", "jdlogin")
        EcommerceSessionPlatform.PDD -> setOf("pinduoduo", "pddopen")
    }

internal val EcommerceSessionPlatform.allowedAppPackages: Set<String>
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO -> setOf(
            "com.taobao.taobao",
            "com.eg.android.AlipayGphone",
            "com.cainiao.wireless",
        )
        EcommerceSessionPlatform.JD -> setOf("com.jingdong.app.mall")
        EcommerceSessionPlatform.PDD -> setOf("com.xunmeng.pinduoduo")
    }

internal sealed interface WebLoginNavigationAction {
    data object AllowInWebView : WebLoginNavigationAction
    data class UpgradeToHttps(val httpsUrl: String) : WebLoginNavigationAction
    data class LaunchOfficialApp(val uriString: String, val appLabel: String) : WebLoginNavigationAction
    data class BlockUnsupportedRedirect(val reason: String, val shouldRecoverLoginPage: Boolean) : WebLoginNavigationAction
    data object IgnoreSilently : WebLoginNavigationAction
}

/**
 * 统一的内嵌登录 WebView 跳转决策器（纯函数，便于 JVM 单元测试覆盖拼多多/淘宝/京东/小米全场景）：
 * - 白名单内官方 HTTPS 域名：放行在 WebView 内继续加载；
 * - 白名单内官方明文 HTTP 域名：自动升级为 HTTPS 防止被静默拦截；
 * - 目标平台白名单官方客户端深链或 intent://：允许拉起官方 App 授权（登录完成后忽略无手势广告拉起）；
 * - 微信/QQ 第三方跳转或应用商店下载回退页：明确提示并恢复至标准登录页，杜绝停留在「正在跳转」。
 */
internal object WebLoginNavigationPolicy {

    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*$")
    private val INTENT_PACKAGE_REGEX = Regex("(?:^|;)package=([^;]+)")
    private val INTENT_SCHEME_REGEX = Regex("(?:^|;)scheme=([^;]+)")

    private val THIRD_PARTY_OAUTH_SCHEMES = setOf("weixin", "wechat", "mqq", "mqqapi", "wtloginmqq")
    private val APP_STORE_PACKAGES = setOf(
        "com.xiaomi.market",
        "com.huawei.appmarket",
        "com.heytap.market",
        "com.oppo.market",
        "com.bbk.appstore",
        "com.tencent.android.qqdownloader",
        "com.android.vending",
    )

    fun extractScheme(rawUrl: String): String? {
        val idx = rawUrl.indexOf(':')
        if (idx <= 0) return null
        val candidate = rawUrl.substring(0, idx).trim()
        return candidate.takeIf { SCHEME_REGEX.matches(it) }?.lowercase()
    }

    fun extractHost(rawUrl: String): String? {
        val afterScheme = rawUrl.substringAfter("://", missingDelimiterValue = "")
        if (afterScheme.isEmpty()) return null
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        val host = authority.substringBefore(':').trim().lowercase()
        return host.takeIf { it.isNotEmpty() }
    }

    fun isAllowedHost(host: String?, allowedRootDomains: Collection<String>): Boolean {
        val cleanHost = host?.trim()?.lowercase()?.trimStart('.')?.takeIf { it.isNotEmpty() } ?: return false
        return allowedRootDomains.any { root ->
            val cleanRoot = root.trim().lowercase().trimStart('.')
            cleanHost == cleanRoot || cleanHost.endsWith(".$cleanRoot")
        }
    }

    fun isAppJumpIntermediateUrl(rawUrl: String): Boolean {
        val lower = rawUrl.lowercase()
        return lower.contains("app_jump") ||
            lower.contains("open_app") ||
            lower.contains("app.html") ||
            lower.contains("applink")
    }

    fun decide(
        rawUrl: String,
        allowedRootDomains: Collection<String>,
        allowedAppSchemes: Set<String>,
        allowedAppPackages: Set<String>,
        officialAppLabel: String,
        authReady: Boolean,
        userInitiated: Boolean,
    ): WebLoginNavigationAction {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return WebLoginNavigationAction.IgnoreSilently

        val scheme = extractScheme(trimmed) ?: return WebLoginNavigationAction.IgnoreSilently
        if (scheme == "about" || scheme == "javascript" || scheme == "blob" || scheme == "data") {
            return WebLoginNavigationAction.IgnoreSilently
        }

        if (scheme == "https" || scheme == "http") {
            val host = extractHost(trimmed)
            if (isAllowedHost(host, allowedRootDomains)) {
                return if (scheme == "https") {
                    WebLoginNavigationAction.AllowInWebView
                } else {
                    val upgraded = "https://" + trimmed.substringAfter("://")
                    WebLoginNavigationAction.UpgradeToHttps(upgraded)
                }
            }
            if (!userInitiated) {
                return WebLoginNavigationAction.IgnoreSilently
            }
            if (host != null && (host == "open.weixin.qq.com" || host.endsWith(".weixin.qq.com") || host == "wx.qq.com")) {
                return WebLoginNavigationAction.BlockUnsupportedRedirect(
                    reason = "内置登录页暂不支持跳转微信授权，请改用手机号验证码登录。",
                    shouldRecoverLoginPage = true,
                )
            }
            if (isDownloadOrStoreUrl(host, trimmed)) {
                return WebLoginNavigationAction.BlockUnsupportedRedirect(
                    reason = "未拉起${officialAppLabel} App，已拦截应用下载页，请改用手机号验证码登录。",
                    shouldRecoverLoginPage = true,
                )
            }
            return WebLoginNavigationAction.BlockUnsupportedRedirect(
                reason = "已拦截非官方域名跳转，请留在当前页面使用手机号或账号密码登录。",
                shouldRecoverLoginPage = false,
            )
        }

        if (scheme == "intent") {
            if (!userInitiated) return WebLoginNavigationAction.IgnoreSilently
            val intentSection = trimmed.substringAfter("#Intent;", missingDelimiterValue = "")
            val targetPkg = INTENT_PACKAGE_REGEX.find(intentSection)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val targetScheme = INTENT_SCHEME_REGEX.find(intentSection)?.groupValues?.getOrNull(1)?.trim()?.lowercase().orEmpty()

            if (targetPkg in allowedAppPackages || targetScheme in allowedAppSchemes) {
                return if (authReady) {
                    WebLoginNavigationAction.IgnoreSilently
                } else {
                    WebLoginNavigationAction.LaunchOfficialApp(trimmed, officialAppLabel)
                }
            }
            if (targetPkg == "com.tencent.mm" || targetScheme in THIRD_PARTY_OAUTH_SCHEMES) {
                return WebLoginNavigationAction.BlockUnsupportedRedirect(
                    reason = "内置登录页暂不支持跳转微信/QQ 授权，请改用手机号验证码登录。",
                    shouldRecoverLoginPage = true,
                )
            }
            if (targetScheme == "market" || targetPkg in APP_STORE_PACKAGES) {
                return WebLoginNavigationAction.BlockUnsupportedRedirect(
                    reason = "未检测到${officialAppLabel} App，已拦截应用商店跳转，请改用手机号验证码登录。",
                    shouldRecoverLoginPage = true,
                )
            }
            return WebLoginNavigationAction.BlockUnsupportedRedirect(
                reason = "暂不支持拉起该外部应用，请改用手机号验证码登录。",
                shouldRecoverLoginPage = false,
            )
        }

        if (!userInitiated) {
            return WebLoginNavigationAction.IgnoreSilently
        }

        if (scheme in allowedAppSchemes) {
            return if (authReady) {
                WebLoginNavigationAction.IgnoreSilently
            } else {
                WebLoginNavigationAction.LaunchOfficialApp(trimmed, officialAppLabel)
            }
        }

        if (scheme in THIRD_PARTY_OAUTH_SCHEMES) {
            return WebLoginNavigationAction.BlockUnsupportedRedirect(
                reason = "内置登录页暂不支持跳转微信/QQ 授权，请改用手机号验证码登录。",
                shouldRecoverLoginPage = true,
            )
        }

        if (scheme == "market") {
            return WebLoginNavigationAction.BlockUnsupportedRedirect(
                reason = "未检测到${officialAppLabel} App，已拦截应用商店跳转，请改用手机号验证码登录。",
                shouldRecoverLoginPage = true,
            )
        }

        return WebLoginNavigationAction.BlockUnsupportedRedirect(
            reason = "暂不支持该外部跳转方式，请改用手机号验证码登录。",
            shouldRecoverLoginPage = false,
        )
    }

    private fun isDownloadOrStoreUrl(host: String?, fullUrl: String): Boolean {
        val h = host.orEmpty()
        val lower = fullUrl.lowercase()
        return h == "a.app.qq.com" ||
            h.endsWith(".app.qq.com") ||
            h == "sj.qq.com" ||
            h == "apps.apple.com" ||
            h == "itunes.apple.com" ||
            h.contains("appstore") ||
            lower.contains(".apk")
    }
}

internal fun launchAllowedOfficialAppIntent(
    context: Context,
    rawUrl: String,
    allowedSchemes: Set<String>,
    allowedPackages: Set<String>,
): Boolean {
    val scheme = WebLoginNavigationPolicy.extractScheme(rawUrl) ?: return false
    val hostActivity = context.findHostActivity()
    val starter: Context = hostActivity ?: context
    if (scheme == "intent") {
        val parsed = runCatching { Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return false
        val pkg = parsed.`package`?.trim().orEmpty()
        val innerScheme = parsed.scheme?.lowercase().orEmpty()
        if (pkg !in allowedPackages && innerScheme !in allowedSchemes) {
            return false
        }
        parsed.component = null
        parsed.selector = null
        parsed.addCategory(Intent.CATEGORY_BROWSABLE)
        if (hostActivity == null) {
            parsed.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            // 同任务栈拉起：保证官方授权页 finish() 后沿返回栈直接回到当前绑定弹窗
            parsed.flags = parsed.flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
        }
        if (pkg.isEmpty()) {
            preferredPackageForAppScheme(innerScheme, allowedPackages)?.let { parsed.setPackage(it) }
        }
        return runCatching {
            starter.startActivity(parsed)
            true
        }.getOrDefault(false)
    }

    if (scheme !in allowedSchemes) return false
    val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return false
    val targetPkg = preferredPackageForAppScheme(scheme, allowedPackages)

    val browsableIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (hostActivity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (targetPkg != null) setPackage(targetPkg)
    }
    if (runCatching { starter.startActivity(browsableIntent); true }.getOrDefault(false)) {
        return true
    }

    val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        if (hostActivity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (targetPkg != null) setPackage(targetPkg)
    }
    return runCatching {
        starter.startActivity(fallbackIntent)
        true
    }.getOrDefault(false)
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

private fun preferredPackageForAppScheme(scheme: String, allowedPackages: Set<String>): String? = when (scheme) {
    "pinduoduo", "pddopen" -> "com.xunmeng.pinduoduo".takeIf { it in allowedPackages }
    "tbopen", "taobao" -> "com.taobao.taobao".takeIf { it in allowedPackages }
    "alipays", "alipayqr" -> "com.eg.android.AlipayGphone".takeIf { it in allowedPackages }
    "cainiao" -> "com.cainiao.wireless".takeIf { it in allowedPackages }
    "openapp.jdmobile", "openjd", "jdlogin" -> "com.jingdong.app.mall".takeIf { it in allowedPackages }
    else -> allowedPackages.singleOrNull()
}

internal fun parseMergedCookiePairs(domainCookies: Map<String, String>): Map<String, String> {
    val merged = LinkedHashMap<String, String>()
    for (raw in domainCookies.values) {
        for ((k, v) in parseCookieHeaderEntries(raw)) {
            merged[k] = v
        }
    }
    return merged
}

internal fun previewLoggedAccountName(
    platform: EcommerceSessionPlatform,
    cookies: Map<String, String>,
): String? = when (platform) {
    EcommerceSessionPlatform.TAOBAO -> {
        val raw = cookies["lgc"] ?: cookies["_nk_"] ?: cookies["tracknick"] ?: cookies["unb"]
        raw?.let {
            val decoded = runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
            Regex("\\\\u([0-9a-fA-F]{4})").replace(decoded) { m ->
                m.groupValues[1].toInt(16).toChar().toString()
            }
        }?.takeIf { it.isNotBlank() }
    }
    EcommerceSessionPlatform.JD -> {
        val raw = cookies["pt_pin"] ?: cookies["pin"]
        raw?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.takeIf { it.isNotBlank() }
    }
    EcommerceSessionPlatform.PDD -> {
        cookies["pdd_user_id"]?.takeIf { it.isNotBlank() }?.let { "ID尾号${it.takeLast(4)}" }
    }
}

/**
 * 拼多多「小号关联大号收件手机号」防互踢分步图文卡片引导弹窗。
 */
@Composable
fun PddSubAccountGuideDialog(
    onOpenPddSubLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = null,
                tint = ServiceTone.Coral.glyph,
            )
        },
        title = {
            Text("拼多多防互踢方案：小号关联收件手机", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = InkDark)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PddSessionProvider.SUB_ACCOUNT_GUIDE_STEPS.forEach { step ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
                            .background(SageBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(BrandGreenSoft)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "步骤 ${step.stepNumber}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandGreen,
                                )
                            }
                            Text(
                                text = step.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = InkDark,
                            )
                        }
                        Text(
                            text = step.description,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = InkMid,
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(PddSessionProvider.PDD_PHONE_BIND_WEB_URL))
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedRectangle(12.dp, RoundedCornerStyle.Continuous),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = BrandGreen)
                    Spacer(Modifier.width(6.dp))
                    Text("在外部浏览器打开拼多多个人中心验证号码", fontSize = 12.sp, color = BrandGreen)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onOpenPddSubLogin()
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                Text("去登录拼多多副号")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = InkMid)
            }
        },
        containerColor = CardWhite,
    )
}
