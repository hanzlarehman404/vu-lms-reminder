package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.local.PreferencesManager
import com.example.data.remote.VuInvalidCredentialsException
import com.example.data.remote.VuLmsCookieJar
import com.example.data.remote.VuLmsNetworkService
import com.example.ui.theme.VuDangerRed
import com.example.ui.theme.VuInfoCyan
import com.example.ui.theme.VuLmsTheme
import com.example.ui.theme.VuWarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import javax.net.ssl.SSLException

sealed class LmsAuthUiState {
    object Authenticating : LmsAuthUiState()
    object Ready : LmsAuthUiState()
    data class NetworkError(val message: String) : LmsAuthUiState()
    data class AuthError(val message: String) : LmsAuthUiState()
    data class LoopStoppedError(val message: String) : LmsAuthUiState()
    data class SslErrorState(val message: String) : LmsAuthUiState()
    data class RendererCrashedError(val message: String) : LmsAuthUiState()
}

object VuLmsWebViewSecurity {
    const val DEFAULT_HOME_URL = "https://vulms.vu.edu.pk/Home.aspx"
    const val ACCOUNT_BOOK_URL = "https://vulms.vu.edu.pk/AccountBook/AccountBook.aspx"
    const val LOGIN_PAGE_URL = "https://vulms.vu.edu.pk/LMS_LP.aspx"
    const val MAX_AUTO_REAUTH_ATTEMPTS = 1
    const val MAX_RENDERER_RECOVERIES = 1
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    fun resolveUserAgent(isDesktopView: Boolean): String =
        if (isDesktopView) DESKTOP_USER_AGENT else VuLmsNetworkService.USER_AGENT

    fun sanitizeVuUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_HOME_URL

        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return DEFAULT_HOME_URL
        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
        val host = parsed.host?.lowercase(Locale.US).orEmpty()

        if ((scheme != "https" && scheme != "http") || !VuLmsCookieJar.isTrustedVuHost(host)) {
            return DEFAULT_HOME_URL
        }

        return if (scheme == "http") {
            parsed.buildUpon().scheme("https").build().toString()
        } else {
            trimmed
        }
    }

    fun isAllowedInWebView(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val parsed = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
        val host = parsed.host?.lowercase(Locale.US).orEmpty()
        return scheme == "https" && VuLmsCookieJar.isTrustedVuHost(host)
    }

    fun isLoginRedirectUrl(url: String?): Boolean {
        if (!isAllowedInWebView(url)) return false
        return url.orEmpty().contains("LMS_LP.aspx", ignoreCase = true)
    }

    fun classifyLoginFailure(error: Throwable?, duringPageFetch: Boolean): LmsAuthUiState {
        return when {
            error is VuInvalidCredentialsException -> LmsAuthUiState.AuthError(
                error.message?.takeIf { it.isNotBlank() }
                    ?: "Invalid Student ID or Password. Please update your login credentials."
            )
            error is SSLException -> LmsAuthUiState.SslErrorState(
                "Secure TLS verification failed while connecting to VU LMS."
            )
            duringPageFetch || error is IOException -> LmsAuthUiState.NetworkError(
                "Unable to reach VU LMS. Please check your internet connection and tap Retry."
            )
            else -> LmsAuthUiState.NetworkError(
                "Connection interrupted while signing in. Please tap Retry."
            )
        }
    }

    fun isRunningOnAndroidEmulator(): Boolean {
        return (Build.BRAND.startsWith("generic") && Build.DEVICE.startsWith("generic")) ||
            Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.startsWith("unknown") ||
            Build.HARDWARE.contains("goldfish") ||
            Build.HARDWARE.contains("ranchu") ||
            Build.MODEL.contains("google_sdk") ||
            Build.MODEL.contains("Emulator") ||
            Build.MODEL.contains("Android SDK built for") ||
            Build.MANUFACTURER.contains("Genymotion") ||
            Build.PRODUCT.contains("sdk_gphone") ||
            Build.PRODUCT.contains("google_sdk") ||
            Build.PRODUCT.contains("sdk") ||
            Build.PRODUCT.contains("vbox86p") ||
            Build.PRODUCT.contains("emulator") ||
            Build.PRODUCT.contains("simulator")
    }
}

class VuLmsWebViewActivity : ComponentActivity() {

    private lateinit var prefs: PreferencesManager
    private val networkService = VuLmsNetworkService(VuLmsCookieJar.shared)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val destroyedWebViews = Collections.newSetFromMap(IdentityHashMap<WebView, Boolean>())

    private var authState by mutableStateOf<LmsAuthUiState>(LmsAuthUiState.Authenticating)
    private var pendingLoadUrl by mutableStateOf(VuLmsWebViewSecurity.DEFAULT_HOME_URL)
    private var lastKnownVuUrl: String = VuLmsWebViewSecurity.DEFAULT_HOME_URL
    private var currentUrl by mutableStateOf(VuLmsWebViewSecurity.DEFAULT_HOME_URL)
    private var isDesktopView by mutableStateOf(false)
    private var isPageLoading by mutableStateOf(false)
    private var loadProgress by mutableIntStateOf(0)
    private var pageError by mutableStateOf<String?>(null)
    private var canGoBack by mutableStateOf(false)
    private var canGoForward by mutableStateOf(false)
    private var postLoadReauthAttempts by mutableIntStateOf(0)
    private var rendererRecoveryAttempts by mutableIntStateOf(0)
    private var useSoftwareLayerFallback by mutableStateOf(VuLmsWebViewSecurity.isRunningOnAndroidEmulator())
    private var isWebViewPendingRecovery = false
    private var allowManualLoginPage by mutableStateOf(false)
    private var webViewGeneration by mutableIntStateOf(0)
    private var loadTrigger by mutableIntStateOf(0)
    private var webViewRef: WebView? = null
    private var isActivityAlive = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = PreferencesManager(this)

        val initialUrl = VuLmsWebViewSecurity.sanitizeVuUrl(intent.getStringExtra(EXTRA_TARGET_URL))
        pendingLoadUrl = initialUrl
        lastKnownVuUrl = initialUrl
        currentUrl = initialUrl

        performFreshSignInAndLoad(urlToLoad = initialUrl)

        setContent {
            val appTheme = prefs.getAppTheme()
            val isDark = when (appTheme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }

            VuLmsTheme(darkTheme = isDark) {
                BackHandler(enabled = canGoBack) {
                    webViewRef?.goBack()
                }

                VuLmsWebViewScreen(
                    authState = authState,
                    isDesktopView = isDesktopView,
                    isPageLoading = isPageLoading,
                    loadProgress = loadProgress,
                    pageError = pageError,
                    canGoBack = canGoBack,
                    canGoForward = canGoForward,
                    webViewGeneration = webViewGeneration,
                    loadTrigger = loadTrigger,
                    pendingLoadUrl = pendingLoadUrl,
                    useSoftwareLayerFallback = useSoftwareLayerFallback,
                    onWebViewCreated = { webView ->
                        webViewRef = webView
                    },
                    onWebViewReleased = { view ->
                        if (webViewRef === view) {
                            webViewRef = null
                        }
                        destroyWebViewSafely(view)
                    },
                    onShouldOverrideUrlLoading = { url, isForMainFrame ->
                        handleNavigationOverride(url, isForMainFrame)
                    },
                    onPageStarted = { url ->
                        if (!isActivityAlive) return@VuLmsWebViewScreen
                        isPageLoading = true
                        pageError = null
                        if (!url.isNullOrBlank()) {
                            currentUrl = url
                            if (!allowManualLoginPage && VuLmsWebViewSecurity.isLoginRedirectUrl(url)) {
                                mainHandler.post {
                                    if (isActivityAlive) {
                                        handleUnexpectedLoginRedirect(webViewRef)
                                    }
                                }
                            }
                        }
                    },
                    onPageFinished = { view, url ->
                        if (!isActivityAlive) return@VuLmsWebViewScreen
                        isPageLoading = false
                        canGoBack = view?.canGoBack() == true
                        canGoForward = view?.canGoForward() == true
                        if (isDesktopView && view != null) {
                            applyDesktopViewportOverride(view)
                        }
                        if (!url.isNullOrBlank()) {
                            currentUrl = url
                            if (!allowManualLoginPage && VuLmsWebViewSecurity.isLoginRedirectUrl(url)) {
                                mainHandler.post {
                                    if (isActivityAlive) {
                                        handleUnexpectedLoginRedirect(view)
                                    }
                                }
                                return@VuLmsWebViewScreen
                            }
                            if (VuLmsWebViewSecurity.isAllowedInWebView(url) &&
                                !VuLmsWebViewSecurity.isLoginRedirectUrl(url)
                            ) {
                                // Only remember lastKnownVuUrl for retries; never mutate pendingLoadUrl here
                                // or LaunchedEffect would refetch and reload the page on every navigation.
                                lastKnownVuUrl = url
                                VuLmsCookieJar.shared.syncFromAndroidWebView(url)
                            }
                        }
                    },
                    onProgressChanged = { progress ->
                        loadProgress = progress
                    },
                    onReceivedError = { message ->
                        isPageLoading = false
                        pageError = message
                    },
                    onReceivedSslError = { host ->
                        isPageLoading = false
                        authState = LmsAuthUiState.SslErrorState(
                            "Untrusted SSL certificate detected${if (host.isNotBlank()) " on $host" else ""}."
                        )
                    },
                    onRenderProcessGone = { crashedView, crashed ->
                        handleRendererProcessGone(crashedView, crashed)
                    },
                    onClose = { finish() },
                    onBack = { webViewRef?.goBack() },
                    onForward = { webViewRef?.goForward() },
                    onRefresh = {
                        when (authState) {
                            is LmsAuthUiState.Ready -> {
                                pageError = null
                                webViewRef?.reload()
                            }
                            else -> {
                                postLoadReauthAttempts = 0
                                rendererRecoveryAttempts = 0
                                allowManualLoginPage = false
                                performFreshSignInAndLoad(lastKnownVuUrl)
                            }
                        }
                    },
                    onHome = {
                        val homeUrl = VuLmsWebViewSecurity.DEFAULT_HOME_URL
                        lastKnownVuUrl = homeUrl
                        pageError = null
                        if (authState is LmsAuthUiState.Ready) {
                            webViewRef?.loadUrl(homeUrl)
                        } else {
                            postLoadReauthAttempts = 0
                            rendererRecoveryAttempts = 0
                            allowManualLoginPage = false
                            performFreshSignInAndLoad(homeUrl)
                        }
                    },
                    onToggleViewMode = {
                        val nextDesktop = !isDesktopView
                        isDesktopView = nextDesktop
                        webViewRef?.let { view ->
                            configureWebViewViewportMode(view, nextDesktop)
                            if (authState is LmsAuthUiState.Ready) {
                                pageError = null
                                view.reload()
                            }
                        }
                    },
                    onOpenExternal = {
                        openInExternalBrowser(currentUrl)
                    },
                    onRetryAuth = {
                        postLoadReauthAttempts = 0
                        rendererRecoveryAttempts = 0
                        allowManualLoginPage = false
                        performFreshSignInAndLoad(lastKnownVuUrl)
                    },
                    onManualSignInOnPage = {
                        allowManualLoginPage = true
                        pageError = null
                        rendererRecoveryAttempts = 0
                        pendingLoadUrl = VuLmsWebViewSecurity.LOGIN_PAGE_URL
                        authState = LmsAuthUiState.Ready
                        loadTrigger++
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUrl = VuLmsWebViewSecurity.sanitizeVuUrl(intent.getStringExtra(EXTRA_TARGET_URL))
        pendingLoadUrl = newUrl
        lastKnownVuUrl = newUrl
        currentUrl = newUrl
        postLoadReauthAttempts = 0
        rendererRecoveryAttempts = 0
        isWebViewPendingRecovery = false
        allowManualLoginPage = false
        performFreshSignInAndLoad(newUrl)
    }

    override fun onResume() {
        super.onResume()
        runCatching { webViewRef?.onResume() }
        if (isWebViewPendingRecovery && isActivityAlive) {
            isWebViewPendingRecovery = false
            recoverWebViewInstance()
        }
    }

    override fun onPause() {
        syncWebViewCookiesBack()
        runCatching { webViewRef?.onPause() }
        super.onPause()
    }

    override fun onStop() {
        syncWebViewCookiesBack()
        super.onStop()
    }

    override fun onDestroy() {
        isActivityAlive = false
        syncWebViewCookiesBack()
        destroyWebViewSafely(webViewRef)
        webViewRef = null
        super.onDestroy()
    }

    private fun performFreshSignInAndLoad(urlToLoad: String) {
        val previous = webViewRef
        webViewRef = null
        destroyWebViewSafely(previous)

        val safeUrl = VuLmsWebViewSecurity.sanitizeVuUrl(urlToLoad)
        pendingLoadUrl = safeUrl
        lastKnownVuUrl = safeUrl
        currentUrl = safeUrl
        pageError = null
        isWebViewPendingRecovery = false
        authState = LmsAuthUiState.Authenticating

        lifecycleScope.launch {
            val studentId = prefs.getStudentId()
            val password = prefs.getPassword()

            if (studentId.isBlank() || password.isBlank()) {
                authState = LmsAuthUiState.AuthError(
                    "Your VU LMS credentials are not saved. Please sign in to the app first."
                )
                return@launch
            }

            val tokenResult = withContext(Dispatchers.IO) {
                networkService.fetchLoginPage()
            }
            if (tokenResult.isFailure) {
                authState = VuLmsWebViewSecurity.classifyLoginFailure(
                    tokenResult.exceptionOrNull(),
                    duringPageFetch = true
                )
                return@launch
            }

            val loginResult = withContext(Dispatchers.IO) {
                networkService.submitLogin(studentId, password, tokenResult.getOrThrow())
            }
            if (loginResult.isFailure) {
                authState = VuLmsWebViewSecurity.classifyLoginFailure(
                    loginResult.exceptionOrNull(),
                    duringPageFetch = false
                )
                return@launch
            }

            withContext(Dispatchers.Main) {
                if (!isActivityAlive) return@withContext
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm?.setAcceptCookie(true)
                    VuLmsCookieJar.shared.syncToAndroidWebView()
                    cm?.flush()
                }
                authState = LmsAuthUiState.Ready
                loadTrigger++
            }
        }
    }

    private fun handleUnexpectedLoginRedirect(view: WebView?) {
        if (!isActivityAlive) return
        if (postLoadReauthAttempts < VuLmsWebViewSecurity.MAX_AUTO_REAUTH_ATTEMPTS) {
            postLoadReauthAttempts++
            runCatching { view?.stopLoading() }
            val destination = lastKnownVuUrl.takeIf {
                VuLmsWebViewSecurity.isAllowedInWebView(it) && !VuLmsWebViewSecurity.isLoginRedirectUrl(it)
            } ?: VuLmsWebViewSecurity.DEFAULT_HOME_URL
            performFreshSignInAndLoad(destination)
        } else {
            runCatching { view?.stopLoading() }
            isPageLoading = false
            authState = LmsAuthUiState.LoopStoppedError(
                "VU LMS returned to the sign-in page again. Tap Retry to sign in fresh, or sign in manually."
            )
        }
    }

    private fun handleRendererProcessGone(crashedView: WebView?, crashed: Boolean) {
        if (webViewRef === crashedView) {
            webViewRef = null
        }
        destroyWebViewSafely(crashedView)
        isPageLoading = false

        if (!isActivityAlive) return

        val shouldAutoRecover = !crashed ||
            rendererRecoveryAttempts < VuLmsWebViewSecurity.MAX_RENDERER_RECOVERIES

        if (shouldAutoRecover) {
            if (crashed) {
                rendererRecoveryAttempts++
                useSoftwareLayerFallback = true
            }
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                mainHandler.post {
                    if (isActivityAlive) {
                        recoverWebViewInstance()
                    }
                }
            } else {
                isWebViewPendingRecovery = true
            }
        } else {
            authState = LmsAuthUiState.RendererCrashedError(
                "The embedded browser stopped while loading this page. Tap Reload Page to try again or open in your external browser."
            )
        }
    }

    private fun recoverWebViewInstance() {
        pageError = null
        pendingLoadUrl = VuLmsWebViewSecurity.sanitizeVuUrl(lastKnownVuUrl)
        authState = LmsAuthUiState.Ready
        webViewGeneration++
        loadTrigger++
    }

    private fun handleNavigationOverride(url: String, isForMainFrame: Boolean): Boolean {
        if (!isActivityAlive) return true
        val parsed = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return true
        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()

        // Never hijack inline subframes (embedded course frames, analytics, etc.) into external browsers
        if (!isForMainFrame) {
            return scheme != "https" && scheme != "http" && scheme != "about"
        }

        // Allow only trusted HTTPS VU URLs inside the authenticated WebView
        if (VuLmsWebViewSecurity.isAllowedInWebView(url)) {
            if (!allowManualLoginPage && VuLmsWebViewSecurity.isLoginRedirectUrl(url)) {
                mainHandler.post {
                    if (isActivityAlive) {
                        handleUnexpectedLoginRedirect(webViewRef)
                    }
                }
                return true
            }
            currentUrl = url
            return false
        }

        // Upgrade trusted HTTP VU URLs to HTTPS inside the WebView
        if (scheme == "http" && VuLmsCookieJar.isTrustedVuHost(parsed.host)) {
            val upgraded = parsed.buildUpon().scheme("https").build().toString()
            mainHandler.post {
                if (isActivityAlive) {
                    webViewRef?.loadUrl(upgraded)
                }
            }
            return true
        }

        // External HTTPS/HTTP links leave the authenticated WebView cleanly
        if (scheme == "https" || scheme == "http") {
            openInExternalBrowser(url)
            return true
        }

        // Block dangerous schemes (javascript:, file:, content:, data:)
        return true
    }

    private fun syncWebViewCookiesBack() {
        val urlsToSync = listOfNotNull(
            currentUrl.takeIf {
                VuLmsWebViewSecurity.isAllowedInWebView(it) &&
                    !VuLmsWebViewSecurity.isLoginRedirectUrl(it)
            },
            VuLmsWebViewSecurity.DEFAULT_HOME_URL
        ).distinct()

        for (url in urlsToSync) {
            VuLmsCookieJar.shared.syncFromAndroidWebView(url)
        }
        runCatching { CookieManager.getInstance()?.flush() }
    }

    private fun openInExternalBrowser(url: String) {
        val safeExternal = runCatching { Uri.parse(url) }.getOrNull() ?: return
        val scheme = safeExternal.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "https" && scheme != "http") return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, safeExternal))
        }
    }

    private fun destroyWebViewSafely(view: WebView?) {
        if (view == null) return
        if (!destroyedWebViews.add(view)) return

        runCatching {
            view.stopLoading()
            view.onPause()
            view.webChromeClient = null
            (view.parent as? ViewGroup)?.removeView(view)
            view.removeAllViews()
        }
        mainHandler.post {
            runCatching { view.destroy() }
        }
    }

    companion object {
        const val EXTRA_TARGET_URL = "extra_lms_target_url"

        fun createIntent(context: Context, targetUrl: String? = null): Intent {
            val sanitized = VuLmsWebViewSecurity.sanitizeVuUrl(targetUrl)
            return Intent(context, VuLmsWebViewActivity::class.java).apply {
                putExtra(EXTRA_TARGET_URL, sanitized)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VuLmsWebViewScreen(
    authState: LmsAuthUiState,
    isDesktopView: Boolean = false,
    isPageLoading: Boolean,
    loadProgress: Int,
    pageError: String?,
    canGoBack: Boolean,
    canGoForward: Boolean,
    webViewGeneration: Int,
    loadTrigger: Int,
    pendingLoadUrl: String,
    useSoftwareLayerFallback: Boolean = false,
    onWebViewCreated: (WebView) -> Unit,
    onWebViewReleased: (WebView) -> Unit = {},
    onShouldOverrideUrlLoading: (String, Boolean) -> Boolean,
    onPageStarted: (String?) -> Unit,
    onPageFinished: (WebView?, String?) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onReceivedError: (String) -> Unit,
    onReceivedSslError: (String) -> Unit,
    onRenderProcessGone: (WebView?, Boolean) -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onHome: () -> Unit,
    onToggleViewMode: () -> Unit = {},
    onOpenExternal: () -> Unit,
    onRetryAuth: () -> Unit,
    onManualSignInOnPage: () -> Unit
) {
    var localWebView by remember { mutableStateOf<WebView?>(null) }
    var lastHandledLoadKey by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Compact icon toolbar to maximize screen real estate for VU LMS
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lms_webview_toolbar")
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactToolbarIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close LMS Browser",
                        onClick = onClose,
                        testTag = "lms_webview_close_button"
                    )
                    CompactToolbarIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        enabled = canGoBack,
                        onClick = onBack,
                        testTag = "lms_webview_back_button"
                    )
                    CompactToolbarIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Forward",
                        enabled = canGoForward,
                        onClick = onForward,
                        testTag = "lms_webview_forward_button"
                    )
                    CompactToolbarIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Refresh",
                        onClick = onRefresh,
                        testTag = "lms_webview_refresh_button"
                    )
                    CompactToolbarIconButton(
                        icon = Icons.Default.Home,
                        contentDescription = "LMS Home",
                        onClick = onHome,
                        testTag = "lms_webview_home_button"
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    ViewModeToggleChip(
                        isDesktopView = isDesktopView,
                        onClick = onToggleViewMode,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("lms_webview_view_mode_button")
                    )
                }

                if (authState is LmsAuthUiState.Authenticating || isPageLoading) {
                    if (authState is LmsAuthUiState.Ready && loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { loadProgress / 100f },
                            color = VuInfoCyan,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                        )
                    } else {
                        LinearProgressIndicator(
                            color = VuInfoCyan,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                        )
                    }
                }
            }
        }

        // Main viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (authState is LmsAuthUiState.Ready) {
                key(webViewGeneration) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("lms_webview_surface"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                                }
                                if (useSoftwareLayerFallback) {
                                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                }

                                localWebView = this
                                onWebViewCreated(this)

                                runCatching {
                                    val cm = CookieManager.getInstance()
                                    cm?.setAcceptCookie(true)
                                    cm?.setAcceptThirdPartyCookies(this, true)
                                }

                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.loadsImagesAutomatically = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                configureWebViewViewportMode(this, isDesktopView)

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        onProgressChanged(newProgress)
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val url = request?.url?.toString().orEmpty()
                                        val isMainFrame = request?.isForMainFrame != false
                                        return onShouldOverrideUrlLoading(url, isMainFrame)
                                    }

                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: Bitmap?
                                    ) {
                                        onPageStarted(url)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        onPageFinished(view, url)
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        val host = runCatching { Uri.parse(error?.url.orEmpty()).host }
                                            .getOrNull()
                                            .orEmpty()
                                        onReceivedSslError(host)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            val desc = error?.description?.toString()
                                                ?.takeIf { it.isNotBlank() }
                                                ?: "Failed to load VU LMS page."
                                            onReceivedError(desc)
                                        }
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            detail?.didCrash() == true
                                        } else {
                                            true
                                        }
                                        onRenderProcessGone(view, crashed)
                                        return true
                                    }
                                }
                            }
                        },
                        update = { view ->
                            localWebView = view
                            onWebViewCreated(view)
                            val expectedUa = VuLmsWebViewSecurity.resolveUserAgent(isDesktopView)
                            if (view.settings.userAgentString != expectedUa) {
                                configureWebViewViewportMode(view, isDesktopView)
                            }
                        },
                        onRelease = { view ->
                            if (localWebView === view) {
                                localWebView = null
                            }
                            onWebViewReleased(view)
                        }
                    )
                }

                // Trigger loadUrl ONLY when loadTrigger or webViewGeneration explicitly changes.
                LaunchedEffect(loadTrigger, webViewGeneration, localWebView) {
                    val activeView = localWebView ?: return@LaunchedEffect
                    val loadKey = loadTrigger to webViewGeneration
                    if (loadTrigger > 0 && lastHandledLoadKey != loadKey) {
                        lastHandledLoadKey = loadKey
                        activeView.loadUrl(pendingLoadUrl)
                    }
                }
            }

            // Authentication overlay / classified error cards
            when (authState) {
                is LmsAuthUiState.Authenticating -> {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("lms_webview_auth_loading")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = VuInfoCyan,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Signing in to VU LMS...",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Establishing a fresh session before opening your page",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                is LmsAuthUiState.NetworkError -> {
                    LmsStateErrorCard(
                        icon = Icons.Default.CloudOff,
                        accentColor = VuWarningAmber,
                        title = "Connection Problem",
                        message = authState.message,
                        primaryLabel = "Retry",
                        onPrimaryClick = onRetryAuth,
                        testTag = "lms_webview_network_error"
                    )
                }

                is LmsAuthUiState.AuthError -> {
                    LmsStateErrorCard(
                        icon = Icons.Default.Lock,
                        accentColor = VuDangerRed,
                        title = "Sign-In Required",
                        message = authState.message,
                        primaryLabel = "Retry Sign-In",
                        onPrimaryClick = onRetryAuth,
                        secondaryLabel = "Sign In Manually",
                        onSecondaryClick = onManualSignInOnPage,
                        testTag = "lms_webview_auth_error"
                    )
                }

                is LmsAuthUiState.LoopStoppedError -> {
                    LmsStateErrorCard(
                        icon = Icons.Default.Warning,
                        accentColor = VuWarningAmber,
                        title = "Automatic Sign-In Paused",
                        message = authState.message,
                        primaryLabel = "Retry Sign-In",
                        onPrimaryClick = onRetryAuth,
                        secondaryLabel = "Sign In Manually",
                        onSecondaryClick = onManualSignInOnPage,
                        testTag = "lms_webview_loop_error"
                    )
                }

                is LmsAuthUiState.SslErrorState -> {
                    LmsStateErrorCard(
                        icon = Icons.Default.Lock,
                        accentColor = VuDangerRed,
                        title = "Certificate Verification Failed",
                        message = authState.message,
                        primaryLabel = "Retry",
                        onPrimaryClick = onRetryAuth,
                        testTag = "lms_webview_ssl_error"
                    )
                }

                is LmsAuthUiState.RendererCrashedError -> {
                    LmsStateErrorCard(
                        icon = Icons.Default.Warning,
                        accentColor = VuWarningAmber,
                        title = "Browser Renderer Stopped",
                        message = authState.message,
                        primaryLabel = "Reload Page",
                        onPrimaryClick = onRetryAuth,
                        secondaryLabel = "Open in External Browser",
                        onSecondaryClick = onOpenExternal,
                        testTag = "lms_webview_renderer_error"
                    )
                }

                is LmsAuthUiState.Ready -> {
                    if (pageError != null) {
                        LmsStateErrorCard(
                            icon = Icons.Default.CloudOff,
                            accentColor = VuWarningAmber,
                            title = "Page Could Not Load",
                            message = pageError,
                            primaryLabel = "Reload",
                            onPrimaryClick = onRefresh,
                            testTag = "lms_webview_page_error"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewModeToggleChip(
    isDesktopView: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isDesktopView) {
        VuInfoCyan.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val borderColor = if (isDesktopView) {
        VuInfoCyan.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    }
    val contentColor = if (isDesktopView) {
        VuInfoCyan
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val icon = if (isDesktopView) Icons.Default.Smartphone else Icons.Default.DesktopWindows
    val label = if (isDesktopView) "Mobile" else "Desktop"
    val description = if (isDesktopView) "Switch to Mobile View" else "Switch to Desktop View"

    Surface(
        shape = RoundedCornerShape(50),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (isDesktopView) FontWeight.Bold else FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

private fun configureWebViewViewportMode(view: WebView, isDesktopView: Boolean) {
    view.settings.loadWithOverviewMode = true
    view.settings.useWideViewPort = true
    view.settings.builtInZoomControls = true
    view.settings.displayZoomControls = false
    view.settings.textZoom = 100
    view.settings.userAgentString = VuLmsWebViewSecurity.resolveUserAgent(isDesktopView)
    view.setInitialScale(0)
}

private fun applyDesktopViewportOverride(view: WebView) {
    val script = """
        (function() {
            var meta = document.querySelector('meta[name="viewport"]');
            if (meta) {
                meta.setAttribute('content', 'width=1280');
            } else {
                meta = document.createElement('meta');
                meta.name = 'viewport';
                meta.content = 'width=1280';
                if (document.head) {
                    document.head.appendChild(meta);
                }
            }
        })();
    """.trimIndent()
    runCatching { view.evaluateJavascript(script, null) }
}

@Composable
private fun CompactToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    testTag: String
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun LmsStateErrorCard(
    icon: ImageVector,
    accentColor: androidx.compose.ui.graphics.Color,
    title: String,
    message: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    testTag: String
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = message,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onPrimaryClick,
                        colors = ButtonDefaults.buttonColors(containerColor = VuInfoCyan),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(primaryLabel, fontWeight = FontWeight.Bold)
                    }
                    if (secondaryLabel != null && onSecondaryClick != null) {
                        OutlinedButton(
                            onClick = onSecondaryClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text(secondaryLabel, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
