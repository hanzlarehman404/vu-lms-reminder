package com.example

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.ActivityEntity
import com.example.data.model.AppUpdateInfo
import com.example.data.model.RemoteNotificationItem
import com.example.data.remote.VuLmsNetworkService
import com.example.data.repository.VuLmsRepository
import com.example.receiver.AlarmBroadcastReceiver
import com.example.receiver.AlarmScheduler
import com.example.receiver.NotificationHelper
import com.example.ui.components.ManualNotificationsUiState
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ActivityCategoryAndNotificationTest {

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var prefs: PreferencesManager

    private class FakeNetworkService(
        var fetchResultProvider: () -> Result<List<RemoteNotificationItem>>
    ) : VuLmsNetworkService() {
        var fetchCalls: Int = 0
            private set

        override suspend fun checkAppUpdate(): Result<AppUpdateInfo> {
            return Result.failure(IOException("Skip update network call in unit test"))
        }

        override suspend fun fetchRemoteNotifications(): Result<List<RemoteNotificationItem>> {
            fetchCalls++
            return fetchResultProvider()
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = AppDatabase.getDatabase(app)
        runBlocking { db.activityDao().clearAll() }
        prefs = PreferencesManager(app)
    }

    @After
    fun tearDown() {
        runBlocking { db.activityDao().clearAll() }
    }

    private fun sampleActivity(
        id: String,
        title: String,
        type: String,
        startOffsetMs: Long = -3_600_000L,
        endOffsetMs: Long = 3 * 3_600_000L,
        isCompleted: Boolean = false
    ): ActivityEntity {
        val now = System.currentTimeMillis()
        return ActivityEntity(
            id = id,
            title = title,
            courseCode = "CS301",
            semester = "Fall 2026",
            activityType = type,
            startDate = now + startOffsetMs,
            endDate = now + endOffsetMs,
            isExpired = false,
            isCompleted = isCompleted,
            url = "https://vulms.vu.edu.pk/Activity/$id",
            colorHex = "#36A3F7"
        )
    }

    @Test
    fun `activity filter groups all non-4 types without excluding them from dashboard counts`() = runBlocking {
        val items = listOf(
            sampleActivity("a1", "Assignment 1", "Assignment"),
            sampleActivity("q1", "Quiz 1", "Quiz"),
            sampleActivity("g1", "GDB 1", "GDB"),
            sampleActivity("p1", "Practical 1", "Practical"),
            sampleActivity("o1", "Midterm Date Sheet", "Activity"),
            sampleActivity("c1", "Semester Fee Challan", "Challan")
        )
        db.activityDao().refreshAll(items)

        val fakeNetwork = FakeNetworkService { Result.success(emptyList()) }
        val repo = VuLmsRepository(app, db.activityDao(), prefs, fakeNetwork, AlarmScheduler(app))
        val viewModel = MainViewModel(app, repo)
        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())

        val statsJob = launch { viewModel.stats.collect() }
        val countsJob = launch { viewModel.activityTypeCounts.collect() }
        val filteredJob = launch { viewModel.filteredActivities.collect() }

        kotlinx.coroutines.withTimeout(5000) {
            while (viewModel.stats.value.allCount != 6) {
                shadowLooper.idle()
                kotlinx.coroutines.delay(50)
            }
        }

        // All Dashboard stats keep ALL 6 items (non-4 items are NOT excluded from counts)
        val stats = viewModel.stats.value
        assertEquals(6, stats.allCount)
        assertEquals(6, stats.totalPending)

        val counts = viewModel.activityTypeCounts.value
        assertEquals(6, counts["All"])
        assertEquals(1, counts["Assignment"])
        assertEquals(1, counts["Quiz"])
        assertEquals(1, counts["GDB"])
        assertEquals(1, counts["Practical"])
        assertEquals(2, counts["Activity"])

        viewModel.setActivityType("Activity")
        kotlinx.coroutines.withTimeout(5000) {
            while (viewModel.filteredActivities.value.size != 2) {
                shadowLooper.idle()
                kotlinx.coroutines.delay(50)
            }
        }
        val filtered = viewModel.filteredActivities.value
        assertEquals(setOf("o1", "c1"), filtered.map { it.id }.toSet())

        statsJob.cancel()
        countsJob.cancel()
        filteredJob.cancel()
    }

    @Test
    fun `alarm scheduler and notification helper completely exclude non-4 activities`() {
        val now = System.currentTimeMillis()
        // Due in 4 hours (same day if far from midnight; clamp safely inside today if needed)
        val calEnd = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 23)
            set(java.util.Calendar.MINUTE, 50)
            set(java.util.Calendar.SECOND, 0)
        }
        val todayEndOffset = (calEnd.timeInMillis - now).coerceAtLeast(3 * 3_600_000L)

        val assignment = sampleActivity("assign_due", "Assignment 1", "Assignment", endOffsetMs = todayEndOffset)
        val otherActivity = sampleActivity("other_due", "Date Sheet Notice", "Activity", endOffsetMs = todayEndOffset)
        val challan = sampleActivity("challan_due", "Tuition Challan", "Challan", endOffsetMs = todayEndOffset)

        assertTrue(assignment.supportsReminders())
        assertFalse(otherActivity.supportsReminders())
        assertFalse(challan.supportsReminders())

        val scheduler = AlarmScheduler(app)
        scheduler.rescheduleAll(listOf(assignment, otherActivity, challan))

        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        val scheduledActivityIds = shadowAlarmManager.scheduledAlarms.mapNotNull { scheduled ->
            val intent = Shadows.shadowOf(scheduled.operation).savedIntent
            if (intent.action == AlarmBroadcastReceiver.ACTION_ACTIVITY_ALARM) {
                intent.getStringExtra(AlarmBroadcastReceiver.EXTRA_ACTIVITY_ID)
            } else null
        }.toSet()

        assertTrue("Assignment alarm should be scheduled", scheduledActivityIds.contains("assign_due"))
        assertFalse("Activity item must not schedule alarm", scheduledActivityIds.contains("other_due"))
        assertFalse("Challan item must not schedule alarm", scheduledActivityIds.contains("challan_due"))

        // Verify direct NotificationHelper guard drops non-4 activities
        val notifManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNotifManager = Shadows.shadowOf(notifManager)
        val notifHelper = NotificationHelper(app)

        notifHelper.showDeadlineNotification(otherActivity, 1L, isUrgent = true)
        notifHelper.showDeadlineNotification(challan, 1L, isUrgent = true)
        assertEquals(0, shadowNotifManager.allNotifications.size)

        notifHelper.showDeadlineNotification(assignment, 1L, isUrgent = true)
        assertEquals(1, shadowNotifManager.allNotifications.size)
    }

    @Test
    fun `remote notifications fetch on launch and show cached fallback when subsequent launch fails`() = runBlocking {
        val activeNotice = RemoteNotificationItem(
            id = "notice-cached-1",
            active = true,
            showBanner = true,
            showPopup = false,
            priority = 10,
            title = "Cached Notice",
            bannerText = "Important update cached offline"
        )

        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())

        // Launch 1: fetch succeeds and saves notifications locally
        val onlineNetwork = FakeNetworkService { Result.success(listOf(activeNotice)) }
        val onlineRepo = VuLmsRepository(app, db.activityDao(), prefs, onlineNetwork, AlarmScheduler(app))
        val firstViewModel = MainViewModel(app, onlineRepo)
        kotlinx.coroutines.withTimeout(5000) {
            while (firstViewModel.allUpcomingNotifications.value.isEmpty()) {
                shadowLooper.idle()
                kotlinx.coroutines.delay(50)
            }
        }

        val loadedNotices = firstViewModel.allUpcomingNotifications.value
        assertEquals(1, loadedNotices.size)
        assertEquals("notice-cached-1", loadedNotices.first().id)
        assertEquals(1, firstViewModel.activeBannerNotifications.value.size)
        assertTrue(onlineNetwork.fetchCalls >= 1)
        assertEquals(1, prefs.getCachedRemoteNotifications().size)

        // Launch 2 (offline / failure): hydrates and falls back to previously fetched cached notifications
        val offlineNetwork = FakeNetworkService { Result.failure(IOException("Offline")) }
        val offlineRepo = VuLmsRepository(app, db.activityDao(), prefs, offlineNetwork, AlarmScheduler(app))
        val secondViewModel = MainViewModel(app, offlineRepo)
        shadowLooper.idle()

        val fallbackUpcoming = secondViewModel.allUpcomingNotifications.value
        val fallbackBanners = secondViewModel.activeBannerNotifications.value
        assertEquals("notice-cached-1", fallbackUpcoming.first().id)
        assertEquals("notice-cached-1", fallbackBanners.first().id)

        // Manual check while offline still exposes cached notices cleanly
        secondViewModel.fetchRemoteNotifications(isManual = true)
        kotlinx.coroutines.withTimeout(5000) {
            while (secondViewModel.manualNotificationsState.value == null) {
                shadowLooper.idle()
                kotlinx.coroutines.delay(50)
            }
        }
        val manualState = secondViewModel.manualNotificationsState.value
        assertTrue(manualState is ManualNotificationsUiState.Loaded)
        val loadedState = manualState as ManualNotificationsUiState.Loaded
        assertTrue(loadedState.isCachedFallback)
        assertEquals("notice-cached-1", loadedState.items.first().id)
    }
}
