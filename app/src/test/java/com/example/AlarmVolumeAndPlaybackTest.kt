package com.example

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.data.local.PreferencesManager
import com.example.receiver.AlarmAudioGateway
import com.example.receiver.AlarmPlaybackCoordinator
import com.example.receiver.AlarmPlaybackCore
import com.example.receiver.AlarmPlaybackMetadata
import com.example.receiver.AlarmPlaybackService
import com.example.receiver.AlarmProcessIdentity
import com.example.receiver.AlarmTonePlayer
import com.example.receiver.AlarmVolumeController
import com.example.receiver.AlarmVolumeRecoveryWorker
import com.example.receiver.NotificationHelper
import com.example.receiver.UrgentAlarmActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlarmVolumeAndPlaybackTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: PreferencesManager
    private lateinit var audioManager: AudioManager

    private class FakeAlarmAudioGateway(
        var currentVolume: Int = 3,
        var maxVolume: Int = 7,
        override var isVolumeFixed: Boolean = false,
        var throwOnGet: Boolean = false,
        var throwOnSet: Boolean = false
    ) : AlarmAudioGateway {
        val setCalls = mutableListOf<Int>()

        override fun getAlarmVolume(): Int {
            if (throwOnGet) throw SecurityException("Simulated OEM get restriction")
            return currentVolume
        }

        override fun getMaxAlarmVolume(): Int {
            if (throwOnGet) throw SecurityException("Simulated OEM getMax restriction")
            return maxVolume
        }

        override fun setAlarmVolume(volume: Int) {
            if (throwOnSet) throw SecurityException("Simulated DND/OEM set restriction")
            currentVolume = volume.coerceIn(0, maxVolume)
            setCalls.add(currentVolume)
        }
    }

    private class FakeAlarmTonePlayer(
        var shouldFailStart: Boolean = false
    ) : AlarmTonePlayer {
        var playing = false
        var paused = false
        var ducked = false
        var startCount = 0
        var pauseCount = 0
        var resumeCount = 0
        var stopCount = 0
        private var onErrorCallback: (() -> Unit)? = null

        override fun isCurrentlyPlaying(): Boolean = playing

        override fun start(alarmUri: Uri, onError: () -> Unit): Boolean {
            startCount++
            if (shouldFailStart) return false
            onErrorCallback = onError
            playing = true
            paused = false
            return true
        }

        override fun pause() {
            pauseCount++
            playing = false
            paused = true
        }

        override fun resume(): Boolean {
            resumeCount++
            playing = true
            paused = false
            return true
        }

        override fun setDucking(ducked: Boolean) {
            this.ducked = ducked
        }

        override fun stopAndRelease() {
            stopCount++
            playing = false
            paused = false
            ducked = false
        }

        fun simulatePlaybackError() {
            onErrorCallback?.invoke()
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = PreferencesManager(context)
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    @After
    fun tearDown() {
        AlarmPlaybackCoordinator.stopAlarm(context, reason = "test_teardown")
        prefs.clearAlarmVolumeSessionState()
    }

    @Test
    fun `default alarm volume mute override and timeout settings have safe defaults`() {
        assertFalse(prefs.isForceMaxAlarmVolumeEnabled())
        assertFalse(prefs.isOverrideMuteForUrgentAlarmEnabled())
        assertEquals(120, prefs.getAlarmTimeoutSeconds())

        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setOverrideMuteForUrgentAlarmEnabled(true)
        prefs.setAlarmTimeoutSeconds(300)

        assertTrue(prefs.isForceMaxAlarmVolumeEnabled())
        assertTrue(prefs.isOverrideMuteForUrgentAlarmEnabled())
        assertEquals(300, prefs.getAlarmTimeoutSeconds())

        prefs.setAlarmTimeoutSeconds(0)
        assertEquals(0, prefs.getAlarmTimeoutSeconds())

        // Invalid timeout falls back safely to default 120s
        prefs.setAlarmTimeoutSeconds(999)
        assertEquals(120, prefs.getAlarmTimeoutSeconds())
    }

    @Test
    fun `volume controller boosts STREAM_ALARM when enabled and restores idempotently for owner only`() {
        val gateway = FakeAlarmAudioGateway(currentVolume = 2, maxVolume = 7)
        val controller = AlarmVolumeController(prefs, gateway) { "proc-1" }

        val session = controller.acquireOrJoinSession(
            forceMaxAlarmVolume = true,
            shouldPlaySound = true
        )
        assertTrue(session.isNewSession)
        assertTrue(session.volumeBoosted)
        assertEquals(7, gateway.currentVolume)
        assertEquals(2, prefs.getAlarmVolumeSessionState().savedAlarmVolume)

        // Non-owning session cannot restore volume
        assertFalse(controller.restoreOnSessionEnd("other-session"))
        assertEquals(7, gateway.currentVolume)
        assertEquals(session.sessionId, controller.getActiveSessionId())

        // Owning session restores original volume and clears checkpoint
        assertTrue(controller.restoreOnSessionEnd(session.sessionId))
        assertEquals(2, gateway.currentVolume)
        assertEquals("", controller.getActiveSessionId())
        assertFalse(prefs.getAlarmVolumeSessionState().hasVolumeCheckpoint)

        // Second restore call is an idempotent no-op
        gateway.setCalls.clear()
        assertFalse(controller.restoreOnSessionEnd(session.sessionId))
        assertTrue(gateway.setCalls.isEmpty())
    }

    @Test
    fun `overlapping alarm triggers join single active session without overwriting baseline volume`() {
        val gateway = FakeAlarmAudioGateway(currentVolume = 3, maxVolume = 7)
        val controller = AlarmVolumeController(prefs, gateway) { "proc-1" }

        val first = controller.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertTrue(first.isNewSession)
        assertEquals(7, gateway.currentVolume)

        // Second alarm triggers while first is active (STREAM_ALARM is currently 7!)
        val second = controller.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertFalse(second.isNewSession)
        assertEquals(first.sessionId, second.sessionId)
        assertEquals(3, prefs.getAlarmVolumeSessionState().savedAlarmVolume)

        // Restoring the single active session brings volume back to 3, NOT 7
        assertTrue(controller.restoreOnSessionEnd(second.sessionId))
        assertEquals(3, gateway.currentVolume)
    }

    @Test
    fun `process-safe recovery never restores over active session but restores across process death`() {
        var activeProcess = "proc-1"
        val gateway = FakeAlarmAudioGateway(currentVolume = 2, maxVolume = 7)
        val controller = AlarmVolumeController(prefs, gateway) { activeProcess }

        val session1 = controller.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertEquals(7, gateway.currentVolume)

        // Same live process running WorkManager check: must NOT restore over active session!
        assertFalse(controller.recoverOrphanedSession(expectedSessionId = session1.sessionId))
        assertEquals(7, gateway.currentVolume)
        assertEquals(session1.sessionId, controller.getActiveSessionId())

        // Process killed and restarted in proc-2: recovery restores original 2
        activeProcess = "proc-2"
        assertTrue(controller.recoverOrphanedSession(expectedSessionId = session1.sessionId))
        assertEquals(2, gateway.currentVolume)
        assertEquals("", controller.getActiveSessionId())

        // Simulate stale WorkManager task from S1 arriving AFTER S2 already started in proc-2
        activeProcess = "proc-1"
        val oldSession = controller.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertEquals(7, gateway.currentVolume)

        // New process proc-2 starts a fresh alarm S2 (cleans S1 and acquires S2 cleanly with baseline 2!)
        activeProcess = "proc-2"
        val newSession = controller.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertNotEquals(oldSession.sessionId, newSession.sessionId)
        assertEquals(2, prefs.getAlarmVolumeSessionState().savedAlarmVolume)
        assertEquals(7, gateway.currentVolume)

        // Late recovery check carrying oldSession.sessionId MUST fail ownership validation and keep S2 boosted
        assertFalse(
            controller.recoverOrphanedSession(
                expectedSessionId = oldSession.sessionId,
                currentProcessId = "proc-3"
            )
        )
        assertEquals(7, gateway.currentVolume)
        assertEquals(newSession.sessionId, controller.getActiveSessionId())
    }

    @Test
    fun `WorkManager recovery worker restores orphaned session from dead process and skips active session`() = runBlocking {
        // Seed persisted checkpoint belonging to a dead process ("dead-proc-99")
        prefs.saveAlarmVolumeSessionState(
            PreferencesManager.AlarmVolumeSessionState(
                activeSessionId = "orphaned-session-1",
                ownerProcessId = "dead-proc-99",
                hasVolumeCheckpoint = true,
                savedAlarmVolume = 1
            )
        )
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)

        val worker = TestListenableWorkerBuilder<AlarmVolumeRecoveryWorker>(context)
            .setInputData(workDataOf(AlarmVolumeRecoveryWorker.KEY_EXPECTED_SESSION_ID to "orphaned-session-1"))
            .build()
        worker.doWork()

        assertEquals(1, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("", prefs.getAlarmVolumeSessionState().activeSessionId)

        // Seed active session belonging to CURRENT live process -> worker must NOT restore it
        prefs.saveAlarmVolumeSessionState(
            PreferencesManager.AlarmVolumeSessionState(
                activeSessionId = "live-session-2",
                ownerProcessId = AlarmProcessIdentity.currentProcessId,
                hasVolumeCheckpoint = true,
                savedAlarmVolume = 1
            )
        )
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)

        val liveWorker = TestListenableWorkerBuilder<AlarmVolumeRecoveryWorker>(context)
            .setInputData(workDataOf(AlarmVolumeRecoveryWorker.KEY_EXPECTED_SESSION_ID to "live-session-2"))
            .build()
        liveWorker.doWork()

        assertEquals(maxVol, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("live-session-2", prefs.getAlarmVolumeSessionState().activeSessionId)
    }

    @Test
    fun `fixed-volume device and SecurityException are handled gracefully without corrupting state`() {
        val fixedGateway = FakeAlarmAudioGateway(currentVolume = 4, maxVolume = 7, isVolumeFixed = true)
        val fixedController = AlarmVolumeController(prefs, fixedGateway) { "proc-1" }
        val fixedSession = fixedController.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertFalse(fixedSession.volumeBoosted)
        assertTrue(fixedGateway.setCalls.isEmpty())
        assertFalse(prefs.getAlarmVolumeSessionState().hasVolumeCheckpoint)
        assertTrue(fixedController.restoreOnSessionEnd(fixedSession.sessionId))

        prefs.clearAlarmVolumeSessionState()
        val throwingGateway = FakeAlarmAudioGateway(currentVolume = 2, maxVolume = 7, throwOnSet = true)
        val throwingController = AlarmVolumeController(prefs, throwingGateway) { "proc-1" }
        val failedBoostSession = throwingController.acquireOrJoinSession(forceMaxAlarmVolume = true, shouldPlaySound = true)
        assertFalse(failedBoostSession.volumeBoosted)
        assertFalse(prefs.getAlarmVolumeSessionState().hasVolumeCheckpoint)
        assertTrue(throwingController.restoreOnSessionEnd(failedBoostSession.sessionId))
    }

    @Test
    fun `transient audio focus pauses and resumes without restoring volume while permanent loss restores`() {
        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setAlarmTimeoutSeconds(60)
        val gateway = FakeAlarmAudioGateway(currentVolume = 2, maxVolume = 7)
        val volumeController = AlarmVolumeController(prefs, gateway) { "proc-1" }
        val fakePlayer = FakeAlarmTonePlayer()
        var stopReason: String? = null
        val core = AlarmPlaybackCore(
            context = context,
            prefs = prefs,
            volumeController = volumeController,
            mainHandler = Handler(Looper.getMainLooper()),
            tonePlayer = fakePlayer,
            alarmUriProvider = { Uri.parse("content://settings/system/alarm_alert") },
            onPlaybackStopped = { _, reason -> stopReason = reason }
        )

        val res = core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-1", title = "Quiz 1"))
        assertEquals(7, gateway.currentVolume)
        assertTrue(fakePlayer.playing)
        assertEquals(res.sessionId, volumeController.getActiveSessionId())

        // Temporary loss (incoming call) & ducking keep volume boosted and session active
        core.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertTrue(fakePlayer.paused)
        assertFalse(fakePlayer.playing)
        assertEquals(7, gateway.currentVolume)
        assertEquals(res.sessionId, volumeController.getActiveSessionId())

        core.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(fakePlayer.ducked)
        assertEquals(7, gateway.currentVolume)

        core.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(fakePlayer.ducked)
        assertTrue(fakePlayer.playing)
        assertEquals(1, fakePlayer.resumeCount)
        assertEquals(7, gateway.currentVolume)

        // Permanent loss stops playback and restores volume immediately
        core.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertFalse(fakePlayer.playing)
        assertEquals(2, gateway.currentVolume)
        assertEquals("", volumeController.getActiveSessionId())
        assertEquals("permanent_audio_focus_loss", stopReason)
    }

    @Test
    fun `auto-stop timeout and playback failure restore saved STREAM_ALARM volume cleanly`() {
        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setAlarmTimeoutSeconds(60)
        val gateway = FakeAlarmAudioGateway(currentVolume = 1, maxVolume = 7)
        val volumeController = AlarmVolumeController(prefs, gateway) { "proc-1" }
        val fakePlayer = FakeAlarmTonePlayer()
        var stopReason: String? = null
        val core = AlarmPlaybackCore(
            context = context,
            prefs = prefs,
            volumeController = volumeController,
            mainHandler = Handler(Looper.getMainLooper()),
            tonePlayer = fakePlayer,
            alarmUriProvider = { Uri.parse("content://settings/system/alarm_alert") },
            onPlaybackStopped = { _, reason -> stopReason = reason }
        )

        core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-timeout"))
        assertEquals(7, gateway.currentVolume)
        assertTrue(fakePlayer.playing)

        // Advance Robolectric main looper past 60s timeout
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(61, TimeUnit.SECONDS)
        assertFalse(fakePlayer.playing)
        assertEquals(1, gateway.currentVolume)
        assertEquals("timeout", stopReason)
        assertEquals("", volumeController.getActiveSessionId())

        // Playback error callback during active playback also restores volume immediately
        val res2 = core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-error"))
        assertEquals(7, gateway.currentVolume)
        fakePlayer.simulatePlaybackError()
        assertEquals(1, gateway.currentVolume)
        assertEquals("playback_error", stopReason)
        assertFalse(volumeController.restoreOnSessionEnd(res2.sessionId))

        // Failed player start immediately restores volume
        fakePlayer.shouldFailStart = true
        core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-fail-start"))
        assertEquals(1, gateway.currentVolume)
        assertEquals("playback_failure", stopReason)
    }

    @Test
    fun `app mute blocks boost unless urgent override mute is enabled while regular notifications stay muted`() {
        prefs.setNotificationSettings(enabled = true, urgentAlarm = true, sound = false, vibrate = false)
        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setOverrideMuteForUrgentAlarmEnabled(false)

        val gateway = FakeAlarmAudioGateway(currentVolume = 2, maxVolume = 7)
        val controller = AlarmVolumeController(prefs, gateway) { "proc-1" }
        val fakePlayer = FakeAlarmTonePlayer()
        val core = AlarmPlaybackCore(
            context = context,
            prefs = prefs,
            volumeController = controller,
            tonePlayer = fakePlayer,
            alarmUriProvider = { Uri.parse("content://settings/system/alarm_alert") }
        )

        // Muted with override OFF -> volume stays at 2 and audio does not play
        val mutedRes = core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-muted"))
        assertFalse(mutedRes.volumeBoosted)
        assertFalse(fakePlayer.playing)
        assertEquals(2, gateway.currentVolume)
        core.stop(mutedRes.sessionId, "test_cleanup")

        // Muted with urgent override ON -> urgent playback plays on STREAM_ALARM and boosts volume cleanly
        prefs.setOverrideMuteForUrgentAlarmEnabled(true)
        val overrideRes = core.startOrUpdate(AlarmPlaybackMetadata(activityId = "act-override"))
        assertTrue(overrideRes.volumeBoosted)
        assertTrue(fakePlayer.playing)
        assertEquals(7, gateway.currentVolume)
        core.stop(overrideRes.sessionId, "test_cleanup")
        assertEquals(2, gateway.currentVolume)

        // Routine (non-urgent) notifications remain silent when app mute is active
        val helper = NotificationHelper(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        Shadows.shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val activity = com.example.data.model.ActivityEntity(
            id = "routine-muted",
            title = "Assignment 1",
            courseCode = "CS301",
            semester = "Fall 2026",
            activityType = "Assignment",
            startDate = System.currentTimeMillis() - 1000L,
            endDate = System.currentTimeMillis() + 86_400_000L,
            isExpired = false,
            url = "https://vulms.vu.edu.pk",
            colorHex = "#36A3F7"
        )
        helper.showDeadlineNotification(activity, hoursRemaining = 24, isUrgent = false)
        val postedRoutine = shadowNm.getNotification(activity.id.hashCode())
        assertEquals(null, postedRoutine.sound)
    }

    @Test
    fun `AlarmPlaybackService start stop restart and destroy lifecycle restores STREAM_ALARM cleanly`() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(2)
        val originalVol = (maxVol / 2).coerceAtLeast(1)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, originalVol, 0)

        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setNotificationSettings(enabled = true, urgentAlarm = true, sound = false, vibrate = false)
        prefs.setOverrideMuteForUrgentAlarmEnabled(true)

        val serviceController = Robolectric.buildService(
            AlarmPlaybackService::class.java,
            AlarmPlaybackService.createStartIntent(
                context,
                AlarmPlaybackMetadata(activityId = "svc-1", title = "Quiz 2", courseCode = "CS201")
            )
        ).create().startCommand(0, 1)

        // Overlapping start command joins/updates instead of breaking checkpoint
        serviceController.withIntent(
            AlarmPlaybackService.createStartIntent(
                context,
                AlarmPlaybackMetadata(activityId = "svc-2", title = "Assignment 2", courseCode = "CS301")
            )
        ).startCommand(0, 2)

        val activeId = AlarmVolumeController.getInstance(context).getActiveSessionId()
        if (activeId.isNotBlank()) {
            serviceController.withIntent(AlarmPlaybackService.createStopIntent(context, activeId)).startCommand(0, 3)
        }
        serviceController.destroy()

        assertEquals(originalVol, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("", AlarmVolumeController.getInstance(context).getActiveSessionId())
    }

    @Test
    fun `UrgentAlarmActivity dismissal snooze ok_resync and open_lms paths restore saved alarm volume`() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(2)
        val originalVol = (maxVol / 2).coerceAtLeast(1)

        // 1. Dismiss button path via launched Activity
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, originalVol, 0)
        prefs.setForceMaxAlarmVolumeEnabled(true)
        prefs.setNotificationSettings(enabled = true, urgentAlarm = true, sound = false, vibrate = false)
        prefs.saveAlarmVolumeSessionState(
            PreferencesManager.AlarmVolumeSessionState(
                activeSessionId = "ui-session-1",
                ownerProcessId = AlarmProcessIdentity.currentProcessId,
                hasVolumeCheckpoint = true,
                savedAlarmVolume = originalVol
            )
        )
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)

        ActivityScenario.launch(UrgentAlarmActivity::class.java).use {
            composeRule.onNodeWithTag("alarm_dismiss_button")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
        }
        assertEquals(originalVol, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("", prefs.getAlarmVolumeSessionState().activeSessionId)

        // 2. Snooze 15m button path via launched Activity
        prefs.saveAlarmVolumeSessionState(
            PreferencesManager.AlarmVolumeSessionState(
                activeSessionId = "ui-session-2",
                ownerProcessId = AlarmProcessIdentity.currentProcessId,
                hasVolumeCheckpoint = true,
                savedAlarmVolume = originalVol
            )
        )
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        ActivityScenario.launch(UrgentAlarmActivity::class.java).use {
            composeRule.onNodeWithTag("alarm_snooze_15_button")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
        }
        assertEquals(originalVol, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))

        // 3. Coordinator stopAlarm for Open LMS / OK & Resync paths
        prefs.saveAlarmVolumeSessionState(
            PreferencesManager.AlarmVolumeSessionState(
                activeSessionId = "ui-session-3",
                ownerProcessId = AlarmProcessIdentity.currentProcessId,
                hasVolumeCheckpoint = true,
                savedAlarmVolume = originalVol
            )
        )
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        AlarmPlaybackCoordinator.stopAlarm(context, reason = "open_lms")
        assertEquals(originalVol, audioManager.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("", prefs.getAlarmVolumeSessionState().activeSessionId)
    }
}
