package com.example.receiver

import android.content.Context
import android.media.AudioManager
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.PreferencesManager
import java.util.UUID
import java.util.concurrent.TimeUnit

object AlarmProcessIdentity {
    val currentProcessId: String = UUID.randomUUID().toString()
}

interface AlarmAudioGateway {
    val isVolumeFixed: Boolean
    fun getAlarmVolume(): Int
    fun getMaxAlarmVolume(): Int
    fun setAlarmVolume(volume: Int)
}

class AndroidAlarmAudioGateway(context: Context) : AlarmAudioGateway {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override val isVolumeFixed: Boolean
        get() = try {
            audioManager.isVolumeFixed
        } catch (_: Exception) {
            true
        }

    override fun getAlarmVolume(): Int {
        return audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
    }

    override fun getMaxAlarmVolume(): Int {
        return audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
    }

    override fun setAlarmVolume(volume: Int) {
        val max = getMaxAlarmVolume().coerceAtLeast(0)
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, volume.coerceIn(0, max), 0)
    }
}

data class AlarmSessionAcquireResult(
    val sessionId: String,
    val isNewSession: Boolean,
    val volumeBoosted: Boolean
)

/**
 * Centralized, idempotent controller for temporarily boosting and safely restoring
 * AudioManager.STREAM_ALARM during urgent app alarms.
 *
 * Uses persisted session ownership ([PreferencesManager.AlarmVolumeSessionState]) so
 * process restarts and WorkManager recovery never depend on unguaranteed lifecycle callbacks
 * or in-memory flags, and never restore volume over an active alarm session.
 */
class AlarmVolumeController(
    private val prefs: PreferencesManager,
    private val audioGateway: AlarmAudioGateway,
    private val currentProcessIdProvider: () -> String = { AlarmProcessIdentity.currentProcessId }
) {
    private val volumeLock = Any()

    fun acquireOrJoinSession(
        forceMaxAlarmVolume: Boolean,
        shouldPlaySound: Boolean,
        processId: String = currentProcessIdProvider()
    ): AlarmSessionAcquireResult {
        synchronized(volumeLock) {
            var existing = prefs.getAlarmVolumeSessionState()

            // If a leftover session belonged to a dead previous process, restore it before
            // capturing any baseline volume for a brand-new session in this process.
            if (existing.activeSessionId.isNotBlank() &&
                existing.ownerProcessId.isNotBlank() &&
                existing.ownerProcessId != processId
            ) {
                restoreSavedVolumeInternal(existing)
                prefs.clearAlarmVolumeSessionState()
                existing = PreferencesManager.AlarmVolumeSessionState()
            }

            // Single active urgent alarm session: additional triggers join/update the existing
            // session without replacing its ownership or overwriting the saved baseline volume.
            if (existing.activeSessionId.isNotBlank()) {
                var boosted = existing.hasVolumeCheckpoint
                if (shouldPlaySound && forceMaxAlarmVolume && !safeIsVolumeFixed()) {
                    if (existing.hasVolumeCheckpoint) {
                        val maxVol = safeGetMaxAlarmVolume()
                        if (maxVol != null && maxVol > 0) {
                            boosted = safeSetAlarmVolume(maxVol)
                        }
                    } else {
                        val currentVol = safeGetAlarmVolume()
                        val maxVol = safeGetMaxAlarmVolume()
                        if (currentVol != null && maxVol != null && maxVol > 0) {
                            val updated = existing.copy(
                                ownerProcessId = existing.ownerProcessId.ifBlank { processId },
                                hasVolumeCheckpoint = true,
                                savedAlarmVolume = currentVol
                            )
                            prefs.saveAlarmVolumeSessionState(updated)
                            if (safeSetAlarmVolume(maxVol)) {
                                boosted = true
                            } else {
                                prefs.saveAlarmVolumeSessionState(
                                    updated.copy(hasVolumeCheckpoint = false, savedAlarmVolume = -1)
                                )
                                boosted = false
                            }
                        }
                    }
                }
                return AlarmSessionAcquireResult(
                    sessionId = existing.activeSessionId,
                    isNewSession = false,
                    volumeBoosted = boosted
                )
            }

            val newSessionId = UUID.randomUUID().toString()
            if (shouldPlaySound && forceMaxAlarmVolume && !safeIsVolumeFixed()) {
                val currentVol = safeGetAlarmVolume()
                val maxVol = safeGetMaxAlarmVolume()
                if (currentVol != null && maxVol != null && maxVol > 0) {
                    val checkpointState = PreferencesManager.AlarmVolumeSessionState(
                        activeSessionId = newSessionId,
                        ownerProcessId = processId,
                        hasVolumeCheckpoint = true,
                        savedAlarmVolume = currentVol
                    )
                    // Persist baseline checkpoint synchronously BEFORE raising STREAM_ALARM.
                    prefs.saveAlarmVolumeSessionState(checkpointState)
                    if (safeSetAlarmVolume(maxVol)) {
                        return AlarmSessionAcquireResult(
                            sessionId = newSessionId,
                            isNewSession = true,
                            volumeBoosted = true
                        )
                    } else {
                        // Roll back checkpoint if OS/DND/OEM blocked volume modification.
                        prefs.saveAlarmVolumeSessionState(
                            checkpointState.copy(hasVolumeCheckpoint = false, savedAlarmVolume = -1)
                        )
                        return AlarmSessionAcquireResult(
                            sessionId = newSessionId,
                            isNewSession = true,
                            volumeBoosted = false
                        )
                    }
                }
            }

            prefs.saveAlarmVolumeSessionState(
                PreferencesManager.AlarmVolumeSessionState(
                    activeSessionId = newSessionId,
                    ownerProcessId = processId,
                    hasVolumeCheckpoint = false,
                    savedAlarmVolume = -1
                )
            )
            return AlarmSessionAcquireResult(
                sessionId = newSessionId,
                isNewSession = true,
                volumeBoosted = false
            )
        }
    }

    fun ensureMaxVolumeIfBoosted(
        sessionId: String,
        forceMaxAlarmVolume: Boolean,
        shouldPlaySound: Boolean
    ): Boolean {
        if (sessionId.isBlank() || !forceMaxAlarmVolume || !shouldPlaySound) return false
        synchronized(volumeLock) {
            val state = prefs.getAlarmVolumeSessionState()
            if (state.activeSessionId != sessionId || !state.hasVolumeCheckpoint || safeIsVolumeFixed()) {
                return false
            }
            val maxVol = safeGetMaxAlarmVolume() ?: return false
            if (maxVol <= 0) return false
            return safeSetAlarmVolume(maxVol)
        }
    }

    /**
     * Restores the previously saved STREAM_ALARM volume and clears the session checkpoint.
     * Strictly requires [sessionId] to match the active owning session and is idempotent.
     */
    fun restoreOnSessionEnd(sessionId: String): Boolean {
        if (sessionId.isBlank()) return false
        synchronized(volumeLock) {
            val state = prefs.getAlarmVolumeSessionState()
            if (state.activeSessionId.isBlank()) return false
            if (state.activeSessionId != sessionId) {
                Log.d(TAG, "Ignoring restore request for non-owning session=$sessionId active=${state.activeSessionId}")
                return false
            }
            restoreSavedVolumeInternal(state)
            prefs.clearAlarmVolumeSessionState()
            return true
        }
    }

    /**
     * Process-safe recovery for WorkManager and cold process startup.
     *
     * Never restores volume when [expectedSessionId] does not match the current active session
     * or when the owning session still belongs to [currentProcessId].
     */
    fun recoverOrphanedSession(
        expectedSessionId: String? = null,
        currentProcessId: String = currentProcessIdProvider()
    ): Boolean {
        synchronized(volumeLock) {
            val state = prefs.getAlarmVolumeSessionState()
            if (state.activeSessionId.isBlank()) return false
            if (!expectedSessionId.isNullOrBlank() && state.activeSessionId != expectedSessionId) {
                return false
            }
            if (state.ownerProcessId.isNotBlank() && state.ownerProcessId == currentProcessId) {
                // Valid active session still owned by this live process.
                return false
            }
            restoreSavedVolumeInternal(state)
            prefs.clearAlarmVolumeSessionState()
            return true
        }
    }

    fun getActiveSessionId(): String {
        synchronized(volumeLock) {
            return prefs.getAlarmVolumeSessionState().activeSessionId
        }
    }

    private fun restoreSavedVolumeInternal(state: PreferencesManager.AlarmVolumeSessionState) {
        if (!state.hasVolumeCheckpoint || state.savedAlarmVolume < 0) return
        if (safeIsVolumeFixed()) return
        safeSetAlarmVolume(state.savedAlarmVolume)
    }

    private fun safeIsVolumeFixed(): Boolean {
        return try {
            audioGateway.isVolumeFixed
        } catch (_: Exception) {
            true
        }
    }

    private fun safeGetAlarmVolume(): Int? {
        return try {
            audioGateway.getAlarmVolume().coerceAtLeast(0)
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException reading STREAM_ALARM volume", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading STREAM_ALARM volume", e)
            null
        }
    }

    private fun safeGetMaxAlarmVolume(): Int? {
        return try {
            audioGateway.getMaxAlarmVolume().coerceAtLeast(0)
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException reading max STREAM_ALARM volume", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading max STREAM_ALARM volume", e)
            null
        }
    }

    private fun safeSetAlarmVolume(volume: Int): Boolean {
        return try {
            audioGateway.setAlarmVolume(volume)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException setting STREAM_ALARM volume (DND/OEM policy)", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed setting STREAM_ALARM volume", e)
            false
        }
    }

    companion object {
        private const val TAG = "AlarmVolumeController"

        @Volatile
        private var instance: AlarmVolumeController? = null

        @Volatile
        private var cachedAppContext: Context? = null

        fun getInstance(context: Context): AlarmVolumeController {
            val appContext = context.applicationContext
            val existing = instance
            if (existing != null && cachedAppContext === appContext) return existing
            return synchronized(this) {
                val doubleChecked = instance
                if (doubleChecked != null && cachedAppContext === appContext) {
                    doubleChecked
                } else {
                    cachedAppContext = appContext
                    AlarmVolumeController(
                        prefs = PreferencesManager(appContext),
                        audioGateway = AndroidAlarmAudioGateway(appContext)
                    ).also { instance = it }
                }
            }
        }
    }
}

class AlarmVolumeRecoveryWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val expectedSessionId = inputData.getString(KEY_EXPECTED_SESSION_ID).orEmpty()
        if (expectedSessionId.isBlank()) {
            return Result.success()
        }
        AlarmVolumeController.getInstance(applicationContext)
            .recoverOrphanedSession(expectedSessionId = expectedSessionId)
        return Result.success()
    }

    companion object {
        const val KEY_EXPECTED_SESSION_ID = "expected_session_id"
    }
}

object AlarmVolumeRecoveryScheduler {
    private const val UNIQUE_WORK_NAME = "alarm_volume_recovery_watchdog"
    private const val UNLIMITED_WATCHDOG_DELAY_SECONDS = 15 * 60L

    fun scheduleWatchdog(
        context: Context,
        sessionId: String,
        timeoutSeconds: Int
    ) {
        if (sessionId.isBlank()) return
        val delaySeconds = if (timeoutSeconds > 0) {
            timeoutSeconds.toLong() + 15L
        } else {
            UNLIMITED_WATCHDOG_DELAY_SECONDS
        }
        runCatching {
            val request = OneTimeWorkRequestBuilder<AlarmVolumeRecoveryWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(
                    workDataOf(AlarmVolumeRecoveryWorker.KEY_EXPECTED_SESSION_ID to sessionId)
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun cancelWatchdog(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
