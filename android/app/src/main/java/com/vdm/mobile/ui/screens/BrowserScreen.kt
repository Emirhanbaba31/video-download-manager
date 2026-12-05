package com.vdm.mobile.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.vdm.mobile.data.DetectedMedia
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.engine.MediaSniffer
import com.vdm.mobile.engine.ProgressParser
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.theme.LocalAetherColors
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicReference

private const val DEFAULT_HOME_URL = "https://www.google.com"

/**
 * Passive multi-frame observer injected at document-start (runs in main frame AND cross-origin iframes).
 * Never modifies requests or clicks anything; only reads Content-Type / manifest prefix of responses
 * the player already received, plus <video> dimensions and EME/DRM presence.
 */
private const val MULTI_FRAME_SNIFFER_JS = """
(function() {
  if (window.__vdmSnifferV2) return;
  window.__vdmSnifferV2 = true;

  var drmDetected = false;
  var sent = {};

  function postHit(payload) {
    try {
      if (!payload || !payload.url) return;
      if (payload.url.indexOf('http://') !== 0 && payload.url.indexOf('https://') !== 0) return;
      var key = payload.url + '|' + (payload.contentType || '') + '|' + (payload.res || '') + '|' + (payload.drm ? '1' : '0');
      if (sent[key]) return;
      sent[key] = true;
      payload.referer = location.href || '';
      payload.origin = location.origin && location.origin !== 'null' ? location.origin : '';
      payload.title = (document && document.title) ? document.title : '';
      var json = JSON.stringify(payload);
      if (window.VdmBridge && typeof window.VdmBridge.postMessage === 'function') {
        window.VdmBridge.postMessage(json);
      } else if (window.VdmSniffer && typeof window.VdmSniffer.onMediaJson === 'function') {
        window.VdmSniffer.onMediaJson(json);
      }
    } catch (e) {}
  }

  function looksInteresting(ct, url) {
    var c = (ct || '').toLowerCase();
    var u = (url || '').toLowerCase();
    if (c.indexOf('mpegurl') !== -1 || c.indexOf('dash+xml') !== -1 || c.indexOf('video/') === 0 || c.indexOf('audio/') === 0) return true;
    if (u.indexOf('.m3u8') !== -1 || u.indexOf('.mpd') !== -1 || u.indexOf('.mp4') !== -1 || u.indexOf('.webm') !== -1 || u.indexOf('master.txt') !== -1 || u.indexOf('playlist.txt') !== -1) return true;
    return false;
  }

  function isManifestMime(ct) {
    var c = (ct || '').toLowerCase();
    return c.indexOf('mpegurl') !== -1 || c.indexOf('dash+xml') !== -1;
  }

  function maybeInspectText(ct, url) {
    var c = (ct || '').toLowerCase();
    var u = (url || '').toLowerCase();
    return isManifestMime(ct) ||
      c.indexOf('text/plain') === 0 ||
      u.indexOf('.m3u8') !== -1 || u.indexOf('.mpd') !== -1 || u.indexOf('master.txt') !== -1 || u.indexOf('playlist.txt') !== -1;
  }

  // Passive EME/DRM detection
  try {
    if (navigator && typeof navigator.requestMediaKeySystemAccess === 'function') {
      var origEme = navigator.requestMediaKeySystemAccess.bind(navigator);
      navigator.requestMediaKeySystemAccess = function(ks, cfg) {
        drmDetected = true;
        return origEme(ks, cfg);
      };
    }
  } catch (e) {}

  // Passive fetch response observer (uses clone(), zero extra network requests)
  try {
    if (typeof window.fetch === 'function') {
      var origFetch = window.fetch;
      window.fetch = function(input, init) {
        var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
        var p = origFetch.apply(this, arguments);
        try {
          p.then(function(resp) {
            if (!resp) return;
            var finalUrl = resp.url || reqUrl;
            var ct = (resp.headers && resp.headers.get('content-type')) || '';
            var cl = parseInt((resp.headers && resp.headers.get('content-length')) || '0', 10) || 0;
            if (maybeInspectText(ct, finalUrl) && ((cl > 0 && cl < 524288) || isManifestMime(ct))) {
              try {
                resp.clone().text().then(function(txt) {
                  var prefix = (txt || '').slice(0, 4096);
                  if (prefix.indexOf('#EXTM3U') !== -1 || prefix.indexOf('<MPD') !== -1 || looksInteresting(ct, finalUrl)) {
                    postHit({ url: finalUrl, contentType: ct, bodyPrefix: prefix, size: cl, drm: drmDetected });
                  }
                }).catch(function() {});
              } catch (e) {}
            } else if (looksInteresting(ct, finalUrl)) {
              postHit({ url: finalUrl, contentType: ct, size: cl, drm: drmDetected });
            }
          }).catch(function() {});
        } catch (e) {}
        return p;
      };
    }
  } catch (e) {}

  // Passive XMLHttpRequest observer
  try {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__vdmUrl = (typeof url === 'string') ? url : '';
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      try {
        xhr.addEventListener('load', function() {
          try {
            var finalUrl = xhr.responseURL || xhr.__vdmUrl || '';
            if (!finalUrl) return;
            var ct = xhr.getResponseHeader('Content-Type') || '';
            var cl = parseInt(xhr.getResponseHeader('Content-Length') || '0', 10) || 0;
            var prefix = '';
            if ((!xhr.responseType || xhr.responseType === 'text') && typeof xhr.responseText === 'string' && xhr.responseText.length < 524288) {
              prefix = xhr.responseText.slice(0, 4096);
            }
            if (prefix.indexOf('#EXTM3U') !== -1 || prefix.indexOf('<MPD') !== -1 || looksInteresting(ct, finalUrl)) {
              postHit({ url: finalUrl, contentType: ct, bodyPrefix: prefix, size: cl, drm: drmDetected });
            }
          } catch (e) {}
        });
      } catch (e) {}
      return origSend.apply(this, arguments);
    };
  } catch (e) {}

  // Passive <video>/<audio>/<source> observer
  function scanDom() {
    try {
      var list = document.querySelectorAll('video, audio, source');
      for (var i = 0; i < list.length; i++) {
        var el = list[i];
        var src = el.currentSrc || el.src || el.getAttribute('src');
        var res = (el.videoHeight && el.videoHeight >= 144) ? (el.videoHeight + 'p') : '';
        var hasKeys = !!(el.mediaKeys);
        if (hasKeys) drmDetected = true;
        if (src && (src.indexOf('http://') === 0 || src.indexOf('https://') === 0)) {
          postHit({ url: src, contentType: el.tagName === 'AUDIO' ? 'audio/mpeg' : 'video/mp4', res: res, drm: drmDetected });
        }
      }
    } catch (e) {}
  }

  document.addEventListener('play', scanDom, true);
  document.addEventListener('loadedmetadata', scanDom, true);
  setTimeout(scanDom, 1500);
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    initialUrl: String,
    pendingUrl: String?,
    detectedMedia: List<DetectedMedia>,
    onUrlChanged: (String) -> Unit,
    onConsumePendingUrl: () -> Unit,
    onMediaDetected: (DetectedMedia) -> Unit,
    onClearDetectedMedia: () -> Unit,
    onDownloadDetected: (DetectedMedia, MediaType) -> Unit,
    onDownloadCurrentPage: (url: String, title: String, userAgent: String, cookieHeader: String, mediaType: MediaType) -> Unit
) {
    val c = LocalAetherColors.current
    val focusManager = LocalFocusManager.current

    val initialTarget = remember { normalizeAddress(pendingUrl ?: initialUrl) }
    var addressInput by remember { mutableStateOf(initialTarget) }
    var currentPageUrl by remember { mutableStateOf(initialTarget) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var showMediaSheet by remember { mutableStateOf(false) }

    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val pageTitleRef = remember { AtomicReference("") }
    val pageUrlRef = remember { AtomicReference(initialTarget) }
    val userAgentRef = remember { AtomicReference("") }

    LaunchedEffect(pendingUrl) {
        if (!pendingUrl.isNullOrBlank()) {
            val target = normalizeAddress(pendingUrl)
            if (target != pageUrlRef.get()) {
                addressInput = target
                currentPageUrl = target
                pageUrlRef.set(target)
                onClearDetectedMedia()
                webViewRef.value?.loadUrl(target)
            }
            onConsumePendingUrl()
        }
    }

    BackHandler(enabled = canGoBack) {
        webViewRef.value?.goBack()
    }

    val navigateTo: (String) -> Unit = { raw ->
        val normalized = normalizeAddress(raw)
        addressInput = normalized
        currentPageUrl = normalized
        pageUrlRef.set(normalized)
        onClearDetectedMedia()
        focusManager.clearFocus()
        webViewRef.value?.loadUrl(normalized)
    }

    val handleBridgeJson: (String) -> Unit = { rawJson ->
        runCatching {
            val obj = JSONObject(rawJson)
            val url = obj.optString("url", "")
            val ct = obj.optString("contentType", "").ifBlank { null }
            val prefix = obj.optString("bodyPrefix", "").ifBlank { null }
            val size = obj.optLong("size", 0L)
            val res = obj.optString("res", "")
            val drm = obj.optBoolean("drm", false)
            val frameTitle = obj.optString("title", "")
            val frameReferer = obj.optString("referer", "").ifBlank { pageUrlRef.get().orEmpty() }
            val frameOrigin = obj.optString("origin", "")

            val hit = MediaSniffer.inspectUrl(
                rawUrl = url,
                contentType = ct,
                bodyPrefix = prefix,
                contentLengthBytes = size,
                resolutionHint = res,
                pageTitle = pageTitleRef.get().ifBlank { frameTitle },
                referer = frameReferer,
                origin = frameOrigin,
                userAgent = userAgentRef.get().orEmpty(),
                isDrmHint = drm
            )
            if (hit != null) {
                val cookie = runCatching {
                    CookieManager.getInstance().getCookie(hit.url).orEmpty()
                }.getOrDefault("")
                onMediaDetected(hit.copy(cookieHeader = cookie))
            }
        }
    }

    val bestDownloadable = remember(detectedMedia) {
        detectedMedia.firstOrNull { !it.isDrmProtected }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(bottom = 86.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact liquid-glass browser toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { webViewRef.value?.goBack() },
                    enabled = canGoBack,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Geri",
                        tint = if (canGoBack) c.textPrimary else c.textMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = { webViewRef.value?.goForward() },
                    enabled = canGoForward,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "İleri",
                        tint = if (canGoForward) c.textPrimary else c.textMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Glass URL Omnibar
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(c.glassStrong)
                        .border(1.dp, c.glassBorder, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = addressInput,
                        onValueChange = { addressInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = c.textPrimary),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = { navigateTo(addressInput) }
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (addressInput.isEmpty()) {
                                    Text(
                                        text = "Site adresi veya arama yaz…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textMuted
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }

                IconButton(
                    onClick = {
                        if (loadProgress in 1..99) {
                            webViewRef.value?.stopLoading()
                        } else {
                            webViewRef.value?.reload()
                        }
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (loadProgress in 1..99) Icons.Rounded.Close else Icons.Rounded.Refresh,
                        contentDescription = "Yenile",
                        tint = c.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                // Always-visible Download / Detected Streams button in top bar
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (detectedMedia.isNotEmpty()) c.accent else c.glassStrong
                        )
                        .border(
                            1.dp,
                            if (detectedMedia.isNotEmpty()) c.accent else c.glassBorder,
                            CircleShape
                        )
                        .clickable { showMediaSheet = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "İndir",
                            tint = if (detectedMedia.isNotEmpty()) c.onAccent else c.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        if (detectedMedia.isNotEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${detectedMedia.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.onAccent
                            )
                        }
                    }
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = c.accent,
                    trackColor = c.surfaceElevated
                )
            }

            // Visible Android WebView with multi-frame passive sniffer
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        @SuppressLint("SetJavaScriptEnabled")
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.setSupportMultipleWindows(false)

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        userAgentRef.set(settings.userAgentString.orEmpty())

                        // Install multi-frame document-start sniffer (works inside cross-origin player iframes!)
                        val hasDocStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                        val hasWebMsg = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                        if (hasWebMsg) {
                            WebViewCompat.addWebMessageListener(
                                this,
                                "VdmBridge",
                                setOf("*")
                            ) { _, message, _, _, _ ->
                                val data = message.data ?: return@addWebMessageListener
                                post { handleBridgeJson(data) }
                            }
                        }
                        if (hasDocStart) {
                            WebViewCompat.addDocumentStartJavaScript(
                                this,
                                MULTI_FRAME_SNIFFER_JS,
                                setOf("*")
                            )
                        }

                        // Fallback JS interface only on older WebViews lacking WebMessageListener
                        if (!hasWebMsg) {
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onMediaJson(json: String) {
                                        post { handleBridgeJson(json) }
                                    }
                                },
                                "VdmSniffer"
                            )
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) {
                                    pageTitleRef.set(title)
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val u = request?.url?.toString().orEmpty()
                                // Ignore non-http(s) intent hijacks
                                if (!(u.startsWith("http://", true) || u.startsWith("https://", true))) {
                                    return true
                                }
                                // Block main-frame redirects to known ad/popup domains while allowing normal navigation
                                if (request?.isForMainFrame == true && MediaSniffer.isAdUrl(u)) {
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) {
                                    val prevHost = runCatching { java.net.URI(pageUrlRef.get()).host }.getOrNull()
                                    val newHost = runCatching { java.net.URI(url).host }.getOrNull()
                                    if (prevHost != null && newHost != null && prevHost != newHost) {
                                        onClearDetectedMedia()
                                    }
                                    addressInput = url
                                    currentPageUrl = url
                                    pageUrlRef.set(url)
                                    onUrlChanged(url)
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    addressInput = url
                                    currentPageUrl = url
                                    pageUrlRef.set(url)
                                    onUrlChanged(url)
                                }
                                view?.title?.takeIf { it.isNotBlank() }?.let { pageTitleRef.set(it) }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                                if (!hasDocStart) {
                                    view?.evaluateJavascript(MULTI_FRAME_SNIFFER_JS, null)
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString()
                                if (!reqUrl.isNullOrBlank()) {
                                    val headers = request.requestHeaders.orEmpty()
                                    val referer = headers["Referer"]
                                        ?: headers["referer"]
                                        ?: pageUrlRef.get().orEmpty()
                                    val origin = headers["Origin"]
                                        ?: headers["origin"]
                                        ?: ""
                                    val rangeHeader = headers["Range"] ?: headers["range"] ?: ""
                                    val hasRange = rangeHeader.startsWith("bytes=", ignoreCase = true)

                                    val hit = MediaSniffer.inspectUrl(
                                        rawUrl = reqUrl,
                                        hasRangeHeader = hasRange,
                                        pageTitle = pageTitleRef.get().orEmpty(),
                                        referer = referer,
                                        origin = origin,
                                        userAgent = userAgentRef.get().orEmpty()
                                    )
                                    if (hit != null) {
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(hit.url).orEmpty()
                                        }.getOrDefault("")
                                        view?.post { onMediaDetected(hit.copy(cookieHeader = cookie)) }
                                    }
                                }
                                // Always pass through untouched so CORS, cookies, and seeking work natively
                                return null
                            }
                        }

                        loadUrl(currentPageUrl)
                        webViewRef.value = this
                    }
                },
                onRelease = { wv ->
                    wv.stopLoading()
                    wv.removeJavascriptInterface("VdmSniffer")
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        runCatching { WebViewCompat.removeWebMessageListener(wv, "VdmBridge") }
                    }
                    wv.destroy()
                    if (webViewRef.value === wv) {
                        webViewRef.value = null
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }

        // 1-Tap Split Floating Pill (left = instant download best stream, right = open full list)
        AnimatedVisibility(
            visible = detectedMedia.isNotEmpty(),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = c.accent,
                shadowElevation = 10.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val primary = bestDownloadable
                    Row(
                        modifier = Modifier
                            .clickable {
                                if (primary != null) {
                                    val defaultType = if (primary.kind == "Ses") MediaType.AUDIO else MediaType.VIDEO
                                    onDownloadDetected(primary, defaultType)
                                } else {
                                    showMediaSheet = true
                                }
                            }
                            .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (primary != null) Icons.Rounded.Download else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = c.onAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        val tag = buildList {
                            if (primary != null) {
                                if (primary.resolutionLabel.isNotBlank()) add(primary.resolutionLabel)
                                add(primary.kind)
                            }
                        }.joinToString(" ")
                        Text(
                            text = if (primary != null) {
                                if (tag.isNotBlank()) "İndir ($tag)" else "En İyi Akışı İndir"
                            } else {
                                "DRM Korumalı Akış"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = c.onAccent
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(c.onAccent.copy(alpha = 0.28f))
                    )

                    Row(
                        modifier = Modifier
                            .clickable { showMediaSheet = true }
                            .padding(start = 10.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${detectedMedia.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = c.onAccent
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "Tüm akışlar",
                            tint = c.onAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Helper hint positioned cleanly above FloatingSpatialDock
        if (detectedMedia.isEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
                    .clip(CircleShape)
                    .background(c.glassStrong)
                    .border(1.dp, c.glassBorder, CircleShape)
                    .clickable { showMediaSheet = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Videoyu oynatın veya sağ üstten ↓ bu sayfayı indirin",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary
                )
            }
        }
    }

    if (showMediaSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMediaSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = c.surface,
            contentColor = c.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Tarayıcıdan İndir",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary
                )
                Text(
                    text = "Sayfayı doğrudan yt-dlp ile indir veya algılanan akışlardan birini seç",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
                )

                Spacer(Modifier.height(12.dp))

                // Always available: download current page via yt-dlp + live session cookies
                AetherGlassCard(cornerRadius = 18.dp, strong = true) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = pageTitleRef.get().ifBlank { currentPageUrl },
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentPageUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = {
                                    showMediaSheet = false
                                    val cookie = runCatching {
                                        CookieManager.getInstance().getCookie(currentPageUrl).orEmpty()
                                    }.getOrDefault("")
                                    onDownloadCurrentPage(
                                        currentPageUrl,
                                        pageTitleRef.get().orEmpty(),
                                        userAgentRef.get().orEmpty(),
                                        cookie,
                                        MediaType.VIDEO
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = c.accent,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        tint = c.onAccent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Bu Sayfayı İndir",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.onAccent
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    showMediaSheet = false
                                    val cookie = runCatching {
                                        CookieManager.getInstance().getCookie(currentPageUrl).orEmpty()
                                    }.getOrDefault("")
                                    onDownloadCurrentPage(
                                        currentPageUrl,
                                        pageTitleRef.get().orEmpty(),
                                        userAgentRef.get().orEmpty(),
                                        cookie,
                                        MediaType.AUDIO
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = c.surfaceElevated,
                                modifier = Modifier.weight(0.65f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = c.textPrimary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "Ses",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = if (detectedMedia.isNotEmpty()) {
                        "Algılanan Akışlar (${detectedMedia.size})"
                    } else {
                        "Henüz doğrudan video akışı algılanmadı — videoyu oynatın veya üstten 'Bu Sayfayı İndir' kullanın"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textSecondary
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(detectedMedia, key = { it.url }) { media ->
                        AetherGlassCard(cornerRadius = 18.dp) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(
                                                if (media.isDrmProtected) c.danger.copy(alpha = 0.18f)
                                                else c.accent.copy(alpha = 0.18f)
                                            )
                                            .padding(horizontal = 9.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                media.isDrmProtected -> "DRM Korumalı"
                                                media.isMasterPlaylist -> "${media.kind} • Ana Akış"
                                                else -> media.kind
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (media.isDrmProtected) c.danger else c.accent
                                        )
                                    }

                                    if (media.resolutionLabel.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(c.surfaceElevated)
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = media.resolutionLabel,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = c.textPrimary
                                            )
                                        }
                                    }

                                    if (media.contentLengthBytes > 0L) {
                                        Text(
                                            text = ProgressParser.formatBytes(media.contentLengthBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textSecondary
                                        )
                                    }

                                    Text(
                                        text = media.host,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(6.dp))

                                Text(
                                    text = media.pageTitle.ifBlank { media.displayName },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = c.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = media.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(Modifier.height(10.dp))

                                if (media.isDrmProtected) {
                                    Text(
                                        text = "Bu yayın DRM (Widevine/FairPlay) ile şifrelenmiş olduğu için indirilemez.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.danger
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            onClick = {
                                                showMediaSheet = false
                                                onDownloadDetected(media, MediaType.VIDEO)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = c.accent,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(vertical = 10.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Videocam,
                                                    contentDescription = null,
                                                    tint = c.onAccent,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "Video İndir",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.onAccent
                                                )
                                            }
                                        }

                                        Surface(
                                            onClick = {
                                                showMediaSheet = false
                                                onDownloadDetected(media, MediaType.AUDIO)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = c.surfaceElevated,
                                            modifier = Modifier.weight(0.75f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(vertical = 10.dp),
                                                horizontalArrangement = Arrangement.Center,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MusicNote,
                                                    contentDescription = null,
                                                    tint = c.textPrimary,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = "Ses",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun normalizeAddress(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return DEFAULT_HOME_URL
    if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
        return trimmed
    }
    if (!trimmed.contains(' ') && trimmed.contains('.')) {
        return "https://$trimmed"
    }
    val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
    return "https://www.google.com/search?q=$encoded"
}
