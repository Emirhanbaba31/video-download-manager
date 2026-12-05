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
import androidx.compose.material.icons.rounded.Language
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
import com.vdm.mobile.data.DetectedMedia
import com.vdm.mobile.data.MediaType
import com.vdm.mobile.engine.MediaSniffer
import com.vdm.mobile.ui.components.AetherGlassCard
import com.vdm.mobile.ui.theme.LocalAetherColors
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicReference

private const val DEFAULT_HOME_URL = "https://www.google.com"

// Passive observer that only reads <video>/<source> element URLs already loaded in the DOM.
private const val PASSIVE_VIDEO_OBSERVER_JS = """
(function() {
  if (window.__vdmObserverInstalled) return;
  window.__vdmObserverInstalled = true;
  function scan() {
    try {
      var list = document.querySelectorAll('video, audio, source');
      for (var i = 0; i < list.length; i++) {
        var el = list[i];
        var src = el.currentSrc || el.src || el.getAttribute('src');
        if (src && (src.indexOf('http://') === 0 || src.indexOf('https://') === 0)) {
          window.VdmSniffer.onMediaUrl(src, document.title || '');
        }
      }
    } catch (e) {}
  }
  document.addEventListener('play', scan, true);
  document.addEventListener('loadedmetadata', scan, true);
  setTimeout(scan, 1500);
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

    // Navigate when user clicks "Dahili Tarayıcıda Aç" from DownloadScreen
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

                // Always-visible Download / Detected Streams button in top bar (never hidden by dock)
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

            // Visible Android WebView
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

                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onMediaUrl(url: String, title: String) {
                                    val pageUrl = pageUrlRef.get().orEmpty()
                                    val hit = MediaSniffer.inspectUrl(
                                        rawUrl = url,
                                        pageTitle = title.ifBlank { pageTitleRef.get().orEmpty() },
                                        referer = pageUrl,
                                        userAgent = userAgentRef.get().orEmpty()
                                    )
                                    if (hit != null) {
                                        // Only attach cookies scoped to the media URL's own origin
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(url).orEmpty()
                                        }.getOrDefault("")
                                        post { onMediaDetected(hit.copy(cookieHeader = cookie)) }
                                    }
                                }
                            },
                            "VdmSniffer"
                        )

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
                                // Keep normal http(s) navigation inside WebView; ignore external ad schemes
                                return !(u.startsWith("http://", true) || u.startsWith("https://", true))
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
                                view?.evaluateJavascript(PASSIVE_VIDEO_OBSERVER_JS, null)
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
                                    // Filter URL first before touching CookieManager (fast path for non-media)
                                    val hit = MediaSniffer.inspectUrl(
                                        rawUrl = reqUrl,
                                        pageTitle = pageTitleRef.get().orEmpty(),
                                        referer = referer,
                                        userAgent = userAgentRef.get().orEmpty()
                                    )
                                    if (hit != null) {
                                        // Only attach cookies scoped to the media URL's own origin
                                        val cookie = runCatching {
                                            CookieManager.getInstance().getCookie(reqUrl).orEmpty()
                                        }.getOrDefault("")
                                        view?.post { onMediaDetected(hit.copy(cookieHeader = cookie)) }
                                    }
                                }
                                // Always pass through so WebView loads normally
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

        // Floating media detection banner above the dock
        AnimatedVisibility(
            visible = detectedMedia.isNotEmpty(),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Surface(
                onClick = { showMediaSheet = true },
                shape = CircleShape,
                color = c.accent,
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = c.onAccent,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${detectedMedia.size} video/akış algılandı • İndir",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = c.onAccent
                    )
                }
            }
        }

        // Subtle helper hint when no media detected yet — positioned cleanly above FloatingSpatialDock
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
                    text = "Doğrudan sayfayı yt-dlp ile indir veya algılanan akışlardan birini seç",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted
                )

                Spacer(Modifier.height(12.dp))

                // Always available: download current page directly via yt-dlp with this page's own session cookies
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(c.accent.copy(alpha = 0.18f))
                                            .padding(horizontal = 9.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = if (media.isMasterPlaylist) "${media.kind} • Ana Akış" else media.kind,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = c.accent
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
