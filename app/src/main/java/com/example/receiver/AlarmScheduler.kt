package com.example.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.local.PreferencesManager
import com.example.data.model.ActivityEntity
import java.util.Calendar

class AlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val prefs = PreferencesManager(context)

    fun scheduleRoutines() {
        if (!prefs.isNotificationsEnabled()) {
            cancelRoutines()
            return
        }

        scheduleDailyRoutine(prefs.getMorningSyncTime(), REQUEST_CODE_MORNING, AlarmBroadcastReceiver.ACTION_MORNING_ROUTINE)
        if (prefs.isMiddayRoutineEnabled()) {
            scheduleDailyRoutine(prefs.getMiddayTime(), REQUEST_CODE_MIDDAY, AlarmBroadcastReceiver.ACTION_MIDDAY_ROUTINE)
        }
        scheduleDailyRoutine(prefs.getEveningReminderTime(), REQUEST_CODE_EVENING, AlarmBroadcastReceiver.ACTION_EVENING_ROUTINE)
    }

    private fun scheduleDailyRoutine(timeStr: String, requestCode: Int, action: String) {
        val parts = timeStr.split(":")
        val defaultHour = when (requestCode) {
            REQUEST_CODE_MIDDAY -> 14
            REQUEST_CODE_EVENING -> 21
            else -> 9
        }
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: defaultHour
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        val intent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            this.action = action
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true

            if (canExact) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        cal.timeInMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        cal.timeInMillis,
                        pendingIntent
                    )
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        cal.timeInMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.set(
                        AlarmManager.RTC_WAKEUP,
                        cal.timeInMillis,
                        pendingIntent
                    )
                }
            }
            Log.d(TAG, "Scheduled routine (action=$action) at ${cal.time}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule routine", e)
        }
    }

    fun scheduleActivityReminders(activity: ActivityEntity) {
        // Obey rule: No notification/alarm for non-4 activities, completed, or expired items
        val now = System.currentTimeMillis()
        if (!activity.supportsReminders() || activity.isCompleted || activity.endDate <= now) {
            cancelAlarmsForActivity(activity.id)
            return
        }

        // If activity is due today, schedule urgent alert for 2 hours before deadline
        if (activity.isDueToday(now) && prefs.isUrgentAlarmEnabled()) {
            val triggerTime = activity.endDate - (2 * 3600 * 1000L)
            if (triggerTime > now) {
                val requestCode = (activity.id.hashCode() xor 9999).coerceAtLeast(0)
                val intent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
                    action = AlarmBroadcastReceiver.ACTION_ACTIVITY_ALARM
                    putExtra(AlarmBroadcastReceiver.EXTRA_ACTIVITY_ID, activity.id)
                    putExtra(AlarmBroadcastReceiver.EXTRA_IS_URGENT, true)
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                scheduleAlarmCompat(triggerTime, pi)
            }
        }
    }

    fun cancelAlarmsForActivity(activityId: String) {
        val requestCodes = listOf(
            (activityId.hashCode() xor 9999).coerceAtLeast(0),
            (activityId.hashCode() xor 8888).coerceAtLeast(0)
        )
        for (requestCode in requestCodes) {
            val actionIntent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
                action = AlarmBroadcastReceiver.ACTION_ACTIVITY_ALARM
            }
            PendingIntent.getBroadcast(
                context,
                requestCode,
                actionIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )?.let { pi ->
                alarmManager.cancel(pi)
                pi.cancel()
            }
            val legacyIntent = Intent(context, AlarmBroadcastReceiver::class.java)
            PendingIntent.getBroadcast(
                context,
                requestCode,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )?.let { pi ->
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    fun cancelRoutines() {
        val morningIntent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_MORNING_ROUTINE
        }
        val morningPi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_MORNING,
            morningIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        morningPi?.let { alarmManager.cancel(it) }

        val middayIntent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_MIDDAY_ROUTINE
        }
        val middayPi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_MIDDAY,
            middayIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        middayPi?.let { alarmManager.cancel(it) }

        val eveningIntent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_EVENING_ROUTINE
        }
        val eveningPi = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_EVENING,
            eveningIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        eveningPi?.let { alarmManager.cancel(it) }
    }

    fun rescheduleAll(activities: List<ActivityEntity>) {
        scheduleRoutines()
        val now = System.currentTimeMillis()
        for (activity in activities) {
            if (activity.supportsReminders() && !activity.isCompleted && activity.endDate > now && activity.isAvailable(now)) {
                scheduleActivityReminders(activity)
            } else {
                cancelAlarmsForActivity(activity.id)
            }
        }
    }

    fun scheduleSnooze(activityId: String, delayMinutes: Int = 30) {
        val triggerTime = System.currentTimeMillis() + (delayMinutes * 60 * 1000L)
        val requestCode = (activityId.hashCode() xor 8888).coerceAtLeast(0)
        val intent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_ACTIVITY_ALARM
            putExtra(AlarmBroadcastReceiver.EXTRA_ACTIVITY_ID, activityId)
            putExtra(AlarmBroadcastReceiver.EXTRA_IS_URGENT, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(triggerTime, pi)
    }

    fun scheduleFeeSnooze(challanNo: String, delayMinutes: Int = 30) {
        val cleanNo = challanNo.trim()
        if (cleanNo.isEmpty()) return
        val triggerTime = System.currentTimeMillis() + (delayMinutes * 60 * 1000L)
        val requestCode = (cleanNo.hashCode() xor 7777).coerceAtLeast(0)
        val intent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_FEE_ALARM
            putExtra(AlarmBroadcastReceiver.EXTRA_CHALLAN_NO, cleanNo)
            putExtra(AlarmBroadcastReceiver.EXTRA_IS_URGENT, true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmCompat(triggerTime, pi)
    }

    fun cancelAlarmsForFeeChallan(challanNo: String) {
        val cleanNo = challanNo.trim()
        if (cleanNo.isEmpty()) return
        val requestCode = (cleanNo.hashCode() xor 7777).coerceAtLeast(0)
        val intent = Intent(context, AlarmBroadcastReceiver::class.java).apply {
            action = AlarmBroadcastReceiver.ACTION_FEE_ALARM
        }
        PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let { pi ->
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun scheduleAlarmCompat(triggerTime: Long, pendingIntent: PendingIntent) {
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else true

            if (canExact) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error scheduling alarm compat", e)
        }
    }

    companion object {
        private const val TAG = "AlarmScheduler"
        const val REQUEST_CODE_MORNING = 101
        const val REQUEST_CODE_MIDDAY = 103
        const val REQUEST_CODE_EVENING = 102
    }
}
