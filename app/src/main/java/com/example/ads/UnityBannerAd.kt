package com.example.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ClientCertRequest
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.unity3d.ads.IUnityAdsInitializationListener
import com.unity3d.ads.UnityAds
import com.unity3d.services.banners.BannerErrorInfo
import com.unity3d.services.banners.BannerView
import com.unity3d.services.banners.UnityBannerSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.Request
import java.io.ByteArrayInputStream

private const val BANNER_TAG = "KitsuneUnityBanner"
private const val BANNER_WIDTH_DP = 320
private const val BANNER_HEIGHT_DP = 50
private val BANNER_RETRY_DELAYS_MS = longArrayOf(3_000L, 6_000L, 12_000L, 24_000L, 40_000L)

private class BannerHostLayout(context: Context) : FrameLayout(context) {
    var allowTouch: Boolean = true

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        return if (!allowTouch) false else super.dispatchTouchEvent(ev)
    }
}

@Stable
class UnityBannerController(
    val placementId: String
) {
    var bannerView by mutableStateOf<BannerView?>(null)
        internal set
    var isLoaded by mutableStateOf(false)
        internal set
    var isShown by mutableStateOf(false)
        internal set
    var isAdFree by mutableStateOf(false)
        internal set
    var lastError by mutableStateOf<String?>(null)
        internal set

    internal var lastFailureAtMs by mutableStateOf(0L)
    internal var onRequestReload: (() -> Unit)? = null

    internal fun requestRetryIfNeeded() {
        if (isAdFree || isLoaded) return
        val now = System.currentTimeMillis()
        if (now - lastFailureAtMs >= 4_000L) {
            lastFailureAtMs = now
            onRequestReload?.invoke()
        }
    }
}

@Composable
fun rememberUnityBannerController(
    placementId: String = stringResource(R.string.unity_ads_banner_placement_id)
): UnityBannerController {
    val context = LocalContext.current
    val activity = remember(context) { context.findBannerActivity() }
    val adManager = LocalInterstitialAdManager.current
    val isAdFree by (adManager?.isAdFree ?: remember { MutableStateFlow(false) })
        .collectAsStateWithLifecycle()
    val managerInitialized by (adManager?.isSdkInitialized ?: remember { MutableStateFlow(false) })
        .collectAsStateWithLifecycle()

    var localSdkInitialized by remember {
        mutableStateOf(runCatching { UnityAds.isInitialized }.getOrDefault(false))
    }
    val sdkReady = managerInitialized || localSdkInitialized ||
        runCatching { UnityAds.isInitialized }.getOrDefault(false)

    val gameId = remember(context, adManager) {
        adManager?.resolvedGameId() ?: runCatching {
            context.getString(R.string.unity_ads_game_id).ifBlank { InterstitialAdManager.DEFAULT_UNITY_GAME_ID }
        }.getOrDefault(InterstitialAdManager.DEFAULT_UNITY_GAME_ID)
    }

    val resolvedPlacement = remember(placementId, adManager) {
        placementId.ifBlank {
            adManager?.resolvedBannerPlacementId() ?: InterstitialAdManager.DEFAULT_UNITY_BANNER_PLACEMENT_ID
        }
    }

    val controller = remember(resolvedPlacement) {
        UnityBannerController(resolvedPlacement)
    }
    controller.isAdFree = isAdFree

    var loadAttempt by remember(resolvedPlacement) { mutableIntStateOf(0) }
    controller.onRequestReload = {
        loadAttempt += 1
    }

    val networkChangeEpoch by UnityAdsNetworkConfigurator.networkChangeEpoch.collectAsStateWithLifecycle()
    var lastHandledNetworkEpoch by remember(resolvedPlacement) { mutableIntStateOf(networkChangeEpoch) }
    LaunchedEffect(networkChangeEpoch, isAdFree) {
        if (networkChangeEpoch > lastHandledNetworkEpoch) {
            lastHandledNetworkEpoch = networkChangeEpoch
            if (!isAdFree) {
                UnityAdsNetworkConfigurator.installSecureDohDns(
                    context = context.applicationContext,
                    forceReapply = true
                )
                controller.bannerView?.refreshChildWebView()
                val needsReload = !controller.isLoaded || !controller.isShown ||
                    controller.bannerView?.hasAnyWebView() != true
                if (needsReload) {
                    Log.d(BANNER_TAG, "Network changed; reloading Unity banner ($resolvedPlacement)")
                    loadAttempt += 1
                }
            }
        }
    }

    LaunchedEffect(adManager, isAdFree, gameId, sdkReady) {
        if (isAdFree) return@LaunchedEffect
        if (sdkReady) {
            localSdkInitialized = true
            return@LaunchedEffect
        }
        repeat(6) { attemptIdx ->
            if (UnityAds.isInitialized) {
                localSdkInitialized = true
                return@LaunchedEffect
            }
            if (adManager != null) {
                adManager.initializeSdkOnly(preloadWhenReady = false)
            } else {
                runCatching {
                    UnityAdsNetworkConfigurator.installSecureDohDns(context = context.applicationContext)
                    UnityAds.initialize(
                        context.applicationContext,
                        gameId,
                        InterstitialAdManager.UNITY_TEST_MODE,
                        object : IUnityAdsInitializationListener {
                            override fun onInitializationComplete() {
                                localSdkInitialized = true
                            }

                            override fun onInitializationFailed(
                                error: UnityAds.UnityAdsInitializationError?,
                                message: String?
                            ) {
                                Log.w(BANNER_TAG, "Unity SDK init failed ($error): $message")
                            }
                        }
                    )
                }
            }
            if (UnityAds.isInitialized) {
                localSdkInitialized = true
                return@LaunchedEffect
            }
            delay(2_000L + attemptIdx * 1_000L)
        }
    }

    DisposableEffect(activity, resolvedPlacement, sdkReady, isAdFree, loadAttempt) {
        if (isAdFree || !sdkReady || activity == null || activity.isFinishing || activity.isDestroyed) {
            controller.isLoaded = false
            controller.isShown = false
            controller.bannerView = null
            return@DisposableEffect onDispose {}
        }

        val mainHandler = Handler(Looper.getMainLooper())
        var disposed = false
        var retryRunnable: Runnable? = null

        var showWatchdogRunnable: Runnable? = null

        fun scheduleRetry(detail: String) {
            showWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
            showWatchdogRunnable = null
            controller.isLoaded = false
            controller.isShown = false
            controller.lastFailureAtMs = System.currentTimeMillis()
            controller.lastError = detail
            val delayMs = BANNER_RETRY_DELAYS_MS.getOrNull(loadAttempt)
            if (delayMs != null) {
                retryRunnable?.let { mainHandler.removeCallbacks(it) }
                val nextTry = Runnable {
                    if (!disposed && !controller.isAdFree) {
                        loadAttempt += 1
                    }
                }
                retryRunnable = nextTry
                mainHandler.postDelayed(nextTry, delayMs)
            }
        }

        fun armShowWatchdog(bannerAdView: BannerView?) {
            showWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
            val watchdog = Runnable {
                if (!disposed && controller.isLoaded && !controller.isShown &&
                    bannerAdView?.hasAnyWebView() != true
                ) {
                    Log.w(BANNER_TAG, "Unity banner show timed out without WebView ($resolvedPlacement)")
                    scheduleRetry("Banner show timeout")
                }
            }
            showWatchdogRunnable = watchdog
            mainHandler.postDelayed(watchdog, 6_000L)
        }

        val bannerListener = object : BannerView.Listener() {
            override fun onBannerLoaded(bannerAdView: BannerView?) {
                if (disposed) return
                controller.lastError = null
                controller.isLoaded = true
                bannerAdView?.refreshChildWebView()
                Log.d(BANNER_TAG, "Unity banner loaded ($resolvedPlacement)")
                armShowWatchdog(bannerAdView)
            }

            override fun onBannerShown(bannerAdView: BannerView?) {
                if (disposed) return
                showWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
                showWatchdogRunnable = null
                controller.isLoaded = true
                controller.isShown = true
                bannerAdView?.refreshChildWebView()
                Log.d(BANNER_TAG, "Unity banner shown ($resolvedPlacement)")
            }

            override fun onBannerFailedToLoad(
                bannerAdView: BannerView?,
                errorInfo: BannerErrorInfo?
            ) {
                if (disposed) return
                val detail = "${errorInfo?.errorCode}: ${errorInfo?.errorMessage}"
                Log.w(BANNER_TAG, "Unity banner load failed ($resolvedPlacement, attempt=$loadAttempt): $detail")
                scheduleRetry(detail)
            }

            override fun onBannerClick(bannerAdView: BannerView?) {
                Log.d(BANNER_TAG, "Unity banner clicked ($resolvedPlacement)")
            }

            override fun onBannerLeftApplication(bannerAdView: BannerView?) = Unit
        }

        fun configureBannerView(target: BannerView): BannerView = target.apply {
            UnityAdsNetworkConfigurator.installSecureDohDns(context = activity.applicationContext)
            setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) {
                    child?.configureBannerTree()
                    parent?.post {
                        parent.requestLayout()
                        parent.invalidate()
                        child?.configureBannerTree()
                    }
                    parent?.postDelayed({
                        if (!disposed) {
                            child?.configureBannerTree()
                        }
                    }, 350L)
                }

                override fun onChildViewRemoved(parent: View?, child: View?) = Unit
            })
            configureBannerTree()
            listener = bannerListener
        }

        val preloadedSlot = if (loadAttempt == 0) {
            adManager?.acquirePreloadedBannerSlot(activity, resolvedPlacement)
        } else {
            null
        }

        val banner = if (preloadedSlot != null) {
            configureBannerView(preloadedSlot.bannerView)
        } else {
            runCatching {
                configureBannerView(
                    BannerView(
                        activity,
                        resolvedPlacement,
                        UnityBannerSize(BANNER_WIDTH_DP, BANNER_HEIGHT_DP)
                    )
                )
            }.getOrNull()
        }

        controller.bannerView = banner
        if (banner == null) {
            controller.isLoaded = false
            controller.isShown = false
        } else if (preloadedSlot != null && preloadedSlot.isLoaded) {
            controller.lastError = null
            controller.isLoaded = true
            banner.refreshChildWebView()
            armShowWatchdog(banner)
            Log.d(BANNER_TAG, "Using preloaded Unity banner immediately ($resolvedPlacement)")
        } else if (preloadedSlot != null && preloadedSlot.isLoading) {
            controller.isLoaded = false
            controller.isShown = false
            Log.d(BANNER_TAG, "Attached to in-flight preloaded Unity banner ($resolvedPlacement)")
        } else {
            val loadRunnable = Runnable {
                if (!disposed) {
                    runCatching { banner.load() }.onFailure { err ->
                        Log.w(BANNER_TAG, "BannerView.load() threw: ${err.message}")
                    }
                }
            }
            mainHandler.post(loadRunnable)
        }

        onDispose {
            disposed = true
            showWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
            showWatchdogRunnable = null
            retryRunnable?.let { mainHandler.removeCallbacks(it) }
            retryRunnable = null
            controller.isLoaded = false
            controller.isShown = false
            controller.bannerView = null
            runCatching {
                banner?.setOnHierarchyChangeListener(null)
                banner?.listener = null
                (banner?.parent as? ViewGroup)?.removeView(banner)
                banner?.destroy()
            }
        }
    }

    DisposableEffect(adManager, activity, resolvedPlacement, isAdFree) {
        onDispose {
            if (!isAdFree && activity != null && !activity.isFinishing && !activity.isDestroyed) {
                adManager?.preloadBanner(
                    preferredActivity = activity,
                    placementId = resolvedPlacement,
                    forceResetRetries = true
                )
            }
        }
    }

    return controller
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun UnityBannerAdSlot(
    controller: UnityBannerController,
    visible: Boolean = true,
    darkChrome: Boolean = true,
    testTag: String = "unity_banner_slot",
    modifier: Modifier = Modifier
) {
    val activeBanner = controller.bannerView
    val shouldShow = visible && !controller.isAdFree && controller.isLoaded && activeBanner != null

    LaunchedEffect(visible, controller.isLoaded) {
        if (visible && !controller.isLoaded && !controller.isAdFree) {
            controller.requestRetryIfNeeded()
        }
    }

    if (activeBanner == null || controller.isAdFree) {
        return
    }

    // Keep AndroidView completely free of Compose graphicsLayer / clip / Surface rounded-corner
    // offscreen layers, because wrapping a WebView in Compose graphicsLayer/clip causes WebView
    // hardware rendering to appear completely transparent on Android devices & emulators.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (!shouldShow) {
                    layout(0, 0) {
                        placeable.placeRelative(0, 0)
                    }
                } else {
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }
            }
            .let { base -> if (shouldShow) base.testTag(testTag) else base },
        contentAlignment = Alignment.Center
    ) {
        val targetWidth = if (maxWidth.value > 0f && maxWidth < BANNER_WIDTH_DP.dp) {
            maxWidth
        } else {
            BANNER_WIDTH_DP.dp
        }

        AndroidView(
            factory = { ctx ->
                BannerHostLayout(ctx).apply {
                    allowTouch = shouldShow
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    activeBanner.visibility = if (shouldShow) View.VISIBLE else View.INVISIBLE
                    (activeBanner.parent as? ViewGroup)?.removeView(activeBanner)
                    addView(
                        activeBanner,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER
                        )
                    )
                    if (shouldShow) {
                        activeBanner.refreshChildWebView()
                    }
                }
            },
            update = { container ->
                container.allowTouch = shouldShow
                val targetVis = if (shouldShow) View.VISIBLE else View.INVISIBLE
                if (activeBanner.visibility != targetVis) {
                    activeBanner.visibility = targetVis
                    if (shouldShow) {
                        activeBanner.refreshChildWebView()
                    }
                }
                if (activeBanner.parent !== container) {
                    (activeBanner.parent as? ViewGroup)?.removeView(activeBanner)
                    container.removeAllViews()
                    container.addView(
                        activeBanner,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER
                        )
                    )
                    if (shouldShow) {
                        activeBanner.refreshChildWebView()
                    }
                }
            },
            onReset = { container ->
                container.removeAllViews()
            },
            onRelease = { container ->
                container.removeAllViews()
            },
            modifier = Modifier
                .width(targetWidth)
                .height(BANNER_HEIGHT_DP.dp)
        )
    }
}

private fun BannerView.refreshChildWebView() {
    post {
        configureBannerTree()
        requestLayout()
        invalidate()
    }
    postDelayed({
        configureBannerTree()
        requestLayout()
        invalidate()
    }, 300L)
}

private fun BannerView.hasAnyWebView(): Boolean = hasDescendantWebView(this)

private fun hasDescendantWebView(view: View): Boolean {
    if (view is WebView) return true
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i) ?: continue
            if (hasDescendantWebView(child)) return true
        }
    }
    return false
}

private fun View.configureBannerTree() {
    visibility = View.VISIBLE
    alpha = 1f
    if (this is WebView) {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        runCatching {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            onResume()
            resumeTimers()
        }
        installDohWebViewClientIfNeeded(this)
    } else if (this is ViewGroup) {
        for (i in 0 until childCount) {
            getChildAt(i)?.configureBannerTree()
        }
    }
    requestLayout()
    invalidate()
}

private fun installDohWebViewClientIfNeeded(webView: WebView) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    runCatching {
        val current = webView.webViewClient
        if (current !is DohDelegatingWebViewClient) {
            webView.webViewClient = DohDelegatingWebViewClient(current)
        }
    }
}

private class DohDelegatingWebViewClient(
    private val delegate: WebViewClient
) : WebViewClient() {

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        delegate.shouldInterceptRequest(view, request)?.let { return it }
        if (request == null || !request.method.equals("GET", ignoreCase = true)) {
            return null
        }
        val url = request.url?.toString().orEmpty()
        if (!url.startsWith("https://", ignoreCase = true) &&
            !url.startsWith("http://", ignoreCase = true)
        ) {
            return null
        }
        if (request.requestHeaders?.keys?.any { it.equals("Range", ignoreCase = true) } == true) {
            return null
        }

        return runCatching {
            val builder = Request.Builder().url(url).get()
            var hasCookie = false
            request.requestHeaders?.forEach { (key, value) ->
                if (!key.isNullOrBlank() && !value.isNullOrBlank()) {
                    if (key.equals("Cookie", ignoreCase = true)) hasCookie = true
                    builder.header(key, value)
                }
            }
            if (!hasCookie) {
                runCatching { CookieManager.getInstance().getCookie(url) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { builder.header("Cookie", it) }
            }

            UnityAdsNetworkConfigurator.okHttpClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code !in 200..299 || resp.code == 204) {
                    return@use null
                }
                val bytes = resp.body?.bytes() ?: return@use null
                runCatching {
                    val cookieManager = CookieManager.getInstance()
                    resp.headers("Set-Cookie").forEach { cookie ->
                        cookieManager.setCookie(url, cookie)
                    }
                }
                val rawContentType = resp.header("Content-Type").orEmpty()
                val mimeType = rawContentType.substringBefore(';').trim()
                    .ifBlank { inferMimeTypeFromUrl(url) }
                val charset = rawContentType.substringAfter("charset=", "")
                    .substringBefore(';')
                    .trim()
                    .ifBlank { "utf-8" }
                val headers = linkedMapOf<String, String>()
                for (i in 0 until resp.headers.size) {
                    val name = resp.headers.name(i)
                    val lower = name.lowercase()
                    if (lower == "content-encoding" || lower == "content-length" || lower == "transfer-encoding") {
                        continue
                    }
                    headers[name] = resp.headers.value(i)
                }
                val reason = resp.message.ifBlank { "OK" }
                WebResourceResponse(
                    mimeType,
                    charset,
                    resp.code,
                    reason,
                    headers,
                    ByteArrayInputStream(bytes)
                )
            }
        }.getOrNull()
    }

    @Deprecated("Deprecated in Java")
    override fun shouldInterceptRequest(view: WebView?, url: String?): WebResourceResponse? {
        @Suppress("DEPRECATION")
        return delegate.shouldInterceptRequest(view, url)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
        delegate.shouldOverrideUrlLoading(view, request)

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
        @Suppress("DEPRECATION")
        return delegate.shouldOverrideUrlLoading(view, url)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
        delegate.onPageStarted(view, url, favicon)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        delegate.onPageFinished(view, url)
        view?.configureBannerTree()
    }

    override fun onLoadResource(view: WebView?, url: String?) {
        delegate.onLoadResource(view, url)
    }

    override fun onPageCommitVisible(view: WebView?, url: String?) {
        delegate.onPageCommitVisible(view, url)
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        delegate.onReceivedError(view, request, error)
    }

    @Deprecated("Deprecated in Java")
    override fun onReceivedError(
        view: WebView?,
        errorCode: Int,
        description: String?,
        failingUrl: String?
    ) {
        @Suppress("DEPRECATION")
        delegate.onReceivedError(view, errorCode, description, failingUrl)
    }

    override fun onReceivedHttpError(
        view: WebView?,
        request: WebResourceRequest?,
        errorResponse: WebResourceResponse?
    ) {
        delegate.onReceivedHttpError(view, request, errorResponse)
    }

    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?
    ) {
        delegate.onReceivedSslError(view, handler, error)
    }

    override fun onFormResubmission(view: WebView?, dontResend: Message?, resend: Message?) {
        delegate.onFormResubmission(view, dontResend, resend)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        delegate.doUpdateVisitedHistory(view, url, isReload)
    }

    override fun onReceivedHttpAuthRequest(
        view: WebView?,
        handler: HttpAuthHandler?,
        host: String?,
        realm: String?
    ) {
        delegate.onReceivedHttpAuthRequest(view, handler, host, realm)
    }

    override fun onReceivedClientCertRequest(view: WebView?, request: ClientCertRequest?) {
        delegate.onReceivedClientCertRequest(view, request)
    }

    override fun onUnhandledKeyEvent(view: WebView?, event: KeyEvent?) {
        delegate.onUnhandledKeyEvent(view, event)
    }

    override fun onScaleChanged(view: WebView?, oldScale: Float, newScale: Float) {
        delegate.onScaleChanged(view, oldScale, newScale)
    }

    override fun onSafeBrowsingHit(
        view: WebView?,
        request: WebResourceRequest?,
        threatType: Int,
        callback: SafeBrowsingResponse?
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            delegate.onSafeBrowsingHit(view, request, threatType, callback)
        } else {
            super.onSafeBrowsingHit(view, request, threatType, callback)
        }
    }

    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            delegate.onRenderProcessGone(view, detail)
        } else {
            super.onRenderProcessGone(view, detail)
        }
    }

    private fun inferMimeTypeFromUrl(url: String): String {
        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            cleanPath.endsWith(".js") || cleanPath.endsWith(".mjs") -> "application/javascript"
            cleanPath.endsWith(".css") -> "text/css"
            cleanPath.endsWith(".json") -> "application/json"
            cleanPath.endsWith(".svg") -> "image/svg+xml"
            cleanPath.endsWith(".png") -> "image/png"
            cleanPath.endsWith(".webp") -> "image/webp"
            cleanPath.endsWith(".gif") -> "image/gif"
            cleanPath.endsWith(".jpg") || cleanPath.endsWith(".jpeg") -> "image/jpeg"
            cleanPath.endsWith(".html") || cleanPath.endsWith(".htm") -> "text/html"
            else -> "text/html"
        }
    }
}

private tailrec fun Context.findBannerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findBannerActivity()
    else -> null
}
