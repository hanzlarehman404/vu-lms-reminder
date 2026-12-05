package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.ChallanEntity
import com.example.data.model.RemoteNotificationItem
import com.example.data.model.RemoteNotificationSchedule
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PreferencesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("vu_lms_app_prefs", Context.MODE_PRIVATE)

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val challanListAdapter = moshi.adapter<List<ChallanEntity>>(
        Types.newParameterizedType(List::class.java, ChallanEntity::class.java)
    )
    private val remoteNotificationsListAdapter = moshi.adapter<List<RemoteNotificationItem>>(
        Types.newParameterizedType(List::class.java, RemoteNotificationItem::class.java)
    )

    private val _studentIdFlow = MutableStateFlow(getStudentId())
    val studentIdFlow: StateFlow<String> = _studentIdFlow.asStateFlow()

    private val _isLoggedInFlow = MutableStateFlow(isLoggedIn())
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedInFlow.asStateFlow()

    private val _privacyAcceptedFlow = MutableStateFlow(isPrivacyAccepted())
    val privacyAcceptedFlow: StateFlow<Boolean> = _privacyAcceptedFlow.asStateFlow()

    private val _lastSyncFlow = MutableStateFlow(getLastSyncTime())
    val lastSyncFlow: StateFlow<Long> = _lastSyncFlow.asStateFlow()

    private val _appThemeFlow = MutableStateFlow(getAppTheme())
    val appThemeFlow: StateFlow<String> = _appThemeFlow.asStateFlow()

    fun getStudentId(): String = prefs.getString(KEY_STUDENT_ID, "").orEmpty()
    fun getPassword(): String = prefs.getString(KEY_PASSWORD, "").orEmpty()
    fun isLoggedIn(): Boolean = prefs.getBoolean(KEY_IS_LOGGED_IN, false)
    fun isPrivacyAccepted(): Boolean = prefs.getBoolean(KEY_PRIVACY_ACCEPTED, false)
    fun getLastSyncTime(): Long = prefs.getLong(KEY_LAST_SYNC, 0L)

    fun getMorningSyncTime(): String = prefs.getString(KEY_MORNING_TIME, "09:00") ?: "09:00"
    fun getMiddayTime(): String = prefs.getString(KEY_MIDDAY_TIME, "14:00") ?: "14:00"
    fun getEveningReminderTime(): String = prefs.getString(KEY_EVENING_TIME, "21:00") ?: "21:00"
    fun isNextDayRoutineEnabled(): Boolean = prefs.getBoolean(KEY_NEXT_DAY_ROUTINE, true)
    fun isMiddayRoutineEnabled(): Boolean = prefs.getBoolean(KEY_MIDDAY_ROUTINE, true)

    fun isNotificationsEnabled(): Boolean = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
    fun isUrgentAlarmEnabled(): Boolean = prefs.getBoolean(KEY_URGENT_ALARM_ENABLED, true)
    fun isAlarmSoundEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_SOUND, true)
    fun isForceMaxAlarmVolumeEnabled(): Boolean = prefs.getBoolean(KEY_FORCE_MAX_ALARM_VOLUME, false)
    fun isOverrideMuteForUrgentAlarmEnabled(): Boolean = prefs.getBoolean(KEY_OVERRIDE_MUTE_URGENT_ALARM, false)
    fun getAlarmTimeoutSeconds(): Int {
        val stored = prefs.getInt(KEY_ALARM_TIMEOUT_SECONDS, DEFAULT_ALARM_TIMEOUT_SECONDS)
        return if (stored in ALLOWED_ALARM_TIMEOUT_SECONDS) stored else DEFAULT_ALARM_TIMEOUT_SECONDS
    }
    fun isVibrationEnabled(): Boolean = prefs.getBoolean(KEY_VIBRATION, true)
    fun getNotificationRingtone(): String = prefs.getString(KEY_NOTIFICATION_RINGTONE, "alarm") ?: "alarm"
    fun getNotificationToneUri(): String = prefs.getString(KEY_NOTIFICATION_TONE_URI, "").orEmpty()
    fun getNotificationToneName(): String =
        prefs.getString(KEY_NOTIFICATION_TONE_NAME, DEFAULT_NOTIFICATION_TONE_NAME)
            ?: DEFAULT_NOTIFICATION_TONE_NAME
    fun getAppTheme(): String = prefs.getString(KEY_APP_THEME, "system") ?: "system"

    fun isAutoSyncOnLaunch(): Boolean = prefs.getBoolean(KEY_AUTO_SYNC_ON_LAUNCH, true)
    fun setAutoSyncOnLaunch(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC_ON_LAUNCH, enabled).apply()
    }
    fun hasPromptedAutoSync(): Boolean = prefs.getBoolean(KEY_HAS_PROMPTED_AUTO_SYNC, false)
    fun setHasPromptedAutoSync(prompted: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_PROMPTED_AUTO_SYNC, prompted).apply()
    }

    fun getStudentProfile(): com.example.data.model.StudentProfile {
        val id = prefs.getString("prof_student_id", "").orEmpty().ifEmpty { getStudentId() }
        val name = prefs.getString("prof_student_name", "").orEmpty()
        val prog = prefs.getString("prof_study_program", "").orEmpty()
        val cgpa = prefs.getString("prof_cgpa", "").orEmpty()
        val eff = prefs.getString("prof_effective_cgpa", "").orEmpty()
        val earned = prefs.getString("prof_credits_earned", "").orEmpty()
        val exemp = prefs.getString("prof_credits_exempted", "").orEmpty()
        val semNo = prefs.getString("prof_semester_no", "").orEmpty()
        val semName = prefs.getString("prof_semester_name", "").orEmpty()
        return com.example.data.model.StudentProfile(
            studentId = id,
            studentName = name,
            studyProgram = prog,
            cgpa = cgpa,
            effectiveCgpa = eff,
            creditsEarned = earned,
            creditsExempted = exemp,
            currentSemesterNo = semNo,
            semesterName = semName
        )
    }

    fun saveStudentProfile(profile: com.example.data.model.StudentProfile): com.example.data.model.StudentProfile {
        val existing = getStudentProfile()
        val merged = com.example.data.model.StudentProfile(
            studentId = profile.studentId.ifBlank { existing.studentId }.ifBlank { getStudentId() },
            studentName = profile.studentName.ifBlank { existing.studentName },
            studyProgram = profile.studyProgram.ifBlank { existing.studyProgram },
            cgpa = profile.cgpa.ifBlank { existing.cgpa },
            effectiveCgpa = profile.effectiveCgpa.ifBlank { existing.effectiveCgpa },
            creditsEarned = profile.creditsEarned.ifBlank { existing.creditsEarned },
            creditsExempted = profile.creditsExempted.ifBlank { existing.creditsExempted },
            currentSemesterNo = profile.currentSemesterNo.ifBlank { existing.currentSemesterNo },
            semesterName = profile.semesterName.ifBlank { existing.semesterName }
        )
        prefs.edit()
            .putString("prof_student_id", merged.studentId)
            .putString("prof_student_name", merged.studentName)
            .putString("prof_study_program", merged.studyProgram)
            .putString("prof_cgpa", merged.cgpa)
            .putString("prof_effective_cgpa", merged.effectiveCgpa)
            .putString("prof_credits_earned", merged.creditsEarned)
            .putString("prof_credits_exempted", merged.creditsExempted)
            .putString("prof_semester_no", merged.currentSemesterNo)
            .putString("prof_semester_name", merged.semesterName)
            .commit()
        return merged
    }

    fun saveCurrentSubjects(subjects: List<com.example.data.model.EnrolledSubject>) {
        if (subjects.isEmpty()) return
        val serialized = subjects.joinToString(";") { "${it.code}|${it.title}" }
        prefs.edit().putString("cached_enrolled_subjects", serialized).commit()
    }

    fun getCurrentSubjects(): List<com.example.data.model.EnrolledSubject> {
        val serialized = prefs.getString("cached_enrolled_subjects", "").orEmpty()
        if (serialized.isEmpty()) return emptyList()
        return serialized.split(";").mapNotNull {
            val parts = it.split("|")
            if (parts.size >= 2) com.example.data.model.EnrolledSubject(parts[0], parts[1]) else null
        }
    }

    fun saveChallans(challans: List<ChallanEntity>) {
        try {
            // Strip oversized ASP.NET viewstate before persisting JSON
            val compact = challans.map {
                it.copy(viewState = "", viewStateGenerator = "", previousPage = "")
            }
            val json = challanListAdapter.toJson(compact)
            prefs.edit().putString("cached_challans_json", json).commit()
        } catch (_: Exception) {
        }
    }

    fun getChallans(): List<ChallanEntity> {
        val json = prefs.getString("cached_challans_json", "").orEmpty()
        if (json.isEmpty()) return emptyList()
        return try {
            challanListAdapter.fromJson(json).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveLogin(studentId: String, pass: String) {
        prefs.edit()
            .putString(KEY_STUDENT_ID, studentId.trim().uppercase())
            .putString(KEY_PASSWORD, pass)
            .putBoolean(KEY_IS_LOGGED_IN, true)
            .commit()
        _studentIdFlow.value = studentId.trim().uppercase()
        _isLoggedInFlow.value = true
    }

    fun clearLogin() {
        prefs.edit()
            .remove(KEY_STUDENT_ID)
            .remove(KEY_PASSWORD)
            .remove("prof_student_id")
            .remove("prof_student_name")
            .remove("prof_study_program")
            .remove("prof_cgpa")
            .remove("prof_effective_cgpa")
            .remove("prof_credits_earned")
            .remove("prof_credits_exempted")
            .remove("prof_semester_no")
            .remove("prof_semester_name")
            .remove("cached_enrolled_subjects")
            .remove("cached_challans_json")
            .remove(KEY_FEE_OVERDUE_NOTIF_SHOWN_MAP)
            .putBoolean(KEY_IS_LOGGED_IN, false)
            .commit()
        _studentIdFlow.value = ""
        _isLoggedInFlow.value = false
    }

    fun setPrivacyAccepted(accepted: Boolean) {
        prefs.edit().putBoolean(KEY_PRIVACY_ACCEPTED, accepted).apply()
        _privacyAcceptedFlow.value = accepted
    }

    fun setLastSyncTime(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC, timestamp).apply()
        _lastSyncFlow.value = timestamp
    }

    fun setRoutineTimes(morningTime: String, eveningTime: String) {
        prefs.edit()
            .putString(KEY_MORNING_TIME, morningTime)
            .putString(KEY_EVENING_TIME, eveningTime)
            .apply()
    }

    fun setRoutineTimes(morningTime: String, middayTime: String, eveningTime: String) {
        prefs.edit()
            .putString(KEY_MORNING_TIME, morningTime)
            .putString(KEY_MIDDAY_TIME, middayTime)
            .putString(KEY_EVENING_TIME, eveningTime)
            .apply()
    }

    fun setMiddayRoutineEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MIDDAY_ROUTINE, enabled).apply()
    }

    fun setNextDayRoutineEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NEXT_DAY_ROUTINE, enabled).apply()
    }

    fun setNotificationRingtone(ringtone: String) {
        prefs.edit().putString(KEY_NOTIFICATION_RINGTONE, ringtone).apply()
    }

    fun setNotificationTone(uri: String, displayName: String) {
        val cleanUri = uri.trim()
        val cleanName = displayName.trim().ifEmpty { DEFAULT_NOTIFICATION_TONE_NAME }
        prefs.edit()
            .putString(KEY_NOTIFICATION_TONE_URI, cleanUri)
            .putString(KEY_NOTIFICATION_TONE_NAME, cleanName)
            .apply()
    }

    fun resetNotificationTone() {
        prefs.edit()
            .remove(KEY_NOTIFICATION_TONE_URI)
            .putString(KEY_NOTIFICATION_TONE_NAME, DEFAULT_NOTIFICATION_TONE_NAME)
            .apply()
    }

    fun resolveNotificationChannelKey(): String {
        if (!isAlarmSoundEnabled()) return "silent"
        val customUri = getNotificationToneUri()
        if (customUri.isBlank()) return "default"
        return customUri.hashCode().toUInt().toString(16)
    }

    fun setNotificationSettings(
        enabled: Boolean,
        urgentAlarm: Boolean,
        sound: Boolean,
        vibrate: Boolean
    ) {
        prefs.edit()
            .putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled)
            .putBoolean(KEY_URGENT_ALARM_ENABLED, urgentAlarm)
            .putBoolean(KEY_ALARM_SOUND, sound)
            .putBoolean(KEY_VIBRATION, vibrate)
            .apply()
    }

    fun setForceMaxAlarmVolumeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FORCE_MAX_ALARM_VOLUME, enabled).apply()
    }

    fun setOverrideMuteForUrgentAlarmEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OVERRIDE_MUTE_URGENT_ALARM, enabled).apply()
    }

    fun setAlarmTimeoutSeconds(seconds: Int) {
        val sanitized = if (seconds in ALLOWED_ALARM_TIMEOUT_SECONDS) seconds else DEFAULT_ALARM_TIMEOUT_SECONDS
        prefs.edit().putInt(KEY_ALARM_TIMEOUT_SECONDS, sanitized).apply()
    }

    data class AlarmVolumeSessionState(
        val activeSessionId: String = "",
        val ownerProcessId: String = "",
        val hasVolumeCheckpoint: Boolean = false,
        val savedAlarmVolume: Int = -1
    )

    fun getAlarmVolumeSessionState(): AlarmVolumeSessionState {
        return AlarmVolumeSessionState(
            activeSessionId = prefs.getString(KEY_ALARM_SESSION_ID, "").orEmpty(),
            ownerProcessId = prefs.getString(KEY_ALARM_SESSION_OWNER_PROCESS_ID, "").orEmpty(),
            hasVolumeCheckpoint = prefs.getBoolean(KEY_ALARM_VOLUME_CHECKPOINT_ACTIVE, false),
            savedAlarmVolume = prefs.getInt(KEY_SAVED_ALARM_VOLUME, -1)
        )
    }

    fun saveAlarmVolumeSessionState(state: AlarmVolumeSessionState): Boolean {
        return prefs.edit()
            .putString(KEY_ALARM_SESSION_ID, state.activeSessionId)
            .putString(KEY_ALARM_SESSION_OWNER_PROCESS_ID, state.ownerProcessId)
            .putBoolean(KEY_ALARM_VOLUME_CHECKPOINT_ACTIVE, state.hasVolumeCheckpoint)
            .putInt(KEY_SAVED_ALARM_VOLUME, state.savedAlarmVolume)
            .commit()
    }

    fun clearAlarmVolumeSessionState(): Boolean {
        return prefs.edit()
            .remove(KEY_ALARM_SESSION_ID)
            .remove(KEY_ALARM_SESSION_OWNER_PROCESS_ID)
            .remove(KEY_ALARM_VOLUME_CHECKPOINT_ACTIVE)
            .remove(KEY_SAVED_ALARM_VOLUME)
            .commit()
    }

    fun setAppTheme(theme: String) {
        prefs.edit().putString(KEY_APP_THEME, theme).apply()
        _appThemeFlow.value = theme
    }

    fun getPopupLastShownTimestamp(notificationId: String): Long {
        if (notificationId.isBlank()) return 0L
        val raw = prefs.getString(KEY_NOTIFICATION_POPUP_SHOWN_MAP, "").orEmpty()
        if (raw.isEmpty()) return 0L
        return try {
            val obj = org.json.JSONObject(raw)
            obj.optLong(notificationId, 0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun markNotificationPopupShown(notificationId: String, timestampMs: Long = System.currentTimeMillis()) {
        if (notificationId.isBlank()) return
        val raw = prefs.getString(KEY_NOTIFICATION_POPUP_SHOWN_MAP, "").orEmpty()
        val obj = try {
            if (raw.isNotEmpty()) org.json.JSONObject(raw) else org.json.JSONObject()
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        obj.put(notificationId, timestampMs)
        prefs.edit().putString(KEY_NOTIFICATION_POPUP_SHOWN_MAP, obj.toString()).commit()
    }

    fun canShowNotificationPopup(
        item: RemoteNotificationItem,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!item.showPopup || item.id.isBlank()) return false
        if (item.popupFrequency.equals(RemoteNotificationItem.FREQUENCY_ALWAYS, ignoreCase = true)) {
            return true
        }
        val lastShown = getPopupLastShownTimestamp(item.id)
        if (lastShown <= 0L) return true
        if (item.popupFrequency.equals(RemoteNotificationItem.FREQUENCY_ONCE_PER_ID, ignoreCase = true)) {
            return false
        }
        // Default: once_per_day (compare local calendar day)
        val lastDay = RemoteNotificationSchedule.localCalendarDayKey(lastShown)
        val todayDay = RemoteNotificationSchedule.localCalendarDayKey(nowMillis)
        return lastDay != todayDay
    }

    fun getNotificationBarLastShownTimestamp(notificationId: String): Long {
        if (notificationId.isBlank()) return 0L
        val raw = prefs.getString(KEY_NOTIFICATION_BAR_SHOWN_MAP, "").orEmpty()
        if (raw.isEmpty()) return 0L
        return try {
            val obj = org.json.JSONObject(raw)
            obj.optLong(notificationId, 0L)
        } catch (_: Exception) {
            0L
        }
    }

    fun markNotificationBarShown(notificationId: String, timestampMs: Long = System.currentTimeMillis()) {
        if (notificationId.isBlank()) return
        val raw = prefs.getString(KEY_NOTIFICATION_BAR_SHOWN_MAP, "").orEmpty()
        val obj = try {
            if (raw.isNotEmpty()) org.json.JSONObject(raw) else org.json.JSONObject()
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        obj.put(notificationId, timestampMs)
        prefs.edit().putString(KEY_NOTIFICATION_BAR_SHOWN_MAP, obj.toString()).commit()
    }

    fun canShowNotificationBar(
        item: RemoteNotificationItem,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isNotificationsEnabled()) return false
        if (!item.showNotificationBar || item.id.isBlank()) return false
        if (item.notificationBarFrequency.equals(RemoteNotificationItem.BAR_FREQUENCY_ALWAYS, ignoreCase = true)) {
            return true
        }
        val lastShown = getNotificationBarLastShownTimestamp(item.id)
        if (lastShown <= 0L) return true
        return when (item.notificationBarFrequency.lowercase(java.util.Locale.US)) {
            RemoteNotificationItem.BAR_FREQUENCY_ONCE_PER_DAY -> {
                val lastDay = RemoteNotificationSchedule.localCalendarDayKey(lastShown)
                val todayDay = RemoteNotificationSchedule.localCalendarDayKey(nowMillis)
                lastDay != todayDay
            }
            RemoteNotificationItem.BAR_FREQUENCY_INTERVAL -> {
                val cooldownMs = item.notificationBarCooldownMinutes.coerceAtLeast(1) * 60_000L
                (nowMillis - lastShown) >= cooldownMs
            }
            RemoteNotificationItem.BAR_FREQUENCY_ONCE_PER_ID -> false
            else -> false
        }
    }

    fun canShowOverdueFeeNotification(
        challanNo: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val cleanNo = challanNo.trim()
        if (cleanNo.isEmpty() || !isNotificationsEnabled()) return false
        val todayDay = RemoteNotificationSchedule.localCalendarDayKey(nowMillis)
        val raw = prefs.getString(KEY_FEE_OVERDUE_NOTIF_SHOWN_MAP, "").orEmpty()
        if (raw.isEmpty()) return true
        return try {
            val obj = org.json.JSONObject(raw)
            val lastDay = obj.optString(cleanNo, "")
            lastDay != todayDay
        } catch (_: Exception) {
            true
        }
    }

    fun markOverdueFeeNotificationShown(
        challanNo: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val cleanNo = challanNo.trim()
        if (cleanNo.isEmpty()) return
        val todayDay = RemoteNotificationSchedule.localCalendarDayKey(nowMillis)
        val raw = prefs.getString(KEY_FEE_OVERDUE_NOTIF_SHOWN_MAP, "").orEmpty()
        val obj = try {
            if (raw.isNotEmpty()) org.json.JSONObject(raw) else org.json.JSONObject()
        } catch (_: Exception) {
            org.json.JSONObject()
        }
        obj.put(cleanNo, todayDay)
        prefs.edit().putString(KEY_FEE_OVERDUE_NOTIF_SHOWN_MAP, obj.toString()).commit()
    }

    fun saveCachedRemoteNotifications(items: List<RemoteNotificationItem>) {
        try {
            val json = remoteNotificationsListAdapter.toJson(items)
            prefs.edit().putString(KEY_CACHED_REMOTE_NOTIFICATIONS, json).commit()
        } catch (_: Exception) {
        }
    }

    fun getCachedRemoteNotifications(): List<RemoteNotificationItem> {
        val json = prefs.getString(KEY_CACHED_REMOTE_NOTIFICATIONS, "").orEmpty()
        if (json.isEmpty()) return emptyList()
        return try {
            remoteNotificationsListAdapter.fromJson(json).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_PASSWORD = "student_password"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
        private const val KEY_PRIVACY_ACCEPTED = "privacy_policy_accepted"
        private const val KEY_LAST_SYNC = "last_sync_time"

        private const val KEY_MORNING_TIME = "routine_morning_time" // e.g. "09:00"
        private const val KEY_MIDDAY_TIME = "routine_midday_time" // e.g. "14:00"
        private const val KEY_EVENING_TIME = "routine_evening_time" // e.g. "21:00"
        private const val KEY_NEXT_DAY_ROUTINE = "next_day_routine_enabled"
        private const val KEY_MIDDAY_ROUTINE = "midday_routine_enabled"

        private const val KEY_NOTIFICATIONS_ENABLED = "notif_enabled"
        private const val KEY_URGENT_ALARM_ENABLED = "urgent_alarm_enabled"
        private const val KEY_ALARM_SOUND = "alarm_sound_enabled"
        private const val KEY_FORCE_MAX_ALARM_VOLUME = "force_max_alarm_volume"
        private const val KEY_OVERRIDE_MUTE_URGENT_ALARM = "override_mute_urgent_alarm"
        private const val KEY_ALARM_TIMEOUT_SECONDS = "alarm_timeout_seconds"
        const val DEFAULT_ALARM_TIMEOUT_SECONDS = 120
        val ALLOWED_ALARM_TIMEOUT_SECONDS = listOf(60, 120, 300, 600, 0)
        private const val KEY_ALARM_SESSION_ID = "alarm_active_session_id"
        private const val KEY_ALARM_SESSION_OWNER_PROCESS_ID = "alarm_session_owner_process_id"
        private const val KEY_ALARM_VOLUME_CHECKPOINT_ACTIVE = "alarm_volume_checkpoint_active"
        private const val KEY_SAVED_ALARM_VOLUME = "alarm_saved_stream_volume"
        private const val KEY_VIBRATION = "alarm_vibrate_enabled"
        private const val KEY_NOTIFICATION_RINGTONE = "notification_ringtone_type"
        private const val KEY_NOTIFICATION_TONE_URI = "notification_tone_uri"
        private const val KEY_NOTIFICATION_TONE_NAME = "notification_tone_name"
        const val DEFAULT_NOTIFICATION_TONE_NAME = "System Default Notification"
        private const val KEY_APP_THEME = "app_theme_mode" // "system", "light", "dark"
        private const val KEY_AUTO_SYNC_ON_LAUNCH = "auto_sync_on_launch"
        private const val KEY_HAS_PROMPTED_AUTO_SYNC = "has_prompted_auto_sync"
        private const val KEY_NOTIFICATION_POPUP_SHOWN_MAP = "remote_notification_popup_shown_map"
        private const val KEY_NOTIFICATION_BAR_SHOWN_MAP = "remote_notification_bar_shown_map"
        private const val KEY_FEE_OVERDUE_NOTIF_SHOWN_MAP = "fee_overdue_notif_shown_map"
        private const val KEY_CACHED_REMOTE_NOTIFICATIONS = "cached_remote_notifications_json"
    }
}
