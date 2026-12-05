package com.fengkao.timetable.ui.login

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fengkao.timetable.ui.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

private const val LOGIN = "https://ehallmobile.xyc.edu.cn/mobile/login"
private const val PORTAL = "https://ehallmobile.xyc.edu.cn/mobile/index"
private const val PAGE = "https://zfjwxt.xyc.edu.cn/jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html"

// Some WebViews resolve the portal's percentage heights (even 100vh) to zero.
// Use the measured CSS-pixel viewport only when the portal document has collapsed.
private val repairPortalHeight = """
    (() => {
        if (location.origin !== 'https://ehallmobile.xyc.edu.cn' ||
            !location.pathname.startsWith('/mobile/')) return;
        const root = document.documentElement;
        if (!root || root.offsetHeight > 0 || root.dataset.xycHeightFix) return;
        root.dataset.xycHeightFix = '1';
        const resize = () => {
            if (window.innerHeight > 0)
                root.style.setProperty('height', window.innerHeight + 'px', 'important');
        };
        resize();
        window.addEventListener('resize', resize);
    })()
""".trimIndent()

private fun schoolPage(uri: Uri) = uri.scheme == "https" && uri.port in listOf(-1, 443) &&
    uri.userInfo == null && uri.host?.endsWith(".xyc.edu.cn") == true

private suspend fun WebView.evaluate(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { if (continuation.isActive) continuation.resume(it ?: "null") }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun PortalImport(model: MainViewModel, saving: Boolean, saveError: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    val browser = remember {
        WebView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame || schoolPage(request.url)) return false
                    val secureUrl = secureTeachingLink(request.url.toString())
                    if (request.method == "GET" && secureUrl != null) {
                        view.loadUrl(secureUrl)
                        return true
                    }
                    message = "未能打开此链接，请返回学校门户重新选择教务系统。"
                    return true
                }
                override fun onPageStarted(view: WebView, url: String?, icon: android.graphics.Bitmap?) {
                    page = ""
                    message = ""
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(repairPortalHeight, null)
                    page = url.orEmpty().substringBefore('?').substringBefore('#')
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) message = "网页加载失败，请检查校园网络后重试。"
                }
            }
            loadUrl(LOGIN)
        }
    }
    DisposableEffect(browser) { onDispose { browser.stopLoading(); browser.destroy() } }
    Dialog(onDismissRequest = { if (!saving) model.closePortal() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = model::closePortal, enabled = !saving) { Text("关闭") }
                    TextButton(onClick = { browser.loadUrl(if (page == PORTAL) LOGIN else PORTAL) },
                        enabled = !reading && !saving) {
                        Text(if (page == PORTAL) "去登录" else "回到门户")
                    }
                    Button(enabled = page == PAGE && !reading && !saving, onClick = {
                        reading = true
                        message = ""
                        scope.launch {
                            try {
                                val script = context.assets.open("xyc_schedule.js").bufferedReader().use { it.readText() }
                                check(browser.evaluate(script) == "true")
                                val raw = withTimeoutOrNull(30000) {
                                    var data: JSONObject? = null
                                    while (data == null) {
                                        delay(200)
                                        val response = browser.evaluate(
                                            "location.origin + location.pathname === '$PAGE' ? window.__xycCourseImport : null")
                                        val result = JSONObject(response)
                                        check(!result.optBoolean("error"))
                                        data = result.optJSONObject("data")
                                    }
                                    data
                                }
                                if (raw == null) message = "课表请求超时，请重试。"
                                else model.importPortal(raw)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { message = "未取得学期课表，请在门户重新进入教务并打开个人课表。" }
                            finally { reading = false }
                        }
                    }) { Text(if (reading || saving) "正在导入…" else "导入学期课表") }
                }
                Text(message.ifBlank { saveError ?: if (page == PAGE) "确认学期后，点击导入学期课表。"
                    else "登录后打开「统一认证应用 → 教务系统 → 个人课表」。" },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                AndroidView(factory = { browser }, modifier = Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}
