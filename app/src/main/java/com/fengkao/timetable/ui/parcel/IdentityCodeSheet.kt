package com.fengkao.timetable.ui.parcel

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Window
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fengkao.timetable.data.parcel.IdentityCodePrefs
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkGray
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.SageBg
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay

// 扫码枪专用辅助色值（主画布纯白/深墨复用于 PureQrCanvasWhite / PureQrCanvasInk）
private val QrCanvasSubtle = Color(0xFF5F6368)
private val QrCanvasSurfaceHint = Color(0xFFF3F4F7)
private val QrFrameBorder = Color(0xFFEAECEF)

private const val TARGET_SCAN_BRIGHTNESS = 0.92f

internal const val TAOBAO_IDENTITY_URL =
    "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html"
internal const val CAINIAO_WEB_IDENTITY_URL =
    "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO"
internal const val PDD_WEB_PICKUP_URL =
    "https://mobile.yangkeduo.com/mdkd/identificationCode"
internal const val PDD_WEB_PACKAGES_URL =
    "https://mobile.yangkeduo.com/mdkd/package"
internal const val JD_WEB_IDENTITY_URL =
    "https://convenient-h5.jd.com/identityCode?channel=xueshengjirukou"
internal const val JD_WEB_ORDER_URL =
    "https://o.m.jd.com/list?orderType=waitReceipt&orderListType=waitReceipt"

/**
 * 京东快递服务站官方身份码（convenient-h5.jd.com/identityCode）视图优化脚本：
 * - 严格限定仅作用于官方 https://convenient-h5.jd.com/identityCode，绝不干扰 plogin.m.jd.com 登录页；
 * - 保留官方 Vue #root 在屏外运行（完整维持官方 /generateIdentityCode 鉴权、CODE128 条码生成与 20 分钟自动刷新）；
 * - 将官方默认 90° 旋转的 .qr-box.plus 实时投影为适合半屏弹窗的纯白水平条码卡，支持点击旋转放大/还原。
 */
internal const val JD_IDENTITY_ENHANCER_JS = """
(function(){
  'use strict';
  if (window.top !== window || location.origin !== 'https://convenient-h5.jd.com' || location.pathname !== '/identityCode') return;
  if (window.__yuJdIdentitySync) { window.__yuJdIdentitySync(); return; }
  var source = document.getElementById('root');
  if (!source) return;
  var installed = false, expanded = false, lastSig = '';
  var mount, content, phoneEl, barcodeEl, codeTextEl, expiryEl, hintEl;

  function ensureMounted() {
    if (installed) return;
    installed = true;
    var style = document.createElement('style');
    style.id = 'yu-jd-identity-style';
    style.textContent = [
      'html,body{margin:0!important;padding:0!important;background:#fff!important;overflow-x:hidden!important;}',
      '#root{position:fixed!important;left:-20000px!important;top:0!important;width:100vw!important;pointer-events:none!important;visibility:hidden!important;}',
      '#yu-jd-identity{box-sizing:border-box;width:100%;min-height:100vh;padding:18px 16px 20px;background:#fff;color:#1D1D1F;font:14px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif;display:flex;align-items:center;justify-content:center;overflow:hidden;}',
      '#yu-jd-identity *{box-sizing:border-box;}',
      '#yu-jd-content{width:100%;text-align:center;transition:transform .24s ease;transform-origin:50% 50%;}',
      '.yu-jd-phone{font-size:16px;font-weight:700;line-height:24px;color:#1D1D1F;margin:0 0 12px;}',
      '.yu-jd-barcode{display:block;width:100%;padding:12px 10px;background:#fff;border:1px solid #ECEEF2;border-radius:12px;cursor:pointer;}',
      '.yu-jd-barcode svg{display:block;width:100%;height:96px;}',
      '.yu-jd-code{font-size:13px;letter-spacing:1.2px;color:#3C4043;margin:10px 0 0;font-variant-numeric:tabular-nums;}',
      '.yu-jd-expiry{font-size:12px;line-height:18px;color:#697386;margin:6px 0 0;}',
      '.yu-jd-hint{font-size:11px;line-height:16px;color:#0F8A5F;margin:8px 0 0;font-weight:500;}'
    ].join('');
    document.head.appendChild(style);
    source.setAttribute('aria-hidden', 'true');

    mount = document.createElement('main');
    mount.id = 'yu-jd-identity';
    content = document.createElement('div');
    content.id = 'yu-jd-content';
    phoneEl = document.createElement('p');
    phoneEl.className = 'yu-jd-phone';
    barcodeEl = document.createElement('div');
    barcodeEl.className = 'yu-jd-barcode';
    barcodeEl.setAttribute('role', 'button');
    barcodeEl.setAttribute('aria-label', '点击旋转放大身份码');
    codeTextEl = document.createElement('p');
    codeTextEl.className = 'yu-jd-code';
    expiryEl = document.createElement('p');
    expiryEl.className = 'yu-jd-expiry';
    hintEl = document.createElement('p');
    hintEl.className = 'yu-jd-hint';
    hintEl.textContent = '点击条码可旋转放大，方便驿站扫码枪识别';
    content.append(phoneEl, barcodeEl, codeTextEl, expiryEl, hintEl);
    mount.appendChild(content);
    document.body.appendChild(mount);

    function applyZoom() {
      if (!expanded) {
        content.style.transform = '';
        hintEl.textContent = '点击条码可旋转放大，方便驿站扫码枪识别';
        return;
      }
      var vw = Math.max(240, window.innerWidth - 24);
      var vh = Math.max(240, window.innerHeight - 24);
      var cw = content.offsetWidth || vw;
      var ch = content.offsetHeight || 200;
      var scale = Math.min(vh / cw, vw / ch, 1.45);
      content.style.transform = 'rotate(90deg) scale(' + scale.toFixed(3) + ')';
      hintEl.textContent = '再次点击还原水平视图';
    }

    content.addEventListener('click', function(){
      expanded = !expanded;
      applyZoom();
    });
    window.addEventListener('resize', applyZoom);
  }

  function syncFromOfficialDom() {
    var svg = source.querySelector('.qr svg');
    var busy = !!source.querySelector('.van-loading');
    var hasBars = svg && svg.querySelectorAll('rect').length > 10;
    if (!hasBars || busy) return;
    ensureMounted();
    var pEl = source.querySelector('.font-18');
    var cEl = source.querySelector('.font-12');
    var noteEl = source.querySelector('.content-right > div');
    var rawPhone = pEl ? (pEl.textContent || '').trim() : '';
    var rawCode = cEl ? (cEl.textContent || '').trim() : '';
    var sig = svg.outerHTML + '|' + rawPhone + '|' + rawCode;
    if (sig !== lastSig) {
      lastSig = sig;
      phoneEl.textContent = rawPhone.replace(/(1\d{2})\d{4}(\d{4})/g, '${'$'}1****${'$'}2');
      phoneEl.style.display = rawPhone ? '' : 'none';
      barcodeEl.replaceChildren(svg.cloneNode(true));
      codeTextEl.textContent = rawCode;
      codeTextEl.style.display = rawCode ? '' : 'none';
    }
    var noteText = noteEl ? (noteEl.textContent || '').trim() : '';
    expiryEl.textContent = /分钟.*更新/.test(noteText) ? noteText : '每20分钟自动更新';
  }

  window.__yuJdIdentitySync = syncFromOfficialDom;

  try {
    var observer = new MutationObserver(function(){ syncFromOfficialDom(); });
    observer.observe(source, { childList: true, subtree: true, attributes: true, characterData: true });
  } catch (e) {}

  var tries = 0;
  var timer = setInterval(function(){
    syncFromOfficialDom();
    if (++tries >= 25) clearInterval(timer);
  }, 400);
  syncFromOfficialDom();
})();
"""

/**
 * 集中身份码三段式固定画框弹窗：
 * - 第 1 层（极简顶栏）：标题「身份码」+ 自动提亮状态胶囊 + 独立圆角刷新/关闭按钮；
 * - 第 2 层（平台切换栏）：四平台等宽胶囊（真实原生 App 图标），切换时固定画框零抖动；
 * - 核心视口：纯白固定高度画框（深色模式下锁定 #FFFFFF 并禁用 WebView 算法反色）；
 * - 第 3 层（统一底部工具栏）：「切换账号 · 亮码偏好」+ 动态「打开 XX App ›」直达入口；
 * - 弹窗内二级面板：「亮码偏好」（点击直跳官方 App、自动提亮开关、拼多多内嵌模式、平台排序与显隐）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdentityCodeSheet(
    selectedPlatform: IdentityPlatform,
    prefs: IdentityCodePrefs,
    sessionClearedVersions: Map<IdentityPlatform, Int>,
    onSelectPlatform: (IdentityPlatform) -> Unit,
    onReorderPlatforms: (List<IdentityPlatform>) -> Unit,
    onToggleVisibility: (IdentityPlatform) -> Unit,
    onConfirmPddWebRisk: () -> Unit,
    onSetPddWebMode: (Boolean) -> Unit,
    onSetAutoBrighten: (Boolean) -> Unit = {},
    onSetDirectJumpApp: (Boolean) -> Unit = {},
    onLogoutPlatform: (IdentityPlatform) -> Unit,
    onHydrateCookies: suspend (IdentityPlatform) -> Unit = {},
    onSyncLiveSession: (IdentityPlatform) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showPrefPanel by rememberSaveable { mutableStateOf(false) }
    var showPddRiskDialog by rememberSaveable { mutableStateOf(false) }
    var pendingLogoutPlatform by remember { mutableStateOf<IdentityPlatform?>(null) }
    var reloadTrigger by remember { mutableIntStateOf(0) }

    val visiblePlatforms = prefs.visiblePlatforms()
    val effectivePlatform = if (selectedPlatform in visiblePlatforms) {
        selectedPlatform
    } else {
        visiblePlatforms.first()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SageBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        sheetGesturesEnabled = false,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        IdentitySheetWindowEffect(
            enabled = prefs.autoBrighten,
            targetBrightness = TARGET_SCAN_BRIGHTNESS,
        )

        val density = LocalDensity.current
        val isImeVisible = WindowInsets.ime.getBottom(density) > 0

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(
                        top = if (isImeVisible) 8.dp else 14.dp,
                        bottom = if (isImeVisible) 8.dp else 12.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 8.dp else 10.dp),
            ) {
                // 第 1 层：极简顶栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isImeVisible) "${effectivePlatform.shortLabel}登录 / 身份码" else "身份码",
                            fontSize = if (isImeVisible) 16.sp else 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = InkDark,
                        )
                        if (!isImeVisible) {
                            Row(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(if (prefs.autoBrighten) BrandGreenSoft else ParcelSegmentedTrack)
                                    .clickable { onSetAutoBrighten(!prefs.autoBrighten) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                if (prefs.autoBrighten) {
                                    Icon(
                                        imageVector = Icons.Outlined.WbSunny,
                                        contentDescription = null,
                                        tint = ParcelPrimaryInk,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                                Text(
                                    text = if (prefs.autoBrighten) "已提亮" else "未提亮",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (prefs.autoBrighten) ParcelPrimaryInk else InkGray,
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SheetCircleActionButton(
                            onClick = { reloadTrigger++ },
                            contentDescription = "刷新身份码",
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                tint = InkMid,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        SheetCircleActionButton(
                            onClick = onDismiss,
                            contentDescription = "关闭身份码面板",
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                tint = InkMid,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }

                // 第 2 层：四平台切换胶囊栏（软键盘弹出时自动收起，确保登录按钮完全可见）
                if (!isImeVisible) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        visiblePlatforms.forEach { platform ->
                            val selected = platform == effectivePlatform
                            val tone = platform.serviceTone
                            val tabShape = Capsule()
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(tabShape)
                                    .background(if (selected) tone.container else CardWhite)
                                    .border(
                                        width = if (selected) 1.dp else 0.5.dp,
                                        color = if (selected) tone.glyph.copy(alpha = 0.28f) else ParcelSubtleBorder,
                                        shape = tabShape,
                                    )
                                    .clickable { onSelectPlatform(platform) }
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            ) {
                                ParcelBrandIcon(
                                    brand = platform.parcelBrand,
                                    size = 16.dp,
                                    corner = 4.5.dp,
                                    contentDescription = platform.shortLabel,
                                    alpha = if (selected) 1f else 0.85f,
                                )
                                Text(
                                    text = platform.shortLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) tone.glyph else InkMid,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 核心视口：纯白固定高度亮码画框（四平台零跳动）
                val sessionVer = sessionClearedVersions[effectivePlatform] ?: 0
                val hydrateToken = "${effectivePlatform.id}_$sessionVer"
                var hydratedToken by remember { mutableStateOf("") }
                LaunchedEffect(hydrateToken) {
                    runCatching { onHydrateCookies(effectivePlatform) }
                    hydratedToken = hydrateToken
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    val frameHeight = if (isImeVisible) {
                        (maxHeight - 8.dp).coerceIn(180.dp, 380.dp).coerceAtMost(maxHeight)
                    } else {
                        (maxHeight - 56.dp).coerceIn(320.dp, 450.dp).coerceAtMost(maxHeight)
                    }

                    PureWhiteFixedFrame(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(frameHeight),
                    ) {
                        if (hydratedToken != hydrateToken) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.5.dp,
                                    color = BrandGreen,
                                )
                            }
                        } else {
                            when (effectivePlatform) {
                                IdentityPlatform.CAINIAO -> CainiaoIdentityFrameContent(
                                    sessionVersion = sessionVer,
                                    reloadTrigger = reloadTrigger,
                                    onSyncLiveSession = onSyncLiveSession,
                                )
                                IdentityPlatform.TAOBAO -> IsolatedIdentityWebView(
                                    platform = IdentityPlatform.TAOBAO,
                                    initialUrl = TAOBAO_IDENTITY_URL,
                                    reloadKey = reloadTrigger * 100 + sessionVer,
                                    clearStorageOnInit = sessionVer > 0,
                                    onSyncLiveSession = onSyncLiveSession,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                IdentityPlatform.PDD -> PddIdentityFrameContent(
                                    useEmbeddedWeb = prefs.pddUseEmbeddedWeb,
                                    riskAcknowledged = prefs.pddWebRiskAcknowledged,
                                    sessionVersion = sessionVer,
                                    reloadTrigger = reloadTrigger,
                                    onRequestEmbeddedWebMode = {
                                        if (prefs.pddWebRiskAcknowledged) {
                                            onSetPddWebMode(true)
                                        } else {
                                            showPddRiskDialog = true
                                        }
                                    },
                                    onSyncLiveSession = onSyncLiveSession,
                                )
                                IdentityPlatform.JD -> IsolatedIdentityWebView(
                                    platform = IdentityPlatform.JD,
                                    initialUrl = JD_WEB_IDENTITY_URL,
                                    reloadKey = reloadTrigger * 100 + sessionVer,
                                    clearStorageOnInit = sessionVer > 0,
                                    pageEnhancerJs = JD_IDENTITY_ENHANCER_JS,
                                    onSyncLiveSession = onSyncLiveSession,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }

                // 第 3 层：统一底部工具栏
                if (!isImeVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "切换账号",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkMid,
                                modifier = Modifier
                                    .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                                    .clickable { pendingLogoutPlatform = effectivePlatform }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                            Text("·", fontSize = 12.sp, color = InkGray)
                            Text(
                                text = "偏好设置",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = InkMid,
                                modifier = Modifier
                                    .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                                    .clickable { showPrefPanel = true }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }

                        val openAppLabel = when (effectivePlatform) {
                            IdentityPlatform.TAOBAO -> "打开淘宝 App ›"
                            IdentityPlatform.PDD -> "打开拼多多 ›"
                            IdentityPlatform.CAINIAO -> "打开菜鸟 ›"
                            IdentityPlatform.JD -> "打开京东 ›"
                        }
                        Text(
                            text = openAppLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ParcelPrimaryInk,
                            modifier = Modifier
                                .clip(RoundedRectangle(8.dp, RoundedCornerStyle.Continuous))
                                .clickable { IdentityDeepLinks.openPlatform(context, effectivePlatform) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // 弹窗内二级滑出面板：亮码偏好
            androidx.compose.animation.AnimatedVisibility(
                visible = showPrefPanel && !isImeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.matchParentSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x470F172A))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { showPrefPanel = false },
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showPrefPanel && !isImeVisible,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it }),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                IdentityPrefOverlayPanel(
                    prefs = prefs,
                    onSetDirectJumpApp = onSetDirectJumpApp,
                    onSetAutoBrighten = onSetAutoBrighten,
                    onTogglePddWebMode = { enable ->
                        if (enable && !prefs.pddWebRiskAcknowledged) {
                            showPddRiskDialog = true
                        } else {
                            onSetPddWebMode(enable)
                        }
                    },
                    onReorderPlatforms = onReorderPlatforms,
                    onToggleVisibility = onToggleVisibility,
                    onClose = { showPrefPanel = false },
                )
            }
        }
    }

    // 拼多多内嵌 WebView 首次开启防互踢警告弹窗
    if (showPddRiskDialog) {
        AlertDialog(
            onDismissRequest = { showPddRiskDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = IdentityPlatform.PDD.serviceTone.glyph,
                )
            },
            title = {
                Text("拼多多账号互踢风险提示", fontWeight = FontWeight.Bold, color = InkDark)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "拼多多网页端与手机客户端存在登录态互斥机制，直接在内嵌网页登录主力账号可能导致拼多多官方 App 被顶下线。",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = InkDark,
                    )
                    Text(
                        text = "推荐替代方案：\n1. 直接使用「一键跳转官方 App」亮码（零互踢风险）；\n2. 或注册拼多多小号并在官方「号码管理」中关联主力收件手机号后再登录内嵌网页。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = InkMid,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPddRiskDialog = false
                        onConfirmPddWebRisk()
                    }
                ) {
                    Text("已知晓，开启内嵌网页")
                }
            },
            dismissButton = {
                Button(
                    onClick = {
                        showPddRiskDialog = false
                        onSetPddWebMode(false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
                ) {
                    Text("保持跳转官方 App")
                }
            },
            containerColor = CardWhite,
        )
    }

    // 单平台切换账号 / 退出登录确认弹窗
    pendingLogoutPlatform?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingLogoutPlatform = null },
            title = { Text("切换「${target.shortLabel}」网页账号", fontWeight = FontWeight.Bold, color = InkDark) },
            text = {
                Text(
                    text = "将清除本机「${target.shortLabel}」对应域名下的 Cookie 与网页缓存并重新登录，不会影响其他电商平台或课表账号。",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = InkMid,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val p = target
                        pendingLogoutPlatform = null
                        onLogoutPlatform(p)
                    }
                ) {
                    Text("确认切换", color = ParcelPrimaryInk, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLogoutPlatform = null }) {
                    Text("取消", color = InkMid)
                }
            },
            containerColor = CardWhite,
        )
    }
}

@Composable
private fun SheetCircleActionButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(CardWhite)
            .border(0.5.dp, ParcelSubtleBorder, CircleShape)
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * 身份码面板窗口副作用：
 * - [enabled] 为 true 时提升屏幕亮度至 [targetBrightness]，关闭开关/切后台/关闭面板立即恢复；
 * - 始终为 ModalBottomSheet Dialog Window 设置 `SOFT_INPUT_ADJUST_RESIZE` 防止键盘遮挡验证码登录按钮。
 */
@Composable
private fun IdentitySheetWindowEffect(
    enabled: Boolean,
    targetBrightness: Float,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(context, view, lifecycleOwner, enabled) {
        val activityWindow: Window? = context.findActivity()?.window
        val dialogWindow: Window? = (view.parent as? DialogWindowProvider)?.window
        val originalActivityBrightness = activityWindow?.attributes?.screenBrightness
        val originalDialogBrightness = dialogWindow?.attributes?.screenBrightness
        val originalDialogSoftInputMode = dialogWindow?.attributes?.softInputMode

        dialogWindow?.let { win ->
            @Suppress("DEPRECATION")
            win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        fun applyBrightness() {
            if (!enabled) return
            activityWindow?.let { win ->
                val cur = win.attributes.screenBrightness
                if (cur < targetBrightness) {
                    win.attributes = win.attributes.apply { screenBrightness = targetBrightness }
                }
            }
            dialogWindow?.let { win ->
                val cur = win.attributes.screenBrightness
                if (cur < targetBrightness) {
                    win.attributes = win.attributes.apply { screenBrightness = targetBrightness }
                }
            }
        }

        fun restoreBrightness() {
            if (activityWindow != null && originalActivityBrightness != null) {
                activityWindow.attributes = activityWindow.attributes.apply {
                    screenBrightness = originalActivityBrightness
                }
            }
            if (dialogWindow != null && originalDialogBrightness != null) {
                dialogWindow.attributes = dialogWindow.attributes.apply {
                    screenBrightness = originalDialogBrightness
                }
            }
        }

        applyBrightness()

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> applyBrightness()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> restoreBrightness()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            restoreBrightness()
            if (dialogWindow != null && originalDialogSoftInputMode != null) {
                dialogWindow.setSoftInputMode(originalDialogSoftInputMode)
            }
        }
    }
}

/**
 * 深色模式安全的纯白固定画框：无论亮/暗色主题，背景始终锁定 `#FFFFFF` 纯白。
 */
@Composable
private fun PureWhiteFixedFrame(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val frameShape = RoundedRectangle(18.dp, RoundedCornerStyle.Continuous)
    Column(
        modifier = modifier
            .clip(frameShape)
            .background(PureQrCanvasWhite)
            .border(1.dp, QrFrameBorder, frameShape),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun CainiaoIdentityFrameContent(
    sessionVersion: Int,
    reloadTrigger: Int,
    onSyncLiveSession: (IdentityPlatform) -> Unit,
) {
    val context = LocalContext.current
    val appInstalled = remember(context) { isAppInstalled(context, IdentityPlatform.CAINIAO.appPackageName) }
    var forceEmbeddedWeb by rememberSaveable { mutableStateOf(!appInstalled) }
    var showFallbackToast by remember(appInstalled) { mutableStateOf(!appInstalled) }

    LaunchedEffect(appInstalled) {
        if (!appInstalled) {
            forceEmbeddedWeb = true
            showFallbackToast = true
            delay(2400L)
            showFallbackToast = false
        }
    }

    if (appInstalled && !forceEmbeddedWeb) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ParcelBrandIcon(
                brand = IdentityPlatform.CAINIAO.parcelBrand,
                size = 64.dp,
                corner = 18.dp,
                contentDescription = IdentityPlatform.CAINIAO.label,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "菜鸟官方身份码直达",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PureQrCanvasInk,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "检测到已安装菜鸟 App，优先直达官方身份码页面，响应更快且免重复登录。",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = QrCanvasSubtle,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = { IdentityDeepLinks.openCainiaoIdentityCode(context) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("立即拉起菜鸟身份码", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { forceEmbeddedWeb = true }) {
                Text("改用内嵌网页身份码", fontSize = 13.sp, color = BrandGreen)
            }
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            IsolatedIdentityWebView(
                platform = IdentityPlatform.CAINIAO,
                initialUrl = CAINIAO_WEB_IDENTITY_URL,
                reloadKey = reloadTrigger * 100 + sessionVersion,
                clearStorageOnInit = sessionVersion > 0,
                onSyncLiveSession = onSyncLiveSession,
                modifier = Modifier.fillMaxSize(),
            )
            AnimatedVisibility(
                visible = showFallbackToast,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(Capsule())
                        .background(Color(0xD60F172A))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "未安装菜鸟 App，已自动回退官方网页码",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun PddIdentityFrameContent(
    useEmbeddedWeb: Boolean,
    riskAcknowledged: Boolean,
    sessionVersion: Int,
    reloadTrigger: Int,
    onRequestEmbeddedWebMode: () -> Unit,
    onSyncLiveSession: (IdentityPlatform) -> Unit,
) {
    val context = LocalContext.current
    var showPackagesPage by rememberSaveable { mutableStateOf(false) }

    if (!useEmbeddedWeb || !riskAcknowledged) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ParcelBrandIcon(
                brand = IdentityPlatform.PDD.parcelBrand,
                size = 64.dp,
                corner = 18.dp,
                contentDescription = IdentityPlatform.PDD.label,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "拼多多 / 多多买菜取件码",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = PureQrCanvasInk,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "推荐使用「一键跳转官方 App」查看取件身份码，避免网页登录与客户端互踢。",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = QrCanvasSubtle,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { IdentityDeepLinks.openPinduoduoPickup(context) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedRectangle(14.dp, RoundedCornerStyle.Continuous),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("一键跳转拼多多取件页", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedRectangle(12.dp, RoundedCornerStyle.Continuous))
                    .background(QrCanvasSurfaceHint)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = BrandGreen,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "副号用户可开启内嵌网页码，免切换直接亮码",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = QrCanvasSubtle,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onRequestEmbeddedWebMode) {
                Text("开启内嵌网页身份码（建议副号）", fontSize = 12.5.sp, color = BrandGreen)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            // 极简顶部切换条（身份码 / 查包裹）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .background(Color(0xFFF8FAFC))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (showPackagesPage) "多多驿站包裹列表" else "每10分钟自动更新",
                    fontSize = 11.sp,
                    color = QrCanvasSubtle,
                )
                Text(
                    text = if (showPackagesPage) "切换身份码" else "查看驿站包裹",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandGreen,
                    modifier = Modifier
                        .clip(RoundedRectangle(6.dp, RoundedCornerStyle.Continuous))
                        .clickable { showPackagesPage = !showPackagesPage }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = QrFrameBorder)
            IsolatedIdentityWebView(
                platform = IdentityPlatform.PDD,
                initialUrl = if (showPackagesPage) PDD_WEB_PACKAGES_URL else PDD_WEB_PICKUP_URL,
                reloadKey = reloadTrigger * 100 + sessionVersion,
                clearStorageOnInit = sessionVersion > 0,
                onSyncLiveSession = onSyncLiveSession,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

@Composable
private fun IdentityPrefOverlayPanel(
    prefs: IdentityCodePrefs,
    onSetDirectJumpApp: (Boolean) -> Unit,
    onSetAutoBrighten: (Boolean) -> Unit,
    onTogglePddWebMode: (Boolean) -> Unit,
    onReorderPlatforms: (List<IdentityPlatform>) -> Unit,
    onToggleVisibility: (IdentityPlatform) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(CardWhite)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "偏好设置",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭偏好设置",
                    tint = InkMid,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        PrefToggleRow(
            title = "点击平台直接跳转官方 App",
            subtitle = "开启后点击首页图标不再展开内嵌码",
            checked = prefs.directJumpApp,
            onCheckedChange = onSetDirectJumpApp,
        )
        HorizontalDivider(thickness = 0.5.dp, color = ParcelSubtleBorder)

        PrefToggleRow(
            title = "亮码自动提亮屏幕",
            subtitle = "提高驿站扫码枪识别成功率",
            checked = prefs.autoBrighten,
            onCheckedChange = onSetAutoBrighten,
        )
        HorizontalDivider(thickness = 0.5.dp, color = ParcelSubtleBorder)

        PrefToggleRow(
            title = "拼多多使用内嵌网页码",
            subtitle = "仅推荐副号开启，避免主力拼多多 App 互踢",
            checked = prefs.pddUseEmbeddedWeb && prefs.pddWebRiskAcknowledged,
            onCheckedChange = onTogglePddWebMode,
        )

        PlatformOrderEditorCard(
            prefs = prefs,
            onReorder = onReorderPlatforms,
            onToggleVisibility = onToggleVisibility,
        )
    }
}

@Composable
private fun PrefToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = InkGray,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = BrandGreen),
        )
    }
}

@Composable
private fun PlatformOrderEditorCard(
    prefs: IdentityCodePrefs,
    onReorder: (List<IdentityPlatform>) -> Unit,
    onToggleVisibility: (IdentityPlatform) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
            .background(SageBg)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "平台排序与显隐",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkGray,
            )
            Text(
                text = "按住左侧拖拽",
                fontSize = 11.sp,
                color = InkGray,
            )
        }
        ParcelPlatformReorderList(
            prefs = prefs,
            onReorder = onReorder,
            onToggleVisibility = onToggleVisibility,
            rowContainerColor = Color.Transparent,
            showDividers = false,
            horizontalPadding = 4.dp,
        )
    }
}

/**
 * 隔离站点且强制纯白底色的安全内嵌 WebView：
 * - 禁用系统深色算法自动反色，确保条码/二维码始终白底黑码；
 * - 严格限制仅加载目标平台官方 HTTPS 域名，拦截未知第三方请求与自定义协议报错；
 * - 每次页面跳转前与加载后自动执行跨站 Cookie 桥接与双向会话同步。
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun IsolatedIdentityWebView(
    platform: IdentityPlatform,
    initialUrl: String,
    reloadKey: Int,
    allowedRootDomains: Collection<String> = platform.toEcommercePlatform().allowedRootDomains,
    clearStorageOnInit: Boolean = false,
    pageEnhancerJs: String? = null,
    onSyncLiveSession: (IdentityPlatform) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    key(platform, initialUrl, reloadKey) {
        var loading by remember { mutableStateOf(true) }
        var hasFinishedFirstLoad by remember { mutableStateOf(false) }
        var loadProgress by remember { mutableIntStateOf(0) }
        var loadError by remember { mutableStateOf<String?>(null) }

        Box(
            modifier = modifier.background(PureQrCanvasWhite),
        ) {
            val webView = remember {
                WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(android.graphics.Color.WHITE)
                    if (clearStorageOnInit) {
                        clearCache(true)
                        clearHistory()
                    }
                    isVerticalScrollBarEnabled = true
                    var lastTapAtMs = 0L
                    var touchDownX = 0f
                    var touchDownY = 0f
                    val tapSlopPx = android.view.ViewConfiguration.get(context).scaledTouchSlop
                    setOnTouchListener { v, event ->
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        when (event.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                                touchDownX = event.x
                                touchDownY = event.y
                            }
                            android.view.MotionEvent.ACTION_UP -> {
                                if (kotlin.math.abs(event.x - touchDownX) <= tapSlopPx &&
                                    kotlin.math.abs(event.y - touchDownY) <= tapSlopPx
                                ) {
                                    lastTapAtMs = System.currentTimeMillis()
                                }
                            }
                        }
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
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            isAlgorithmicDarkeningAllowed = false
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            @Suppress("DEPRECATION")
                            forceDark = WebSettings.FORCE_DARK_OFF
                        }
                    }
                    runCatching {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val rawUrl = request.url?.toString() ?: return true
                            val ecom = platform.toEcommercePlatform()
                            val onLoginPage = view.url?.lowercase()?.contains("login") == true
                            val now = System.currentTimeMillis()
                            val userInitiated = request.hasGesture() || (lastTapAtMs > 0L && (now - lastTapAtMs) <= 3_000L)
                            return when (
                                val decision = WebLoginNavigationPolicy.decide(
                                    rawUrl = rawUrl,
                                    allowedRootDomains = allowedRootDomains,
                                    allowedAppSchemes = ecom.allowedAppSchemes,
                                    allowedAppPackages = ecom.allowedAppPackages,
                                    officialAppLabel = ecom.appDisplayName,
                                    authReady = !onLoginPage,
                                    userInitiated = userInitiated,
                                )
                            ) {
                                WebLoginNavigationAction.AllowInWebView -> {
                                    if (!WebLoginNavigationPolicy.isAppJumpIntermediateUrl(rawUrl)) {
                                        lastTapAtMs = 0L
                                    }
                                    IdentityWebCookieSync.applyBridgeSync(platform)
                                    false
                                }
                                is WebLoginNavigationAction.UpgradeToHttps -> {
                                    if (!WebLoginNavigationPolicy.isAppJumpIntermediateUrl(decision.httpsUrl)) {
                                        lastTapAtMs = 0L
                                    }
                                    IdentityWebCookieSync.applyBridgeSync(platform)
                                    view.loadUrl(decision.httpsUrl)
                                    true
                                }
                                is WebLoginNavigationAction.LaunchOfficialApp -> {
                                    lastTapAtMs = 0L
                                    val launched = launchAllowedOfficialAppIntent(
                                        context = context,
                                        rawUrl = decision.uriString,
                                        allowedSchemes = ecom.allowedAppSchemes,
                                        allowedPackages = ecom.allowedAppPackages,
                                    )
                                    if (!launched && onLoginPage) {
                                        loading = false
                                        loadError = "未检测到${decision.appLabel} App，请点击下方重新加载并使用手机号验证码登录"
                                    }
                                    true
                                }
                                is WebLoginNavigationAction.BlockUnsupportedRedirect -> {
                                    if (decision.shouldRecoverLoginPage && onLoginPage) {
                                        loading = false
                                        loadError = decision.reason
                                    }
                                    true
                                }
                                WebLoginNavigationAction.IgnoreSilently -> true
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            IdentityWebCookieSync.applyBridgeSync(platform)
                            loading = true
                            loadError = null
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            if (pageEnhancerJs != null && view != null) {
                                view.evaluateJavascript(pageEnhancerJs, null)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                            hasFinishedFirstLoad = true
                            if (pageEnhancerJs != null && view != null) {
                                view.evaluateJavascript(pageEnhancerJs, null)
                            }
                            onSyncLiveSession(platform)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                loading = false
                                hasFinishedFirstLoad = true
                                loadError = "页面加载失败，请检查网络连接或点击右上角刷新重试"
                            }
                        }
                    }
                    IdentityWebCookieSync.applyBridgeSync(platform)
                    loadUrl(initialUrl)
                }
            }

            DisposableEffect(webView) {
                onDispose {
                    webView.stopLoading()
                    webView.destroy()
                }
            }

            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize(),
            )

            if (loading && !hasFinishedFirstLoad) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PureQrCanvasWhite),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp,
                            color = BrandGreen,
                        )
                        Text("正在加载官方身份码…", fontSize = 12.sp, color = QrCanvasSubtle)
                    }
                }
            } else if (loading || loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { (loadProgress.coerceIn(5, 100)) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter),
                    color = BrandGreen,
                    trackColor = QrCanvasSurfaceHint,
                )
            }

            loadError?.let { err ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PureQrCanvasWhite)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(err, fontSize = 13.sp, color = QrCanvasSubtle, textAlign = TextAlign.Center)
                        OutlinedButton(onClick = { loadError = null; loading = true; webView.reload() }) {
                            Text("重新加载", fontSize = 13.sp, color = BrandGreen)
                        }
                    }
                }
            }
        }
    }
}

internal fun isAllowedOfficialDomain(uri: Uri, allowedRootDomains: Collection<String>): Boolean {
    val host = uri.host?.lowercase() ?: return false
    return allowedRootDomains.any { root ->
        val clean = root.lowercase().trimStart('.')
        host == clean || host.endsWith(".$clean")
    }
}

object IdentityDeepLinks {

    fun openPlatform(context: Context, platform: IdentityPlatform) {
        when (platform) {
            IdentityPlatform.CAINIAO -> openCainiaoIdentityCode(context)
            IdentityPlatform.TAOBAO -> openTaobaoApp(context)
            IdentityPlatform.PDD -> openPinduoduoPickup(context)
            IdentityPlatform.JD -> openJdParcels(context)
        }
    }

    /**
     * 仅在目标平台官方 App 已安装时直接拉起对应页面；未安装返回 false 供调用方平滑回退内嵌身份码。
     */
    fun openPlatformAppIfInstalled(context: Context, platform: IdentityPlatform): Boolean {
        if (!isAppInstalled(context, platform.appPackageName)) return false
        openPlatform(context, platform)
        return true
    }

    fun openCainiaoIdentityCode(context: Context) {
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("cainiao://desktop/station_code")).apply {
                setPackage(IdentityPlatform.CAINIAO.appPackageName)
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("cainiao://page/identitycode")).apply {
                setPackage(IdentityPlatform.CAINIAO.appPackageName)
            },
            context.packageManager.getLaunchIntentForPackage(IdentityPlatform.CAINIAO.appPackageName),
            Intent(Intent.ACTION_VIEW, Uri.parse(CAINIAO_WEB_IDENTITY_URL)),
        )
        launchFirstResolvable(context, candidates)
    }

    fun openTaobaoApp(context: Context) {
        val taobaoIdentityScheme =
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fmarket.m.taobao.com%2Fapp%2Fcn-yz%2Fmulti-activity%2FauthCode.html"
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(taobaoIdentityScheme)).apply {
                setPackage(IdentityPlatform.TAOBAO.appPackageName)
            },
            context.packageManager.getLaunchIntentForPackage(IdentityPlatform.TAOBAO.appPackageName),
            Intent(Intent.ACTION_VIEW, Uri.parse(TAOBAO_IDENTITY_URL)),
        )
        launchFirstResolvable(context, candidates)
    }

    fun openPinduoduoPickup(context: Context) {
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("pinduoduo://com.xunmeng.pinduoduo/mdkd/package")).apply {
                setPackage(IdentityPlatform.PDD.appPackageName)
            },
            context.packageManager.getLaunchIntentForPackage(IdentityPlatform.PDD.appPackageName),
            Intent(Intent.ACTION_VIEW, Uri.parse(PDD_WEB_PICKUP_URL)),
        )
        launchFirstResolvable(context, candidates)
    }

    fun openJdParcels(context: Context) {
        val jdDeepLink = "openApp.jdMobile://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22orderlist%22%7D"
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(jdDeepLink)).apply {
                setPackage(IdentityPlatform.JD.appPackageName)
            },
            context.packageManager.getLaunchIntentForPackage(IdentityPlatform.JD.appPackageName),
            Intent(Intent.ACTION_VIEW, Uri.parse(JD_WEB_ORDER_URL)),
        )
        launchFirstResolvable(context, candidates)
    }

    private fun launchFirstResolvable(context: Context, candidates: List<Intent?>) {
        for (intent in candidates) {
            if (intent == null) continue
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return
        }
    }
}

private fun isAppInstalled(context: Context, packageName: String): Boolean =
    runCatching { context.packageManager.getLaunchIntentForPackage(packageName) != null }.getOrDefault(false)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
