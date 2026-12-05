package com.example

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.model.ActivityEntity
import com.example.data.model.ChallanEntity
import com.example.receiver.AlarmBroadcastReceiver
import com.example.receiver.AlarmScheduler
import com.example.receiver.FeeAlertKind
import com.example.receiver.FeeReminderEvaluator
import com.example.receiver.FeeRoutinePhase
import com.example.receiver.NotificationHelper
import com.example.receiver.UrgentAlarmActivity
import com.example.receiver.UrgentAlarmScreen
import com.example.ui.screens.AccountBookScreen
import com.example.ui.screens.VuLmsWebViewActivity
import com.example.ui.screens.VuLmsWebViewSecurity
import com.example.ui.theme.VuLmsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeeNotificationsAndAccountBookTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var prefs: PreferencesManager
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var alarmScheduler: AlarmScheduler
    private lateinit var notifManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager(app)
        notificationHelper = NotificationHelper(app)
        alarmScheduler = AlarmScheduler(app)
        notifManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifManager.cancelAll()
    }

    private fun dateStringOffsetDays(baseMillis: Long, offsetDays: Int): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseMillis
            add(Calendar.DAY_OF_YEAR, offsetDays)
        }
        return SimpleDateFormat("dd-MMM-yyyy", Locale.ENGLISH).format(Date(cal.timeInMillis))
    }

    private fun sampleChallan(
        challanNo: String,
        offsetDays: Int,
        baseMillis: Long = System.currentTimeMillis(),
        isPaid: Boolean = false
    ): ChallanEntity {
        return ChallanEntity(
            challanNo = challanNo,
            challanType = "Semester Fee",
            payableAmount = "12,500",
            paidAmount = if (isPaid) "12,500" else "0",
            balance = if (isPaid) "0" else "12,500",
            dueDate = dateStringOffsetDays(baseMillis, offsetDays),
            paidDate = if (isPaid) dateStringOffsetDays(baseMillis, -1) else "UnPaid",
            isPaid = isPaid
        )
    }

    @Test
    fun `graded activity routine and deadline notifications all include Open LMS button`() {
        val now = System.currentTimeMillis()
        notificationHelper.showMorningBriefingNotification(todayDueCount = 1, totalAvailableCount = 3, tomorrowCount = 1)
        notificationHelper.showMiddayCheckNotification(availableActivitiesCount = 3, todayDueCount = 1)
        notificationHelper.showDeadlineNotification(
            activity = ActivityEntity(
                id = "assign_101",
                title = "Assignment 1",
                courseCode = "CS201",
                semester = "Fall 2026",
                activityType = "Assignment",
                startDate = now - 3_600_000L,
                endDate = now + 2 * 3_600_000L,
                isExpired = false,
                isCompleted = false,
                url = "https://vulms.vu.edu.pk/Assignment/Submit.aspx?id=101",
                colorHex = "#36A3F7"
            ),
            hoursRemaining = 2L,
            isUrgent = false
        )

        val shadowNotifManager = Shadows.shadowOf(notifManager)
        val morning = shadowNotifManager.getNotification(10001)
        val midday = shadowNotifManager.getNotification(10002)
        val deadline = shadowNotifManager.getNotification("assign_101".hashCode())

        listOf(morning, midday, deadline).forEach { notification ->
            assertNotNull(notification)
            val openLmsAction = notification!!.actions.firstOrNull { it.title == "Open LMS" }
            assertNotNull("Expected Open LMS action on ${notification.extras.getString(Notification.EXTRA_TITLE)}", openLmsAction)
            val launchIntent = Shadows.shadowOf(openLmsAction!!.actionIntent).savedIntent
            assertEquals(VuLmsWebViewActivity::class.java.name, launchIntent.component?.className)
        }

        val deadlineAction = deadline!!.actions.first { it.title == "Open LMS" }
        assertEquals(
            "https://vulms.vu.edu.pk/Assignment/Submit.aspx?id=101",
            Shadows.shadowOf(deadlineAction.actionIntent).savedIntent.getStringExtra(VuLmsWebViewActivity.EXTRA_TARGET_URL)
        )
        val morningAction = morning!!.actions.first { it.title == "Open LMS" }
        assertEquals(
            VuLmsWebViewSecurity.DEFAULT_HOME_URL,
            Shadows.shadowOf(morningAction.actionIntent).savedIntent.getStringExtra(VuLmsWebViewActivity.EXTRA_TARGET_URL)
        )
    }

    @Test
    fun `fee notifications route body tap to Fees tab and Open Account Book action to authenticated AccountBook page`() {
        val challan = sampleChallan("901001", offsetDays = 0)
        notificationHelper.showFeeChallanNotification(
            challan = challan,
            kind = FeeAlertKind.DUE_TODAY,
            isUrgentAlarm = true
        )

        val shadowNotifManager = Shadows.shadowOf(notifManager)
        val notif = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("901001"))
        assertNotNull(notif)

        // Body tap opens MainActivity directly onto Fees tab (2)
        val contentIntent = Shadows.shadowOf(notif!!.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, contentIntent.component?.className)
        assertEquals(MainActivity.TAB_FEES, contentIntent.getIntExtra(MainActivity.EXTRA_TARGET_TAB, -1))

        // Open Account Book action launches VuLmsWebViewActivity with ACCOUNT_BOOK_URL
        val accountBookAction = notif.actions.firstOrNull { it.title == "Open Account Book" }
        assertNotNull(accountBookAction)
        val webIntent = Shadows.shadowOf(accountBookAction!!.actionIntent).savedIntent
        assertEquals(VuLmsWebViewActivity::class.java.name, webIntent.component?.className)
        assertEquals(
            VuLmsWebViewSecurity.ACCOUNT_BOOK_URL,
            webIntent.getStringExtra(VuLmsWebViewActivity.EXTRA_TARGET_URL)
        )

        // Full-screen urgent alarm intent carries fee metadata and AccountBook URL
        assertNotNull(notif.fullScreenIntent)
        val alarmIntent = Shadows.shadowOf(notif.fullScreenIntent).savedIntent
        assertEquals(UrgentAlarmActivity::class.java.name, alarmIntent.component?.className)
        assertTrue(alarmIntent.getBooleanExtra(UrgentAlarmActivity.EXTRA_IS_FEE_CHALLAN, false))
        assertEquals("901001", alarmIntent.getStringExtra(UrgentAlarmActivity.EXTRA_CHALLAN_NO))
        assertEquals(
            VuLmsWebViewSecurity.ACCOUNT_BOOK_URL,
            alarmIntent.getStringExtra(UrgentAlarmActivity.EXTRA_URL)
        )
    }

    @Test
    fun `overdue fee never fires loud alarm and obeys once-per-day notification limit while respecting toggles`() {
        val baseCal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 15, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val morningNow = baseCal.timeInMillis
        val middayNow = morningNow + 5 * 3_600_000L
        val eveningNow = morningNow + 12 * 3_600_000L
        val nextDayMorningNow = morningNow + 24 * 3_600_000L

        val dueToday = sampleChallan("111", offsetDays = 0, baseMillis = morningNow)
        val dueTomorrow = sampleChallan("222", offsetDays = 1, baseMillis = morningNow)
        val overdue = sampleChallan("333", offsetDays = -2, baseMillis = morningNow)
        val paid = sampleChallan("444", offsetDays = 0, baseMillis = morningNow, isPaid = true)
        val allChallans = listOf(dueToday, dueTomorrow, overdue, paid)

        val shadowNotifManager = Shadows.shadowOf(notifManager)

        // Morning: Due Today (non-urgent), Due Tomorrow (non-urgent), Overdue (once daily); Paid skipped
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = allChallans,
            phase = FeeRoutinePhase.MORNING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = morningNow
        )

        assertNotNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111")))
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111"))?.fullScreenIntent)
        assertNotNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("222")))
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("222"))?.fullScreenIntent)
        val morningOverdue = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("333"))
        assertNotNull(morningOverdue)
        assertNull("Overdue must never have full-screen alarm", morningOverdue?.fullScreenIntent)
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("444")))

        // Clear tray and run Midday on same day -> Overdue is throttled, Tomorrow skipped, Due Today still notifies without alarm
        notifManager.cancelAll()
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = allChallans,
            phase = FeeRoutinePhase.MIDDAY,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = middayNow
        )
        assertNotNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111")))
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111"))?.fullScreenIntent)
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("222")))
        assertNull("Overdue should not repeat on same day", shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("333")))

        // Clear tray and run Evening on same day -> Due Today gets urgent alarm, Tomorrow notifies non-urgently, Overdue still throttled
        notifManager.cancelAll()
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = allChallans,
            phase = FeeRoutinePhase.EVENING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = eveningNow
        )
        val eveningToday = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111"))
        assertNotNull(eveningToday)
        assertNotNull("Due today should trigger urgent alarm in Evening", eveningToday?.fullScreenIntent)
        val eveningTomorrow = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("222"))
        assertNotNull(eveningTomorrow)
        assertNull("Due tomorrow must not trigger loud alarm", eveningTomorrow?.fullScreenIntent)
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("333")))

        // Next day morning -> Overdue notifies again once for the new day (still no alarm)
        notifManager.cancelAll()
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = listOf(overdue),
            phase = FeeRoutinePhase.MORNING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = nextDayMorningNow
        )
        val nextDayOverdue = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("333"))
        assertNotNull(nextDayOverdue)
        assertNull(nextDayOverdue?.fullScreenIntent)

        // Direct call to showFeeChallanNotification with OVERDUE + isUrgentAlarm=true still suppresses fullScreenIntent
        notifManager.cancelAll()
        notificationHelper.showFeeChallanNotification(overdue, FeeAlertKind.OVERDUE, isUrgentAlarm = true, nowMillis = eveningNow)
        assertNull(shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("333"))?.fullScreenIntent)

        // Urgent alarm toggle OFF -> Evening due-today notification posts without fullScreenIntent
        notifManager.cancelAll()
        prefs.setNotificationSettings(enabled = true, urgentAlarm = false, sound = true, vibrate = true)
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = listOf(dueToday),
            phase = FeeRoutinePhase.EVENING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = eveningNow
        )
        val disabledUrgentToday = shadowNotifManager.getNotification(NotificationHelper.feeNotificationId("111"))
        assertNotNull(disabledUrgentToday)
        assertNull(disabledUrgentToday?.fullScreenIntent)

        // Notifications toggle OFF -> no fee notification at all
        notifManager.cancelAll()
        prefs.setNotificationSettings(enabled = false, urgentAlarm = true, sound = true, vibrate = true)
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = allChallans,
            phase = FeeRoutinePhase.EVENING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler,
            nowMillis = eveningNow
        )
        assertEquals(0, shadowNotifManager.allNotifications.size)
    }

    @Test
    fun `fee snooze schedules ACTION_FEE_ALARM and cancels cleanly when challan becomes paid`() {
        alarmScheduler.scheduleFeeSnooze("555123", delayMinutes = 15)

        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        val feeAlarmIntents = shadowAlarmManager.scheduledAlarms.mapNotNull { scheduled ->
            val intent = Shadows.shadowOf(scheduled.operation).savedIntent
            if (intent.action == AlarmBroadcastReceiver.ACTION_FEE_ALARM) intent else null
        }
        assertEquals(1, feeAlarmIntents.size)
        assertEquals("555123", feeAlarmIntents.first().getStringExtra(AlarmBroadcastReceiver.EXTRA_CHALLAN_NO))

        val paidChallan = sampleChallan("555123", offsetDays = 0, isPaid = true)
        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
            challans = listOf(paidChallan),
            phase = FeeRoutinePhase.EVENING,
            prefs = prefs,
            notificationHelper = notificationHelper,
            alarmScheduler = alarmScheduler
        )

        val remainingFeeAlarms = shadowAlarmManager.scheduledAlarms.filter { scheduled ->
            Shadows.shadowOf(scheduled.operation).savedIntent.action == AlarmBroadcastReceiver.ACTION_FEE_ALARM
        }
        assertTrue("Paid challan must cancel pending fee snooze alarm", remainingFeeAlarms.isEmpty())
    }

    @Test
    fun `account book screen shows Open Account Book button in both populated and cleared states`() {
        var openClicks = 0
        val sample = sampleChallan("888999", offsetDays = 2)

        composeRule.setContent {
            VuLmsTheme {
                AccountBookScreen(
                    challans = listOf(sample),
                    isSyncing = false,
                    onOpenAccountBook = { openClicks++ },
                    onSyncNow = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Pay via 1Bill Now").assertDoesNotExist()
        composeRule.onNodeWithTag("fee_countdown_pay_button").assertDoesNotExist()
        composeRule.onNodeWithTag("fee_open_account_book_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, openClicks)
    }

    @Test
    fun `account book cleared state also displays Open Account Book button`() {
        var openClicks = 0
        composeRule.setContent {
            VuLmsTheme {
                AccountBookScreen(
                    challans = emptyList(),
                    isSyncing = false,
                    onOpenAccountBook = { openClicks++ },
                    onSyncNow = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("empty_fee_countdown_card").assertIsDisplayed()
        composeRule.onNodeWithTag("fee_open_account_book_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, openClicks)
    }

    @Test
    fun `urgent alarm screen shows fee badge and Open Account Book button for fee challan alarms`() {
        composeRule.setContent {
            VuLmsTheme(darkTheme = true) {
                UrgentAlarmScreen(
                    title = "Semester Fee (#901001 • PKR 12,500)",
                    courseCode = "FEE CHALLAN",
                    endDate = System.currentTimeMillis() + 3_600_000L,
                    isFeeChallan = true,
                    onDismiss = {},
                    onSnooze = {},
                    onOkAndResync = {},
                    onOpenLms = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("🚨 FEE DUE TODAY 🚨").assertIsDisplayed()
        composeRule.onNodeWithText("Open Account Book").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `main activity deep link opens directly on Fees tab via launch intent and onNewIntent`() {
        prefs.saveLogin("BC240417499", "secret")
        prefs.setPrivacyAccepted(true)
        prefs.setHasPromptedAutoSync(true)
        prefs.setAutoSyncOnLaunch(false)

        val launchIntent = Intent(app, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TAB_FEES)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).setup()
        val defaultController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertTrue(activity.findViewById<android.view.View>(android.R.id.content) != null)

            // Verify launching on default tab then receiving onNewIntent with TAB_FEES updates selected tab
            val defaultActivity = defaultController.get()
            val newIntent = Intent(app, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_TARGET_TAB, MainActivity.TAB_FEES)
            }
            defaultController.newIntent(newIntent)
            val vmField = MainActivity::class.java.getDeclaredField("viewModel\$delegate")
            vmField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val vmLazy = vmField.get(defaultActivity) as Lazy<com.example.ui.viewmodel.MainViewModel>
            assertEquals(MainActivity.TAB_FEES, vmLazy.value.selectedTab.value)
            @Suppress("UNCHECKED_CAST")
            val launchVmLazy = vmField.get(activity) as Lazy<com.example.ui.viewmodel.MainViewModel>
            assertEquals(MainActivity.TAB_FEES, launchVmLazy.value.selectedTab.value)
        } finally {
            runCatching { defaultController.pause().stop().destroy() }
            runCatching { controller.pause().stop().destroy() }
        }
    }
}
