package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.ChallanEntity
import com.example.data.repository.VuLmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class FeeRoutinePhase {
    MORNING,
    MIDDAY,
    EVENING
}

object FeeReminderEvaluator {
    fun dispatchRoutineFeeAlerts(
        challans: List<ChallanEntity>,
        phase: FeeRoutinePhase,
        prefs: PreferencesManager,
        notificationHelper: NotificationHelper,
        alarmScheduler: AlarmScheduler? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        for (challan in challans) {
            if (challan.isPaid) {
                notificationHelper.cancelFeeNotification(challan.challanNo)
                alarmScheduler?.cancelAlarmsForFeeChallan(challan.challanNo)
            }
        }

        if (!prefs.isNotificationsEnabled()) return

        for (challan in challans) {
            if (challan.isPaid) continue
            when {
                challan.isDueToday(nowMillis) -> {
                    notificationHelper.showFeeChallanNotification(
                        challan = challan,
                        kind = FeeAlertKind.DUE_TODAY,
                        isUrgentAlarm = (phase == FeeRoutinePhase.EVENING),
                        nowMillis = nowMillis
                    )
                }
                challan.isDueTomorrow(nowMillis) -> {
                    if (prefs.isNextDayRoutineEnabled() &&
                        (phase == FeeRoutinePhase.MORNING || phase == FeeRoutinePhase.EVENING)
                    ) {
                        notificationHelper.showFeeChallanNotification(
                            challan = challan,
                            kind = FeeAlertKind.DUE_TOMORROW,
                            isUrgentAlarm = false,
                            nowMillis = nowMillis
                        )
                    }
                }
                challan.isOverdue(nowMillis) -> {
                    if (prefs.canShowOverdueFeeNotification(challan.challanNo, nowMillis)) {
                        notificationHelper.showFeeChallanNotification(
                            challan = challan,
                            kind = FeeAlertKind.OVERDUE,
                            isUrgentAlarm = false,
                            nowMillis = nowMillis
                        )
                        prefs.markOverdueFeeNotificationShown(challan.challanNo, nowMillis)
                    }
                }
            }
        }
    }
}

class AlarmBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "vulms:RoutineAlarmWakeLock"
        )
        wakeLock.acquire(15000L) // 15 seconds max

        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val prefs = PreferencesManager(context)
                val repository = VuLmsRepository(context)
                val notificationHelper = NotificationHelper(context)
                val alarmScheduler = AlarmScheduler(context)
                val now = System.currentTimeMillis()

                when (intent.action) {
                    ACTION_MORNING_ROUTINE -> {
                        Log.d(TAG, "Executing Morning Routine...")
                        try {
                            repository.syncActivities()
                        } catch (e: Exception) {
                            Log.w(TAG, "Morning sync error", e)
                        }

                        if (prefs.isNotificationsEnabled()) {
                            val available = db.activityDao().getAvailablePendingActivitiesSync(now)
                                .filter { it.supportsReminders() }
                            val todayDueCount = available.count { it.isDueToday(now) }
                            val tomorrowCount = if (prefs.isNextDayRoutineEnabled()) {
                                available.count { it.isDueTomorrow(now) }
                            } else 0

                            notificationHelper.showMorningBriefingNotification(
                                todayDueCount = todayDueCount,
                                totalAvailableCount = available.size,
                                tomorrowCount = tomorrowCount
                            )
                        }

                        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
                            challans = prefs.getChallans(),
                            phase = FeeRoutinePhase.MORNING,
                            prefs = prefs,
                            notificationHelper = notificationHelper,
                            alarmScheduler = alarmScheduler,
                            nowMillis = now
                        )

                        // Reschedule for next day
                        alarmScheduler.scheduleRoutines()
                    }

                    ACTION_MIDDAY_ROUTINE -> {
                        Log.d(TAG, "Executing Mid-Day Check Routine...")
                        try {
                            repository.syncActivities()
                        } catch (e: Exception) {
                            Log.w(TAG, "Midday sync error", e)
                        }

                        if (prefs.isNotificationsEnabled()) {
                            val available = db.activityDao().getAvailablePendingActivitiesSync(now)
                                .filter { it.supportsReminders() }
                            val todayDueCount = available.count { it.isDueToday(now) }

                            notificationHelper.showMiddayCheckNotification(
                                availableActivitiesCount = available.size,
                                todayDueCount = todayDueCount
                            )
                        }

                        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
                            challans = prefs.getChallans(),
                            phase = FeeRoutinePhase.MIDDAY,
                            prefs = prefs,
                            notificationHelper = notificationHelper,
                            alarmScheduler = alarmScheduler,
                            nowMillis = now
                        )

                        // Reschedule for next day
                        alarmScheduler.scheduleRoutines()
                    }

                    ACTION_EVENING_ROUTINE -> {
                        Log.d(TAG, "Executing Evening Last Reminder Routine...")
                        try {
                            repository.syncActivities()
                        } catch (e: Exception) {
                            Log.w(TAG, "Evening sync error", e)
                        }

                        if (prefs.isNotificationsEnabled()) {
                            val available = db.activityDao().getAvailablePendingActivitiesSync(now)
                                .filter { it.supportsReminders() }
                            val todayDueActivities = available.filter { it.isDueToday(now) }

                            for (activity in todayDueActivities) {
                                val remainingHours = (activity.endDate - now) / (3600 * 1000L)
                                notificationHelper.showDeadlineNotification(activity, remainingHours, isUrgent = true)
                            }
                        }

                        FeeReminderEvaluator.dispatchRoutineFeeAlerts(
                            challans = prefs.getChallans(),
                            phase = FeeRoutinePhase.EVENING,
                            prefs = prefs,
                            notificationHelper = notificationHelper,
                            alarmScheduler = alarmScheduler,
                            nowMillis = now
                        )

                        // Reschedule for next day
                        alarmScheduler.scheduleRoutines()
                    }

                    ACTION_FEE_ALARM -> {
                        val challanNo = intent.getStringExtra(EXTRA_CHALLAN_NO).orEmpty().trim()
                        if (challanNo.isEmpty() || !prefs.isNotificationsEnabled()) return@launch
                        try {
                            repository.syncActivities()
                        } catch (e: Exception) {
                            Log.w(TAG, "Fee alarm sync check failed; using cached challans", e)
                        }
                        val challan = prefs.getChallans().firstOrNull {
                            it.challanNo.equals(challanNo, ignoreCase = true)
                        } ?: return@launch

                        if (challan.isPaid) {
                            notificationHelper.cancelFeeNotification(challan.challanNo)
                            alarmScheduler.cancelAlarmsForFeeChallan(challan.challanNo)
                            return@launch
                        }

                        // Snoozed fee alarm fires urgently only if still due today (never loud-alarm overdue).
                        if (challan.isDueToday(now)) {
                            val isUrgent = intent.getBooleanExtra(EXTRA_IS_URGENT, true)
                            notificationHelper.showFeeChallanNotification(
                                challan = challan,
                                kind = FeeAlertKind.DUE_TODAY,
                                isUrgentAlarm = isUrgent,
                                nowMillis = now
                            )
                        }
                    }

                    ACTION_ACTIVITY_ALARM, null -> {
                        val activityId = intent.getStringExtra(EXTRA_ACTIVITY_ID) ?: return@launch
                        val isUrgent = intent.getBooleanExtra(EXTRA_IS_URGENT, false)
                        val activity = db.activityDao().getActivityById(activityId) ?: return@launch

                        if (!prefs.isNotificationsEnabled() ||
                            !activity.supportsReminders() ||
                            activity.isCompleted ||
                            activity.endDate <= now
                        ) {
                            return@launch
                        }

                        val remainingHours = (activity.endDate - now) / (3600 * 1000L)
                        notificationHelper.showDeadlineNotification(activity, remainingHours, isUrgent)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling alarm trigger", e)
            } finally {
                wakeLock.release()
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmBroadcastReceiver"
        const val ACTION_MORNING_ROUTINE = "com.example.vulms.ACTION_MORNING_ROUTINE"
        const val ACTION_MIDDAY_ROUTINE = "com.example.vulms.ACTION_MIDDAY_ROUTINE"
        const val ACTION_EVENING_ROUTINE = "com.example.vulms.ACTION_EVENING_ROUTINE"
        const val ACTION_ACTIVITY_ALARM = "com.example.vulms.ACTION_ACTIVITY_ALARM"
        const val ACTION_FEE_ALARM = "com.example.vulms.ACTION_FEE_ALARM"

        const val EXTRA_ACTIVITY_ID = "extra_activity_id"
        const val EXTRA_CHALLAN_NO = "extra_challan_no"
        const val EXTRA_IS_URGENT = "extra_is_urgent"
    }
}
