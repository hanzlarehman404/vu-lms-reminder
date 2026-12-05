package com.example.receiver

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.PreferencesManager

data class AlarmPlaybackMetadata(
    val activityId: String = "",
    val title: String = "Urgent Deadline Approaching!",
    val courseCode: String = "VU COURSE",
    val endDate: Long = System.currentTimeMillis(),
    val url: String = "",
    val isFeeChallan: Boolean = false,
    val challanNo: String = ""
)

interface AlarmTonePlayer {
    fun isCurrentlyPlaying(): Boolean
    fun start(alarmUri: Uri, onError: () -> Unit): Boolean
    fun pause()
    fun resume(): Boolean
    fun setDucking(ducked: Boolean)
    fun stopAndRelease()
}

class AndroidAlarmTonePlayer(
    private val context: Context
) : AlarmTonePlayer {
    private val appContext = context.applicationContext
    private var mediaPlayer: MediaPlayer? = null
    private var ringtone: Ringtone? = null

    override fun isCurrentlyPlaying(): Boolean {
        return try {
            mediaPlayer?.isPlaying == true || ringtone?.isPlaying == true
        } catch (_: Exception) {
            false
        }
    }

    override fun start(alarmUri: Uri, onError: () -> Unit): Boolean {
        val startedMediaPlayer = try {
            val player = MediaPlayer().apply {
                setDataSource(appContext, alarmUri)
                setAudioAttributes(buildAlarmAudioAttributes())
                isLooping = true
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error ($what, $extra); attempting ringtone fallback")
                    if (!tryStartRingtoneFallback(alarmUri)) {
                        onError()
                    }
                    true
                }
                prepare()
                start()
            }
            mediaPlayer?.releaseSafely()
            mediaPlayer = player
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer failed on STREAM_ALARM; attempting ringtone fallback", e)
            false
        }

        if (startedMediaPlayer) return true
        return tryStartRingtoneFallback(alarmUri)
    }

    override fun pause() {
        try {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        } catch (_: Exception) {
        }
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
    }

    override fun resume(): Boolean {
        val mp = mediaPlayer
        if (mp != null) {
            return try {
                mp.setVolume(1.0f, 1.0f)
                if (!mp.isPlaying) {
                    mp.start()
                }
                true
            } catch (_: Exception) {
                false
            }
        }
        val rt = ringtone
        if (rt != null) {
            return try {
                rt.play()
                true
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    override fun setDucking(ducked: Boolean) {
        val level = if (ducked) 0.25f else 1.0f
        try {
            mediaPlayer?.setVolume(level, level)
        } catch (_: Exception) {
        }
    }

    override fun stopAndRelease() {
        mediaPlayer?.releaseSafely()
        mediaPlayer = null
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        } finally {
            ringtone = null
        }
    }

    private fun tryStartRingtoneFallback(alarmUri: Uri): Boolean {
        return try {
            val rt = RingtoneManager.getRingtone(appContext, alarmUri) ?: return false
            rt.audioAttributes = buildAlarmAudioAttributes()
            rt.play()
            mediaPlayer?.releaseSafely()
            mediaPlayer = null
            try {
                ringtone?.stop()
            } catch (_: Exception) {
            }
            ringtone = rt
            true
        } catch (e: Exception) {
            Log.e(TAG, "Ringtone fallback failed on STREAM_ALARM", e)
            false
        }
    }

    private fun buildAlarmAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_ALARM)
            .build()
    }

    private fun MediaPlayer.releaseSafely() {
        try {
            if (isPlaying) stop()
        } catch (_: Exception) {
        }
        try {
            release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "AndroidAlarmTonePlayer"
    }
}

/**
 * Shared playback engine targeting AudioManager.STREAM_ALARM with:
 * - Single active session join/update semantics via [AlarmVolumeController]
 * - Distinct temporary vs permanent audio focus handling
 * - Configurable auto-stop timeout
 * - Immediate volume restoration on stop, timeout, permanent focus loss, or playback failure
 */
class AlarmPlaybackCore(
    private val context: Context,
    private val prefs: PreferencesManager = PreferencesManager(context.applicationContext),
    private val volumeController: AlarmVolumeController = AlarmVolumeController.getInstance(context),
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val tonePlayer: AlarmTonePlayer = AndroidAlarmTonePlayer(context),
    private val alarmUriProvider: () -> Uri? = {
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    },
    private val onPlaybackStopped: (sessionId: String, reason: String) -> Unit = { _, _ -> }
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val stateLock = Any()

    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var legacyFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var hasAudioFocus: Boolean = false

    private var ownedSessionId: String? = null
    private var isPausedForTransientLoss: Boolean = false
    private var isDucked: Boolean = false
    private var timeoutRunnable: Runnable? = null

    fun startOrUpdate(metadata: AlarmPlaybackMetadata): AlarmSessionAcquireResult {
        val shouldPlaySound = prefs.isAlarmSoundEnabled() || prefs.isOverrideMuteForUrgentAlarmEnabled()
        val forceMax = prefs.isForceMaxAlarmVolumeEnabled()

        val acquireResult = volumeController.acquireOrJoinSession(
            forceMaxAlarmVolume = forceMax,
            shouldPlaySound = shouldPlaySound
        )

        synchronized(stateLock) {
            ownedSessionId = acquireResult.sessionId
            scheduleTimeoutLocked(acquireResult.sessionId, prefs.getAlarmTimeoutSeconds())
        }

        AlarmVolumeRecoveryScheduler.scheduleWatchdog(
            context = appContext,
            sessionId = acquireResult.sessionId,
            timeoutSeconds = prefs.getAlarmTimeoutSeconds()
        )

        if (shouldPlaySound) {
            ensureAudioPlaying(acquireResult.sessionId, forceMax)
        } else {
            synchronized(stateLock) {
                tonePlayer.stopAndRelease()
            }
        }

        if (prefs.isVibrationEnabled()) {
            ensureVibrationStarted()
        } else {
            stopVibrationOnly()
        }

        return acquireResult
    }

    fun handleAudioFocusChange(focusChange: Int) {
        val activeSession: String?
        synchronized(stateLock) {
            activeSession = ownedSessionId
        }
        if (activeSession.isNullOrBlank()) return

        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Temporary interruption (e.g., incoming call): pause playback WITHOUT restoring
                // STREAM_ALARM volume prematurely so the active session retains its checkpoint.
                synchronized(stateLock) {
                    isPausedForTransientLoss = true
                    tonePlayer.pause()
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                synchronized(stateLock) {
                    isDucked = true
                    tonePlayer.setDucking(true)
                }
            }

            AudioManager.AUDIOFOCUS_GAIN -> {
                val shouldResume: Boolean
                val wasDucked: Boolean
                synchronized(stateLock) {
                    shouldResume = isPausedForTransientLoss
                    wasDucked = isDucked
                    isPausedForTransientLoss = false
                    isDucked = false
                }

                if (wasDucked) {
                    tonePlayer.setDucking(false)
                }

                if (shouldResume) {
                    val shouldPlaySound =
                        prefs.isAlarmSoundEnabled() || prefs.isOverrideMuteForUrgentAlarmEnabled()
                    if (shouldPlaySound) {
                        volumeController.ensureMaxVolumeIfBoosted(
                            sessionId = activeSession,
                            forceMaxAlarmVolume = prefs.isForceMaxAlarmVolumeEnabled(),
                            shouldPlaySound = true
                        )
                        resumePlaybackAfterFocusGain(activeSession)
                    }
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                // Permanent audio-focus loss: stop playback and restore original volume immediately.
                stop(callerSessionId = activeSession, reason = "permanent_audio_focus_loss")
            }
        }
    }

    fun stop(callerSessionId: String? = null, reason: String = "stopped"): Boolean {
        val targetSessionId: String?
        synchronized(stateLock) {
            targetSessionId = ownedSessionId
            if (!callerSessionId.isNullOrBlank() && !targetSessionId.isNullOrBlank() && callerSessionId != targetSessionId) {
                Log.d(TAG, "Ignoring stop for non-owning session=$callerSessionId active=$targetSessionId")
                return false
            }

            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable = null
            isPausedForTransientLoss = false
            isDucked = false

            tonePlayer.stopAndRelease()
            abandonAudioFocusLocked()
            ownedSessionId = null
        }

        stopVibrationOnly()

        val effectiveSessionId = targetSessionId ?: callerSessionId.orEmpty()
        if (effectiveSessionId.isNotBlank()) {
            volumeController.restoreOnSessionEnd(effectiveSessionId)
            AlarmVolumeRecoveryScheduler.cancelWatchdog(appContext)
            onPlaybackStopped(effectiveSessionId, reason)
            return true
        }
        return false
    }

    fun getCurrentSessionId(): String? = synchronized(stateLock) { ownedSessionId }

    private fun scheduleTimeoutLocked(sessionId: String, timeoutSeconds: Int) {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        if (timeoutSeconds <= 0) return

        val runnable = Runnable {
            stop(callerSessionId = sessionId, reason = "timeout")
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, timeoutSeconds * 1000L)
    }

    private fun ensureAudioPlaying(sessionId: String, forceMax: Boolean) {
        synchronized(stateLock) {
            if (isPausedForTransientLoss) return
            if (tonePlayer.isCurrentlyPlaying()) return
        }

        if (!requestAlarmAudioFocus()) {
            // Audio focus denied (for example, an active voice call): avoid leaking boosted volume
            // while no audio is playing.
            Log.w(TAG, "Audio focus denied for alarm playback; stopping audio and restoring volume")
            stop(callerSessionId = sessionId, reason = "audio_focus_denied")
            return
        }

        if (forceMax) {
            volumeController.ensureMaxVolumeIfBoosted(
                sessionId = sessionId,
                forceMaxAlarmVolume = true,
                shouldPlaySound = true
            )
        }

        startAlarmToneOrRestoreOnFailure(sessionId)
    }

    private fun resumePlaybackAfterFocusGain(sessionId: String) {
        if (!tonePlayer.resume()) {
            startAlarmToneOrRestoreOnFailure(sessionId)
        }
    }

    private fun startAlarmToneOrRestoreOnFailure(sessionId: String) {
        val alarmUri = alarmUriProvider()
        if (alarmUri == null) {
            stop(callerSessionId = sessionId, reason = "playback_failure_no_uri")
            return
        }
        val started = tonePlayer.start(alarmUri) {
            stop(callerSessionId = sessionId, reason = "playback_error")
        }
        if (!started) {
            stop(callerSessionId = sessionId, reason = "playback_failure")
        }
    }

    private fun buildAlarmAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_ALARM)
            .build()
    }

    private fun requestAlarmAudioFocus(): Boolean {
        synchronized(stateLock) {
            if (hasAudioFocus) return true
            val listener = AudioManager.OnAudioFocusChangeListener { focusChange ->
                handleAudioFocusChange(focusChange)
            }
            val granted = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(buildAlarmAudioAttributes())
                        .setAcceptsDelayedFocusGain(false)
                        .setOnAudioFocusChangeListener(listener, mainHandler)
                        .build()
                    audioFocusRequest = req
                    audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.requestAudioFocus(
                        listener,
                        AudioManager.STREAM_ALARM,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                    ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                }
            } catch (e: Exception) {
                Log.w(TAG, "Audio focus request failed", e)
                false
            }
            if (granted) {
                legacyFocusListener = listener
                hasAudioFocus = true
            } else {
                audioFocusRequest = null
                legacyFocusListener = null
            }
            return granted
        }
    }

    private fun abandonAudioFocusLocked() {
        if (!hasAudioFocus) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyFocusListener?.let { audioManager.abandonAudioFocus(it) }
            }
        } catch (_: Exception) {
        } finally {
            audioFocusRequest = null
            legacyFocusListener = null
            hasAudioFocus = false
        }
    }

    private fun ensureVibrationStarted() {
        try {
            if (vibrator != null) return
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val pattern = longArrayOf(0, 900, 400, 900, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
            vibrator = vib
        } catch (_: Exception) {
        }
    }

    private fun stopVibrationOnly() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        } finally {
            vibrator = null
        }
    }

    companion object {
        private const val TAG = "AlarmPlaybackCore"
    }
}

/**
 * Foreground service hosting urgent alarm playback on Android 7-16 (`mediaPlayback`).
 * If foreground promotion is disallowed by OS background limits, falls back cleanly via
 * [AlarmPlaybackCoordinator].
 */
class AlarmPlaybackService : Service() {

    private lateinit var playbackCore: AlarmPlaybackCore
    private var latestMetadata: AlarmPlaybackMetadata = AlarmPlaybackMetadata()

    override fun onCreate() {
        super.onCreate()
        NotificationHelper(this).syncNotificationChannels()
        playbackCore = AlarmPlaybackCore(
            context = this,
            onPlaybackStopped = { sessionId, reason ->
                AlarmPlaybackCoordinator.notifyAlarmStopped(this, sessionId, reason)
                try {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                } catch (_: Exception) {
                }
                stopSelf()
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM -> {
                val callerSessionId = intent.getStringExtra(EXTRA_SESSION_ID)
                playbackCore.stop(callerSessionId = callerSessionId, reason = "user_or_action_stop")
                return START_NOT_STICKY
            }

            ACTION_START_OR_UPDATE_ALARM, null -> {
                val metadata = AlarmPlaybackMetadata(
                    activityId = intent?.getStringExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_ID).orEmpty(),
                    title = intent?.getStringExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_TITLE).orEmpty()
                        .ifEmpty { "Urgent Deadline Approaching!" },
                    courseCode = intent?.getStringExtra(UrgentAlarmActivity.EXTRA_COURSE_CODE).orEmpty()
                        .ifEmpty { "VU COURSE" },
                    endDate = intent?.getLongExtra(
                        UrgentAlarmActivity.EXTRA_END_DATE,
                        System.currentTimeMillis()
                    ) ?: System.currentTimeMillis(),
                    url = intent?.getStringExtra(UrgentAlarmActivity.EXTRA_URL).orEmpty(),
                    isFeeChallan = intent?.getBooleanExtra(UrgentAlarmActivity.EXTRA_IS_FEE_CHALLAN, false) == true,
                    challanNo = intent?.getStringExtra(UrgentAlarmActivity.EXTRA_CHALLAN_NO).orEmpty()
                )
                latestMetadata = metadata

                // Promote synchronously before playback; catch Android 12-16 FGS limits safely.
                val promoted = promoteToForegroundSafely(
                    metadata = metadata,
                    sessionId = playbackCore.getCurrentSessionId()
                        ?: AlarmVolumeController.getInstance(this).getActiveSessionId()
                )
                if (!promoted) {
                    stopSelf()
                    AlarmPlaybackCoordinator.startInProcessFallback(this, metadata)
                    return START_NOT_STICKY
                }

                val sessionResult = playbackCore.startOrUpdate(metadata)
                // Refresh notification so the Dismiss button carries the owning session ID.
                promoteToForegroundSafely(metadata = metadata, sessionId = sessionResult.sessionId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Best-effort stop; persisted session state + WorkManager/cold-start recover if skipped.
        playbackCore.stop(callerSessionId = null, reason = "task_removed")
    }

    override fun onDestroy() {
        playbackCore.stop(callerSessionId = null, reason = "service_destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForegroundSafely(
        metadata: AlarmPlaybackMetadata,
        sessionId: String?
    ): Boolean {
        return try {
            val notification = buildForegroundNotification(metadata, sessionId)
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                FOREGROUND_NOTIFICATION_ID,
                notification,
                serviceType
            )
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w(TAG, "Foreground service start blocked on API 31+; falling back in-process", e)
            } else {
                Log.w(TAG, "Failed promoting AlarmPlaybackService to foreground; falling back", e)
            }
            false
        }
    }

    private fun buildForegroundNotification(
        metadata: AlarmPlaybackMetadata,
        sessionId: String?
    ): Notification {
        val openActivityIntent = Intent(this, UrgentAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_ID, metadata.activityId)
            putExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_TITLE, metadata.title)
            putExtra(UrgentAlarmActivity.EXTRA_COURSE_CODE, metadata.courseCode)
            putExtra(UrgentAlarmActivity.EXTRA_END_DATE, metadata.endDate)
            putExtra(UrgentAlarmActivity.EXTRA_URL, metadata.url)
            putExtra(UrgentAlarmActivity.EXTRA_IS_FEE_CHALLAN, metadata.isFeeChallan)
            putExtra(UrgentAlarmActivity.EXTRA_CHALLAN_NO, metadata.challanNo)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            FOREGROUND_NOTIFICATION_ID,
            openActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(this, AlarmPlaybackService::class.java).apply {
            action = ACTION_STOP_ALARM
            if (!sessionId.isNullOrBlank()) {
                putExtra(EXTRA_SESSION_ID, sessionId)
            }
        }
        val dismissPendingIntent = PendingIntent.getService(
            this,
            FOREGROUND_NOTIFICATION_ID + 1,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NotificationHelper.CHANNEL_URGENT_PLAYBACK_ID)
            .setSmallIcon(R.drawable.ic_notification_vu_bell)
            .setColor(NotificationHelper.COLOR_URGENT_RED)
            .setContentTitle("🚨 Urgent Alarm: ${metadata.courseCode}")
            .setContentText(metadata.title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "AlarmPlaybackService"
        const val FOREGROUND_NOTIFICATION_ID = 10991
        const val ACTION_START_OR_UPDATE_ALARM = "com.example.vulms.ACTION_START_OR_UPDATE_ALARM"
        const val ACTION_STOP_ALARM = "com.example.vulms.ACTION_STOP_ALARM"
        const val ACTION_ALARM_PLAYBACK_STOPPED = "com.example.vulms.ACTION_ALARM_PLAYBACK_STOPPED"
        const val EXTRA_SESSION_ID = "extra_alarm_session_id"
        const val EXTRA_STOP_REASON = "extra_alarm_stop_reason"

        fun createStartIntent(context: Context, metadata: AlarmPlaybackMetadata): Intent {
            return Intent(context, AlarmPlaybackService::class.java).apply {
                action = ACTION_START_OR_UPDATE_ALARM
                putExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_ID, metadata.activityId)
                putExtra(UrgentAlarmActivity.EXTRA_ACTIVITY_TITLE, metadata.title)
                putExtra(UrgentAlarmActivity.EXTRA_COURSE_CODE, metadata.courseCode)
                putExtra(UrgentAlarmActivity.EXTRA_END_DATE, metadata.endDate)
                putExtra(UrgentAlarmActivity.EXTRA_URL, metadata.url)
                putExtra(UrgentAlarmActivity.EXTRA_IS_FEE_CHALLAN, metadata.isFeeChallan)
                putExtra(UrgentAlarmActivity.EXTRA_CHALLAN_NO, metadata.challanNo)
            }
        }

        fun createStopIntent(context: Context, sessionId: String? = null): Intent {
            return Intent(context, AlarmPlaybackService::class.java).apply {
                action = ACTION_STOP_ALARM
                if (!sessionId.isNullOrBlank()) {
                    putExtra(EXTRA_SESSION_ID, sessionId)
                }
            }
        }
    }
}

/**
 * Coordinates starting/stopping [AlarmPlaybackService] and provides a safe in-process
 * [AlarmPlaybackCore] fallback when Android 12-16 restricts foreground service launch.
 */
object AlarmPlaybackCoordinator {
    private const val TAG = "AlarmPlaybackCoord"

    @Volatile
    private var fallbackCore: AlarmPlaybackCore? = null

    @Volatile
    private var fallbackCoreAppContext: Context? = null

    fun startOrUpdateAlarm(context: Context, metadata: AlarmPlaybackMetadata) {
        val appContext = context.applicationContext
        try {
            ContextCompat.startForegroundService(
                appContext,
                AlarmPlaybackService.createStartIntent(appContext, metadata)
            )
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w(TAG, "Foreground service start disallowed; starting fallback playback", e)
            } else {
                Log.w(TAG, "Could not start AlarmPlaybackService; starting fallback playback", e)
            }
            startInProcessFallback(appContext, metadata)
        }
    }

    internal fun startInProcessFallback(context: Context, metadata: AlarmPlaybackMetadata) {
        val appContext = context.applicationContext
        val core = synchronized(this) {
            val existing = fallbackCore
            if (existing != null && fallbackCoreAppContext === appContext) {
                existing
            } else {
                fallbackCoreAppContext = appContext
                AlarmPlaybackCore(
                    context = appContext,
                    onPlaybackStopped = { sessionId, reason ->
                        notifyAlarmStopped(appContext, sessionId, reason)
                    }
                ).also { fallbackCore = it }
            }
        }
        core.startOrUpdate(metadata)
    }

    fun stopAlarm(context: Context, reason: String = "user_dismissed") {
        val appContext = context.applicationContext
        val stoppedFallback = synchronized(this) {
            val core = fallbackCore
            fallbackCore = null
            fallbackCoreAppContext = null
            core?.stop(callerSessionId = null, reason = reason) == true
        }

        // Send stop command to running service if started; stopService avoids FGS start errors.
        try {
            appContext.stopService(Intent(appContext, AlarmPlaybackService::class.java))
        } catch (_: Exception) {
        }

        if (!stoppedFallback) {
            val activeSession = AlarmVolumeController.getInstance(appContext).getActiveSessionId()
            if (activeSession.isNotBlank()) {
                AlarmVolumeController.getInstance(appContext).restoreOnSessionEnd(activeSession)
                AlarmVolumeRecoveryScheduler.cancelWatchdog(appContext)
            }
        }
    }

    internal fun notifyAlarmStopped(context: Context, sessionId: String, reason: String) {
        val appContext = context.applicationContext
        val stoppedIntent = Intent(AlarmPlaybackService.ACTION_ALARM_PLAYBACK_STOPPED).apply {
            setPackage(appContext.packageName)
            putExtra(AlarmPlaybackService.EXTRA_SESSION_ID, sessionId)
            putExtra(AlarmPlaybackService.EXTRA_STOP_REASON, reason)
        }
        try {
            appContext.sendBroadcast(stoppedIntent)
        } catch (_: Exception) {
        }
    }
}
