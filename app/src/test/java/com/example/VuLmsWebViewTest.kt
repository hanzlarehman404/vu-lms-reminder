package com.example

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ActivityEntity
import com.example.data.remote.VuInvalidCredentialsException
import com.example.data.remote.VuLmsCookieJar
import com.example.receiver.NotificationHelper
import com.example.ui.screens.LmsAuthUiState
import com.example.ui.screens.VuLmsWebViewActivity
import com.example.ui.screens.VuLmsWebViewScreen
import com.example.ui.screens.VuLmsWebViewSecurity
import com.example.ui.theme.VuLmsTheme
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException
import javax.net.ssl.SSLException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VuLmsWebViewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `sanitizeVuUrl upgrades http vu url and blocks external or unsafe schemes`() {
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl(null)
        )
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl("   ")
        )
        assertEquals(
            "https://vulms.vu.edu.pk/Courses/CS101.aspx?tab=1",
            VuLmsWebViewSecurity.sanitizeVuUrl("http://vulms.vu.edu.pk/Courses/CS101.aspx?tab=1")
        )
        assertEquals(
            "https://vulms.vu.edu.pk/Assignments/View.aspx?id=99",
            VuLmsWebViewSecurity.sanitizeVuUrl("https://vulms.vu.edu.pk/Assignments/View.aspx?id=99")
        )
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl("https://evil.example.com/phish")
        )
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl("javascript:alert(1)")
        )
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl("file:///etc/passwd")
        )
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            VuLmsWebViewSecurity.sanitizeVuUrl("content://com.example/data")
        )
    }

    @Test
    fun `isAllowedInWebView and isLoginRedirectUrl enforce strict trusted HTTPS checks`() {
        assertTrue(VuLmsWebViewSecurity.isAllowedInWebView("https://vulms.vu.edu.pk/Home.aspx"))
        assertTrue(VuLmsWebViewSecurity.isAllowedInWebView("https://my.vu.edu.pk/portal"))
        assertFalse(VuLmsWebViewSecurity.isAllowedInWebView("http://vulms.vu.edu.pk/Home.aspx"))
        assertFalse(VuLmsWebViewSecurity.isAllowedInWebView("https://google.com"))
        assertFalse(VuLmsWebViewSecurity.isAllowedInWebView("javascript:void(0)"))

        assertTrue(VuLmsWebViewSecurity.isLoginRedirectUrl("https://vulms.vu.edu.pk/LMS_LP.aspx"))
        assertTrue(
            VuLmsWebViewSecurity.isLoginRedirectUrl(
                "https://vulms.vu.edu.pk/LMS_LP.aspx?ReturnUrl=%2FHome.aspx"
            )
        )
        assertFalse(VuLmsWebViewSecurity.isLoginRedirectUrl("https://evil.com/LMS_LP.aspx"))
        assertFalse(VuLmsWebViewSecurity.isLoginRedirectUrl("https://vulms.vu.edu.pk/Home.aspx"))
    }

    @Test
    fun `classifyLoginFailure separates network errors from invalid credentials and ssl failures`() {
        val fetchNetworkError = VuLmsWebViewSecurity.classifyLoginFailure(
            error = IOException("Connection timed out"),
            duringPageFetch = true
        )
        assertTrue(fetchNetworkError is LmsAuthUiState.NetworkError)

        val submitNetworkError = VuLmsWebViewSecurity.classifyLoginFailure(
            error = IOException("VU LMS server unavailable (HTTP 503)"),
            duringPageFetch = false
        )
        assertTrue(submitNetworkError is LmsAuthUiState.NetworkError)

        val authError = VuLmsWebViewSecurity.classifyLoginFailure(
            error = VuInvalidCredentialsException("Invalid Student ID or Password"),
            duringPageFetch = false
        )
        assertTrue(authError is LmsAuthUiState.AuthError)
        assertEquals("Invalid Student ID or Password", (authError as LmsAuthUiState.AuthError).message)

        val sslError = VuLmsWebViewSecurity.classifyLoginFailure(
            error = SSLException("Handshake failed"),
            duringPageFetch = false
        )
        assertTrue(sslError is LmsAuthUiState.SslErrorState)
    }

    @Test
    fun `mergeCookiesFromHeader preserves HttpOnly Secure Path Domain and Expiry of existing OkHttp cookies`() {
        val jar = VuLmsCookieJar()
        val url = "https://vulms.vu.edu.pk/Home.aspx".toHttpUrl()
        val expectedExpiry = System.currentTimeMillis() + 3_600_000L

        val initialSession = Cookie.Builder()
            .name("ASP.NET_SessionId")
            .value("initial_token")
            .hostOnlyDomain("vulms.vu.edu.pk")
            .path("/")
            .expiresAt(expectedExpiry)
            .secure()
            .httpOnly()
            .build()

        jar.saveFromResponse(url, listOf(initialSession))

        // WebView CookieManager.getCookie() strips HttpOnly, Secure, Path, Expiry and returns only name=value pairs
        jar.mergeCookiesFromHeader(
            url = url,
            rawCookieHeader = "ASP.NET_SessionId=refreshed_token; ui_pref=compact"
        )

        val stored = jar.loadForRequest(url)
        val mergedSession = stored.firstOrNull { it.name == "ASP.NET_SessionId" }
        assertNotNull(mergedSession)
        assertEquals("refreshed_token", mergedSession!!.value)
        assertTrue(mergedSession.httpOnly)
        assertTrue(mergedSession.secure)
        assertTrue(mergedSession.hostOnly)
        assertEquals("vulms.vu.edu.pk", mergedSession.domain)
        assertEquals("/", mergedSession.path)
        assertEquals(expectedExpiry, mergedSession.expiresAt)

        val addedPref = stored.firstOrNull { it.name == "ui_pref" }
        assertNotNull(addedPref)
        assertEquals("compact", addedPref!!.value)
        assertTrue(addedPref.hostOnly)
        assertTrue(addedPref.secure)
    }

    @Test
    fun `mergeCookiesFromHeader rejects untrusted or non-HTTPS URLs`() {
        val jar = VuLmsCookieJar()
        val untrustedUrl = "https://evil.example.com/Home.aspx".toHttpUrl()
        val insecureVuUrl = "http://vulms.vu.edu.pk/Home.aspx".toHttpUrl()

        jar.mergeCookiesFromHeader(untrustedUrl, "ASP.NET_SessionId=stolen")
        jar.mergeCookiesFromHeader(insecureVuUrl, "ASP.NET_SessionId=downgraded")

        assertTrue(jar.loadForRequest(untrustedUrl).isEmpty())
        assertTrue(jar.loadForRequest(insecureVuUrl).isEmpty())
    }

    @Test
    fun `deadline notification Open LMS action targets VuLmsWebViewActivity with sanitized target URL`() {
        val activity = ActivityEntity(
            id = "act_1",
            title = "Assignment 1",
            courseCode = "CS101",
            semester = "Fall 2026",
            activityType = "Assignment",
            startDate = System.currentTimeMillis() - 60_000L,
            endDate = System.currentTimeMillis() + 3_600_000L,
            isExpired = false,
            isCompleted = false,
            url = "https://vulms.vu.edu.pk/Assignments/Submit.aspx?id=7",
            colorHex = "#36A3F7"
        )

        val helper = NotificationHelper(context)
        helper.showDeadlineNotification(activity = activity, hoursRemaining = 1, isUrgent = false)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = Shadows.shadowOf(nm).getNotification(activity.id.hashCode())
        assertNotNull(posted)

        val openLmsAction = posted.actions.firstOrNull { it.title == "Open LMS" }
        assertNotNull(openLmsAction)

        val pendingShadow = Shadows.shadowOf(openLmsAction!!.actionIntent)
        val savedIntent: Intent = pendingShadow.savedIntent
        assertEquals(VuLmsWebViewActivity::class.java.name, savedIntent.component?.className)
        assertEquals(
            "https://vulms.vu.edu.pk/Assignments/Submit.aspx?id=7",
            savedIntent.getStringExtra(VuLmsWebViewActivity.EXTRA_TARGET_URL)
        )
    }

    @Test
    fun `resolveUserAgent switches cleanly between mobile and desktop user agents`() {
        val mobileUa = VuLmsWebViewSecurity.resolveUserAgent(isDesktopView = false)
        val desktopUa = VuLmsWebViewSecurity.resolveUserAgent(isDesktopView = true)

        assertTrue(mobileUa.contains("Mobile"))
        assertFalse(desktopUa.contains("Mobile"))
        assertTrue(desktopUa.contains("Windows NT"))
    }

    @Test
    fun `VuLmsWebViewScreen hides title and external button and toggles mobile desktop view`() {
        var closed = false
        var backed = false
        var forwarded = false
        var refreshed = false
        var homed = false
        var toggledCount = 0
        val isDesktopState = androidx.compose.runtime.mutableStateOf(false)

        composeRule.setContent {
            VuLmsTheme {
                VuLmsWebViewScreen(
                    authState = LmsAuthUiState.Authenticating,
                    isDesktopView = isDesktopState.value,
                    isPageLoading = false,
                    loadProgress = 0,
                    pageError = null,
                    canGoBack = true,
                    canGoForward = true,
                    webViewGeneration = 0,
                    loadTrigger = 0,
                    pendingLoadUrl = VuLmsWebViewSecurity.DEFAULT_HOME_URL,
                    onWebViewCreated = {},
                    onShouldOverrideUrlLoading = { _, _ -> false },
                    onPageStarted = {},
                    onPageFinished = { _, _ -> },
                    onProgressChanged = {},
                    onReceivedError = {},
                    onReceivedSslError = {},
                    onRenderProcessGone = { _, _ -> },
                    onClose = { closed = true },
                    onBack = { backed = true },
                    onForward = { forwarded = true },
                    onRefresh = { refreshed = true },
                    onHome = { homed = true },
                    onToggleViewMode = {
                        toggledCount++
                        isDesktopState.value = !isDesktopState.value
                    },
                    onOpenExternal = {},
                    onRetryAuth = {},
                    onManualSignInOnPage = {}
                )
            }
        }

        composeRule.onNodeWithTag("lms_webview_toolbar").assertIsDisplayed()
        composeRule.onNodeWithTag("lms_webview_auth_loading").assertIsDisplayed()
        composeRule.onNodeWithText("Signing in to VU LMS...").assertIsDisplayed()

        // Title and external browser toolbar button are removed
        composeRule.onNodeWithTag("lms_webview_title").assertDoesNotExist()
        composeRule.onNodeWithTag("lms_webview_external_button").assertDoesNotExist()

        composeRule.onNodeWithTag("lms_webview_close_button").performClick()
        composeRule.onNodeWithTag("lms_webview_back_button").performClick()
        composeRule.onNodeWithTag("lms_webview_forward_button").performClick()
        composeRule.onNodeWithTag("lms_webview_refresh_button").performClick()
        composeRule.onNodeWithTag("lms_webview_home_button").performClick()

        // View mode toggle starts in Mobile (offers "Desktop") and toggles to Desktop (offers "Mobile")
        composeRule.onNodeWithTag("lms_webview_view_mode_button").assertIsDisplayed()
        composeRule.onNodeWithText("Desktop").assertIsDisplayed()
        composeRule.onNodeWithTag("lms_webview_view_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Mobile").assertIsDisplayed()

        assertTrue(closed)
        assertTrue(backed)
        assertTrue(forwarded)
        assertTrue(refreshed)
        assertTrue(homed)
        assertEquals(1, toggledCount)
        assertTrue(isDesktopState.value)
    }

    @Test
    fun `VuLmsWebViewScreen shows loop stopped UI with bounded retry and manual fallback actions`() {
        var retried = false
        var manualSignIn = false

        composeRule.setContent {
            VuLmsTheme {
                VuLmsWebViewScreen(
                    authState = LmsAuthUiState.LoopStoppedError(
                        "VU LMS returned to the sign-in page again."
                    ),
                    isPageLoading = false,
                    loadProgress = 0,
                    pageError = null,
                    canGoBack = false,
                    canGoForward = false,
                    webViewGeneration = 0,
                    loadTrigger = 0,
                    pendingLoadUrl = VuLmsWebViewSecurity.DEFAULT_HOME_URL,
                    onWebViewCreated = {},
                    onShouldOverrideUrlLoading = { _, _ -> false },
                    onPageStarted = {},
                    onPageFinished = { _, _ -> },
                    onProgressChanged = {},
                    onReceivedError = {},
                    onReceivedSslError = {},
                    onRenderProcessGone = { _, _ -> },
                    onClose = {},
                    onBack = {},
                    onForward = {},
                    onRefresh = {},
                    onHome = {},
                    onOpenExternal = {},
                    onRetryAuth = { retried = true },
                    onManualSignInOnPage = { manualSignIn = true }
                )
            }
        }

        composeRule.onNodeWithTag("lms_webview_loop_error").assertIsDisplayed()
        composeRule.onNodeWithText("Automatic Sign-In Paused").assertIsDisplayed()
        composeRule.onNodeWithText("Retry Sign-In").performClick()
        composeRule.onNodeWithText("Sign In Manually").performClick()

        assertTrue(retried)
        assertTrue(manualSignIn)
    }

    @Test
    fun `VuLmsWebViewScreen shows renderer stopped fallback with reload and external browser actions`() {
        var reloaded = false
        var openedExternal = false

        composeRule.setContent {
            VuLmsTheme {
                VuLmsWebViewScreen(
                    authState = LmsAuthUiState.RendererCrashedError(
                        "The embedded browser stopped while loading this page."
                    ),
                    isPageLoading = false,
                    loadProgress = 0,
                    pageError = null,
                    canGoBack = false,
                    canGoForward = false,
                    webViewGeneration = 0,
                    loadTrigger = 0,
                    pendingLoadUrl = VuLmsWebViewSecurity.DEFAULT_HOME_URL,
                    onWebViewCreated = {},
                    onShouldOverrideUrlLoading = { _, _ -> false },
                    onPageStarted = {},
                    onPageFinished = { _, _ -> },
                    onProgressChanged = {},
                    onReceivedError = {},
                    onReceivedSslError = {},
                    onRenderProcessGone = { _, _ -> },
                    onClose = {},
                    onBack = {},
                    onForward = {},
                    onRefresh = {},
                    onHome = {},
                    onOpenExternal = { openedExternal = true },
                    onRetryAuth = { reloaded = true },
                    onManualSignInOnPage = {}
                )
            }
        }

        composeRule.onNodeWithTag("lms_webview_renderer_error").assertIsDisplayed()
        composeRule.onNodeWithText("Browser Renderer Stopped").assertIsDisplayed()
        composeRule.onNodeWithText("Reload Page").performClick()
        composeRule.onNodeWithText("Open in External Browser").performClick()

        assertTrue(reloaded)
        assertTrue(openedExternal)
    }
}
