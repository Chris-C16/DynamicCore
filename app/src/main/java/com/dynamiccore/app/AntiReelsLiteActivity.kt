package com.dynamiccore.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dynamiccore.core.ui.glass.LiquidButtonStyle
import com.dynamiccore.core.ui.glass.LiquidGlassButton

class AntiReelsLiteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialSite = intent.getStringExtra(EXTRA_SITE).orEmpty()
        setContent {
            DynamicCoreTheme {
                AntiReelsLiteScreen(initialSite)
            }
        }
    }

    companion object {
        const val EXTRA_SITE = "anti_reels_lite_site"
        const val SITE_INSTAGRAM = "instagram"
        const val SITE_YOUTUBE = "youtube"
    }
}

@Composable
private fun AntiReelsLiteScreen(initialSite: String) {
    val context = LocalContext.current
    var selectedSite by rememberSaveable {
        mutableStateOf(
            if (initialSite == AntiReelsLiteActivity.SITE_YOUTUBE) {
                AntiReelsLiteActivity.SITE_YOUTUBE
            } else {
                AntiReelsLiteActivity.SITE_INSTAGRAM
            }
        )
    }
    val currentSite by rememberUpdatedState(selectedSite)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loadedSite by remember { mutableStateOf("") }
    var isPageLoading by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webView = null
        }
    }

    LaunchedEffect(selectedSite, webView) {
        val browser = webView ?: return@LaunchedEffect
        if (loadedSite != selectedSite) {
            loadedSite = selectedSite
            isPageLoading = true
            browser.loadUrl(siteUrl(selectedSite))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040710))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Vista Pulita / Lite",
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = "Browser web controllato · nasconde collegamenti e scaffali Reels/Shorts",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.65f)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiteSiteButton(
                modifier = Modifier.weight(1f),
                label = "Instagram",
                selected = selectedSite == AntiReelsLiteActivity.SITE_INSTAGRAM
            ) { selectedSite = AntiReelsLiteActivity.SITE_INSTAGRAM }
            LiteSiteButton(
                modifier = Modifier.weight(1f),
                label = "YouTube",
                selected = selectedSite == AntiReelsLiteActivity.SITE_YOUTUBE
            ) { selectedSite = AntiReelsLiteActivity.SITE_YOUTUBE }
            LiquidGlassButton(
                onClick = { (context as? Activity)?.finish() },
                style = LiquidButtonStyle.Neutral,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text("Chiudi", fontSize = 12.sp, color = Color.White)
            }
        }
        if (isPageLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Color(0xFFFB7185).copy(alpha = 0.72f))
            )
        }
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { viewContext ->
                createLiteWebView(
                    context = viewContext,
                    site = { currentSite },
                    onLoadingChanged = { loading -> isPageLoading = loading }
                ).also { webView = it }
            },
            update = { browser ->
                if (webView !== browser) webView = browser
            }
        )
    }
}

@Composable
private fun LiteSiteButton(
    modifier: Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    LiquidGlassButton(
        modifier = modifier,
        onClick = onClick,
        style = if (selected) LiquidButtonStyle.Accent else LiquidButtonStyle.Neutral,
        accentColor = Color(0xFFFB7185),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createLiteWebView(
    context: Context,
    site: () -> String,
    onLoadingChanged: (Boolean) -> Unit
): WebView =
    WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            safeBrowsingEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webViewClient = LiteFilteringWebViewClient(site, onLoadingChanged)
    }

private class LiteFilteringWebViewClient(
    private val site: () -> String,
    private val onLoadingChanged: (Boolean) -> Unit
) : WebViewClient() {
    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onLoadingChanged(true)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url
        val selectedSite = site()
        if (!isAllowedHost(uri.host.orEmpty(), selectedSite)) return true
        val path = uri.path.orEmpty()
        val isShortVideoPath = when (selectedSite) {
            AntiReelsLiteActivity.SITE_INSTAGRAM -> path.startsWith("/reels", ignoreCase = true)
            AntiReelsLiteActivity.SITE_YOUTUBE -> path.startsWith("/shorts", ignoreCase = true)
            else -> false
        }
        if (isShortVideoPath) {
            view.loadUrl(siteUrl(selectedSite))
            return true
        }
        return false
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        onLoadingChanged(false)
        val selectedSite = site()
        if (isAllowedHost(Uri.parse(url).host.orEmpty(), selectedSite)) {
            val script = if (selectedSite == AntiReelsLiteActivity.SITE_YOUTUBE) {
                YOUTUBE_FILTER
            } else {
                INSTAGRAM_FILTER
            }
            view.evaluateJavascript(script, null)
        }
    }

    private fun isAllowedHost(hostValue: String, selectedSite: String): Boolean {
        val host = hostValue.lowercase().removePrefix("www.")
        return when (selectedSite) {
            AntiReelsLiteActivity.SITE_INSTAGRAM ->
                host == "instagram.com" || host.endsWith(".instagram.com")
            AntiReelsLiteActivity.SITE_YOUTUBE ->
                host == "youtube.com" || host.endsWith(".youtube.com") || host == "accounts.google.com"
            else -> false
        }
    }

    private companion object {
        const val INSTAGRAM_FILTER = """
            (() => {
              const hide = () => {
                document.querySelectorAll('a[href^="/reels"],a[href*="/reels/"],a[href*="/reel/"]').forEach(a => {
                  const item = a.closest('li,[role="presentation"]') || a;
                  item.style.setProperty('display','none','important');
                });
              };
              hide();
              if (!window.__dynamicCoreLiteObserver) {
                window.__dynamicCoreLiteObserver = new MutationObserver(hide);
                window.__dynamicCoreLiteObserver.observe(document.documentElement,{childList:true,subtree:true});
              }
            })();
        """
        const val YOUTUBE_FILTER = """
            (() => {
              const selectors = [
                'ytd-reel-shelf-renderer',
                'ytd-rich-shelf-renderer[is-shorts]',
                'ytm-reel-shelf-renderer',
                'ytm-shorts-lockup-view-model',
                'a[href^="/shorts/"]',
                'ytm-pivot-bar-item-renderer[tab-identifier="FEshorts"]'
              ].join(',');
              const hide = () => document.querySelectorAll(selectors).forEach(item => {
                const container = item.closest('ytd-rich-section-renderer,ytm-item-section-renderer') || item;
                container.style.setProperty('display','none','important');
              });
              hide();
              if (!window.__dynamicCoreLiteObserver) {
                window.__dynamicCoreLiteObserver = new MutationObserver(hide);
                window.__dynamicCoreLiteObserver.observe(document.documentElement,{childList:true,subtree:true});
              }
            })();
        """
    }
}

private fun siteUrl(site: String): String = when (site) {
    AntiReelsLiteActivity.SITE_YOUTUBE -> "https://m.youtube.com"
    else -> "https://www.instagram.com"
}
