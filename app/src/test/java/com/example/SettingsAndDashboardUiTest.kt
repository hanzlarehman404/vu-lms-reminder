package com.example

import android.content.Context
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.Insets as CoreInsets
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.model.ChallanEntity
import com.example.data.remote.VuLmsNetworkService
import com.example.ui.components.AppDocsDialog
import com.example.ui.screens.CardPaymentDialog
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.OneBillPaymentDialog
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudentPortalScreen
import com.example.receiver.UrgentAlarmScreen
import com.example.ui.theme.VuLmsTheme
import com.example.ui.viewmodel.DashboardStats
import com.example.ui.viewmodel.LoginUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsAndDashboardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: PreferencesManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager(context)
    }

    @Test
    fun `dashboard renders formatted student greeting above nearest deadline`() {
        composeRule.setContent {
            VuLmsTheme {
                DashboardScreen(
                    stats = DashboardStats(),
                    activities = emptyList(),
                    selectedStatus = "ALL",
                    selectedActivityType = "ALL",
                    showUpcomingOnly = false,
                    searchQuery = "",
                    studentId = "BC230401234",
                    studentName = "MUHAMMAD HANZLA",
                    lastSyncTime = 0L,
                    isSyncing = false,
                    syncMessage = null,
                    onStatusSelected = {},
                    onActivityTypeSelected = {},
                    onToggleUpcomingOnly = {},
                    onSearchQueryChanged = {},
                    onSyncNow = {},
                    onClearSyncMessage = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_greeting_header").assertIsDisplayed()
        composeRule.onNodeWithText("Hi Muhammad Hanzla,").assertIsDisplayed()
        composeRule.onNodeWithText("Have a look at your activities and upcoming deadlines.").assertIsDisplayed()
    }

    @Test
    fun `dashboard renders trailing Activity filter chip and dispatches selection`() {
        var selectedType = "All"
        composeRule.setContent {
            VuLmsTheme {
                DashboardScreen(
                    stats = DashboardStats(allCount = 6, totalPending = 6),
                    activities = emptyList(),
                    selectedStatus = "Pending",
                    selectedActivityType = selectedType,
                    showUpcomingOnly = false,
                    searchQuery = "",
                    studentId = "BC230401234",
                    studentName = "MUHAMMAD HANZLA",
                    lastSyncTime = 0L,
                    isSyncing = false,
                    syncMessage = null,
                    typeCounts = mapOf(
                        "All" to 6,
                        "Assignment" to 1,
                        "Quiz" to 1,
                        "GDB" to 1,
                        "Practical" to 1,
                        "Activity" to 2
                    ),
                    onStatusSelected = {},
                    onActivityTypeSelected = { selectedType = it },
                    onToggleUpcomingOnly = {},
                    onSearchQueryChanged = {},
                    onSyncNow = {},
                    onClearSyncMessage = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("activity_type_filter_row"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activity_type_filter_row")
            .performScrollToNode(hasTestTag("type_filter_activity"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("type_filter_activity").assertIsDisplayed()
        composeRule.onNodeWithText("📌 Activity (2)").assertIsDisplayed()
        composeRule.onNodeWithTag("type_filter_activity").performClick()
        composeRule.waitForIdle()

        assertEquals("Activity", selectedType)
    }

    @Test
    fun `settings screen shows clean top sign out separated autosync mute toggle tappable ringtone and developer heading`() {
        composeRule.setContent {
            VuLmsTheme {
                SettingsScreen(
                    prefs = prefs,
                    studentId = "BC230401234",
                    onLogout = {},
                    onCheckUpdate = {},
                    onSetTheme = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Top-bar Sign Out icon button (roll no should not appear in Settings body)
        composeRule.onNodeWithTag("logout_button").assertIsDisplayed()
        composeRule.onNodeWithText("BC230401234").assertDoesNotExist()

        // Separated Auto-Sync card above Daily Routine Sync
        composeRule.onNodeWithText("App Launch Synchronization").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_sync_launch_switch").assertIsDisplayed()

        // Alerts & Notifications revised controls
        composeRule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasTestTag("mute_notifications_switch"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("enable_notifications_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("mute_notifications_switch").assertIsDisplayed()

        composeRule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasTestTag("pick_notification_tone_button"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pick_notification_tone_button").assertIsDisplayed()
        composeRule.onNodeWithTag("preview_notification_tone_button").assertIsDisplayed()
        composeRule.onNodeWithText("Browse List").assertDoesNotExist()

        // Muting notifications silences audio preference and hides ringtone selector
        composeRule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasTestTag("mute_notifications_switch"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mute_notifications_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(prefs.isAlarmSoundEnabled())
        composeRule.onNodeWithTag("pick_notification_tone_button").assertDoesNotExist()

        // New alarm volume & timeout controls: default off / 2 min, toggleable and clearly distinguish app mute
        composeRule.onNodeWithTag("force_max_alarm_volume_switch")
            .performScrollTo()
        composeRule.waitForIdle()
        assertFalse(prefs.isForceMaxAlarmVolumeEnabled())
        assertFalse(prefs.isOverrideMuteForUrgentAlarmEnabled())
        assertEquals(120, prefs.getAlarmTimeoutSeconds())

        composeRule.onNodeWithTag("force_max_alarm_volume_switch").performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertTrue(prefs.isForceMaxAlarmVolumeEnabled())

        composeRule.onNodeWithTag("override_mute_urgent_alarm_switch")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("override_mute_urgent_alarm_switch").performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertTrue(prefs.isOverrideMuteForUrgentAlarmEnabled())

        composeRule.onNodeWithTag("alarm_timeout_chip_300")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("alarm_timeout_chip_300").performClick()
        composeRule.waitForIdle()
        assertEquals(300, prefs.getAlarmTimeoutSeconds())
        composeRule.onNodeWithText("Android Silent Mode and Do Not Disturb", substring = true).assertIsDisplayed()

        // Developer & Support card has explicit heading and Report an Issue button
        composeRule.onAllNodes(hasScrollAction())[0]
            .performScrollToNode(hasTestTag("report_issue_button"))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Developer & Support").assertIsDisplayed()
        composeRule.onNodeWithTag("report_issue_button").assertIsDisplayed()

        // Clicking top-bar Sign Out opens confirmation dialog
        composeRule.onNodeWithTag("logout_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Sign Out").assertIsDisplayed()
    }

    @Test
    fun `app docs dialog fetches and renders markdown readme and supports offline fallback`() {
        assertEquals(
            "https://raw.githubusercontent.com/hanzlarehman404/vu-lms-reminder/default/README.md",
            VuLmsNetworkService.README_DEFAULT_URL
        )

        var shouldFail = false
        val sampleReadme = """
            # VU LMS Activity Reminder
            ## Key Highlights
            - Supports **custom notification tones** and `README.md` sync.
            > Browser session notice works cleanly.
        """.trimIndent()

        composeRule.setContent {
            VuLmsTheme {
                AppDocsDialog(
                    onDismiss = {},
                    fetchReadme = {
                        if (shouldFail) Result.failure(IOException("Offline"))
                        else Result.success(sampleReadme)
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("docs_markdown_content").assertIsDisplayed()
        composeRule.onNodeWithText("VU LMS Activity Reminder").assertIsDisplayed()
        composeRule.onNodeWithText("Key Highlights").assertIsDisplayed()

        // Switch to error state and trigger refresh -> Offline Guide fallback works
        shouldFail = true
        composeRule.onNodeWithTag("refresh_docs_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("docs_error_state").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Guide").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1. VU LMS Activity Reminder").assertIsDisplayed()
    }

    @Test
    fun `login screen renders hero header highlights and validates empty submission`() {
        composeRule.setContent {
            VuLmsTheme {
                LoginScreen(
                    loginState = LoginUiState.Idle,
                    isPrivacyAccepted = true,
                    onAcceptPrivacy = {},
                    onLogin = { _, _ -> },
                    onResetLoginState = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("VU LMS Reminder").assertIsDisplayed()
        composeRule.onNodeWithText("👋 Student Sign In").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Enter your VU LMS credentials to sync").assertDoesNotExist()
        composeRule.onNodeWithText("🛡️ Encrypted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("student_id_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Verify SHA256 & Sign In").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Smart Alarms").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Auto Sync").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Privacy First").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("✨ Built for Virtual University Students").assertDoesNotExist()
        composeRule.onNodeWithTag("open_source_github_link").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Open Source on GitHub").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("login_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Please enter your VU Student ID (e.g. bc240417499)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `card payment dialog renders compact header and omits bank alfalah ready line`() {
        val sampleChallan = ChallanEntity(
            challanNo = "2026111601",
            challanType = "Semester Fee",
            payableAmount = "15,500",
            paidAmount = "0",
            balance = "15,500",
            dueDate = "2026-11-30",
            paidDate = "",
            isPaid = false
        )

        composeRule.setContent {
            VuLmsTheme {
                CardPaymentDialog(
                    challan = sampleChallan,
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("VU Card Payment").assertIsDisplayed()
        composeRule.onNodeWithText("Challan #2026111601 • PKR 15,500").assertIsDisplayed()
        composeRule.onNodeWithTag("card_payment_open_browser_button").assertIsDisplayed()
        composeRule.onNodeWithText("Open Bank URL").assertDoesNotExist()
        composeRule.onNodeWithText("Bank Alfalah gateway ready", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("IPG", substring = true).assertDoesNotExist()
    }

    @Test
    fun `challan card displays Pay with Card without IPG`() {
        val sampleChallan = ChallanEntity(
            challanNo = "2026111602",
            challanType = "Semester Fee",
            payableAmount = "18,000",
            paidAmount = "0",
            balance = "18,000",
            dueDate = "2026-12-15",
            paidDate = "Unpaid",
            isPaid = false
        )

        composeRule.setContent {
            VuLmsTheme {
                com.example.ui.screens.ChallanCardItem(
                    challan = sampleChallan,
                    onOpen1Bill = {},
                    onOpenCardPayment = {},
                    onOpenPrintVoucher = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Pay via 1Bill").assertIsDisplayed()
        composeRule.onNodeWithText("Print Challan").assertIsDisplayed()
        composeRule.onNodeWithText("Pay with Card (Visa / MasterCard)").assertIsDisplayed()
        composeRule.onNodeWithText("Status: Unpaid").assertIsDisplayed()
        composeRule.onNodeWithText("Paid: Unpaid", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("IPG", substring = true).assertDoesNotExist()
    }

    @Test
    fun `account book places All pill first while selecting Pending by default`() {
        val pendingChallan = ChallanEntity(
            challanNo = "2026111603",
            challanType = "Tuition Fee",
            payableAmount = "12,000",
            paidAmount = "0",
            balance = "12,000",
            dueDate = "2026-12-20",
            paidDate = "Unpaid",
            isPaid = false
        )
        val paidChallan = ChallanEntity(
            challanNo = "2026111604",
            challanType = "Admission Fee",
            payableAmount = "5,000",
            paidAmount = "5,000",
            balance = "0",
            dueDate = "2026-10-01",
            paidDate = "2026-09-28",
            isPaid = true
        )

        composeRule.setContent {
            VuLmsTheme {
                com.example.ui.screens.AccountBookScreen(
                    challans = listOf(pendingChallan, paidChallan),
                    isSyncing = false,
                    onSyncNow = {}
                )
            }
        }
        composeRule.waitForIdle()

        val allBounds = composeRule.onNodeWithTag("fee_stat_pill_All").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pendingBounds = composeRule.onNodeWithTag("fee_stat_pill_Pending").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(
            "All pill should appear before Pending pill",
            allBounds.left < pendingBounds.left
        )
        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Pending Challans (1)"))
        composeRule.onNodeWithText("Pending Challans (1)").assertIsDisplayed()
        composeRule.onNodeWithText("Admission Fee").assertDoesNotExist()

        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("fee_stat_pill_All"))
        composeRule.onNodeWithTag("fee_stat_pill_All").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("All Challans (2)"))
        composeRule.onNodeWithText("All Challans (2)").assertIsDisplayed()
    }

    @Test
    fun `saved student ecard omits saved offline text and 1bill dialog shows copy`() {
        val tempPdf = java.io.File(context.cacheDir, "bc240417499.pdf").apply {
            writeText("%PDF-1.4\n%test\n")
        }

        composeRule.setContent {
            VuLmsTheme {
                StudentPortalScreen(
                    studentProfile = com.example.data.model.StudentProfile(studentId = "BC240417499"),
                    currentSubjects = emptyList(),
                    studentAvatarFile = null,
                    isDownloadingECard = false,
                    eCardFile = tempPdf,
                    eCardMessage = null,
                    isSyncing = false,
                    onDownloadECard = {},
                    onSyncNow = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Saved Offline", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Official Digital ID").assertIsDisplayed()
        composeRule.onNodeWithText("View E-Card").assertIsDisplayed()
        tempPdf.delete()
    }

    @Test
    fun `one bill payment dialog labels button as copy`() {
        val sampleChallan = ChallanEntity(
            challanNo = "2026111601",
            challanType = "Semester Fee",
            payableAmount = "15,500",
            paidAmount = "0",
            balance = "15,500",
            dueDate = "2026-11-30",
            paidDate = "",
            isPaid = false
        )

        composeRule.setContent {
            VuLmsTheme {
                OneBillPaymentDialog(
                    challan = sampleChallan,
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("one_bill_copy_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Copy").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Copy Voucher").assertDoesNotExist()
    }

    @Test
    fun `nested dashboard scaffold leaves no blank row above bottom bar and renders compact top bar logo`() {
        var contentContainerBottomPx = -1f
        var navBarTopPx = -1f
        var topBarTopPx = -1f
        var topBarBottomPx = -1f
        var logoWidthPx = -1f
        var logoHeightPx = -1f

        composeRule.setContent {
            val view = LocalView.current
            ViewCompat.setOnApplyWindowInsetsListener(view) { _, _ ->
                WindowInsetsCompat.Builder()
                    .setInsets(
                        WindowInsetsCompat.Type.statusBars(),
                        CoreInsets.of(0, 48, 0, 0)
                    )
                    .setInsets(
                        WindowInsetsCompat.Type.navigationBars(),
                        CoreInsets.of(0, 0, 0, 96)
                    )
                    .build()
            }
            ViewCompat.requestApplyInsets(view)

            VuLmsTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                    bottomBar = {
                        NavigationBar(
                            modifier = Modifier
                                .testTag("main_navigation_bar")
                                .onGloballyPositioned { coords ->
                                    navBarTopPx = coords.boundsInRoot().top
                                }
                        ) {
                            NavigationBarItem(
                                selected = true,
                                onClick = {},
                                icon = {},
                                label = { Text("Activities") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .onGloballyPositioned { coords ->
                                contentContainerBottomPx = coords.boundsInRoot().bottom
                            }
                    ) {
                        DashboardScreen(
                            stats = DashboardStats(),
                            activities = emptyList(),
                            selectedStatus = "All",
                            selectedActivityType = "All",
                            showUpcomingOnly = false,
                            searchQuery = "",
                            studentId = "BC230401234",
                            studentName = "MUHAMMAD HANZLA",
                            lastSyncTime = 0L,
                            isSyncing = false,
                            syncMessage = null,
                            onStatusSelected = {},
                            onActivityTypeSelected = {},
                            onToggleUpcomingOnly = {},
                            onSearchQueryChanged = {},
                            onSyncNow = {},
                            onClearSyncMessage = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val logoBounds = composeRule.onNodeWithTag("top_bar_vu_logo")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        logoWidthPx = logoBounds.width
        logoHeightPx = logoBounds.height

        val topBarBounds = composeRule.onNodeWithTag("screen_top_app_bar")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        topBarTopPx = topBarBounds.top
        topBarBottomPx = topBarBounds.bottom

        val bodyBounds = composeRule.onNodeWithTag("dashboard_body_container")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot

        // Top bar starts at root top (no extra outer status bar gap above TopAppBar)
        assertEquals(0f, topBarTopPx, 2f)
        // Logo is square 36.dp (no wide 16:10 blank gap)
        assertEquals(logoHeightPx, logoWidthPx, 2f)
        // Both Surface container and Dashboard inner body touch top of NavigationBar (no blank row above tabs)
        assertEquals(navBarTopPx, contentContainerBottomPx, 2f)
        assertEquals(navBarTopPx, bodyBounds.bottom, 2f)
        // TopAppBar stays compact without double top inset
        val singleBarExpectedMaxPx = with(composeRule.density) { 120.dp.toPx() }
        org.junit.Assert.assertTrue(
            "TopAppBar height ($topBarBottomPx px) should not double-apply status bar insets",
            topBarBottomPx <= singleBarExpectedMaxPx
        )
    }

    @Test
    fun `dashboard search bar has full height for unclipped placeholder and urgent alarm centers dismiss button`() {
        composeRule.setContent {
            VuLmsTheme {
                DashboardScreen(
                    stats = DashboardStats(),
                    activities = emptyList(),
                    selectedStatus = "All",
                    selectedActivityType = "All",
                    showUpcomingOnly = false,
                    searchQuery = "",
                    studentId = "BC230401234",
                    studentName = "MUHAMMAD HANZLA",
                    lastSyncTime = 0L,
                    isSyncing = false,
                    syncMessage = null,
                    onStatusSelected = {},
                    onActivityTypeSelected = {},
                    onToggleUpcomingOnly = {},
                    onSearchQueryChanged = {},
                    onSyncNow = {},
                    onClearSyncMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTestTag("search_input"))
        composeRule.waitForIdle()

        val searchNode = composeRule.onNodeWithTag("search_input").assertIsDisplayed()
        val searchHeightPx = searchNode.fetchSemanticsNode().boundsInRoot.height
        val minExpectedSearchPx = with(composeRule.density) { 52.dp.toPx() }
        org.junit.Assert.assertTrue(
            "Search bar height ($searchHeightPx px) must be >= $minExpectedSearchPx px to avoid clipping placeholder",
            searchHeightPx >= minExpectedSearchPx
        )
        composeRule.onNodeWithText("Search by course or title...").assertIsDisplayed()
    }

    @Test
    fun `urgent alarm screen renders centered visible dismiss button`() {
        var dismissed = false
        composeRule.setContent {
            VuLmsTheme(darkTheme = true) {
                UrgentAlarmScreen(
                    title = "Assignment 1",
                    courseCode = "CS301",
                    endDate = System.currentTimeMillis() + 3_600_000L,
                    onDismiss = { dismissed = true },
                    onSnooze = {},
                    onOkAndResync = {},
                    onOpenLms = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dismissButton = composeRule.onNodeWithTag("alarm_dismiss_button")
            .performScrollTo()
            .assertIsDisplayed()
        val buttonBounds = dismissButton.fetchSemanticsNode().boundsInRoot
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val buttonCenterX = (buttonBounds.left + buttonBounds.right) / 2f
        val rootCenterX = (rootBounds.left + rootBounds.right) / 2f
        assertEquals(rootCenterX, buttonCenterX, 4f)

        dismissButton.performClick()
        composeRule.waitForIdle()
        org.junit.Assert.assertTrue(dismissed)
    }
}
