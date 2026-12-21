package com.nudge.reminders.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.UrgencyLevel

object AlarmScheduler {

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_IS_FOLLOW_UP = "extra_is_follow_up"
    const val EXTRA_TEST_MODE = "extra_test_mode"
    const val EXTRA_SHOULD_RING = "extra_should_ring"

    private const val STALE_OVERDUE_WINDOW_MS = 24L * 60L * 60L * 1000L
    private const val INITIAL_OVERDUE_DELAY_MS = 5_000L
    private const val OVERDUE_STAGGER_STEP_MS = 15_000L

    fun canScheduleExact(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.canUseFullScreenIntent()
        } else {
            true
        }
    }

    fun schedule(context: Context, reminder: Reminder) {
        if (reminder.isCompleted) {
            cancel(context, reminder.id)
            return
        }
        val triggerAt = maxOf(reminder.triggerAtMillis, System.currentTimeMillis() + 1_000L)
        scheduleInternal(context, reminder.id, triggerAt, isFollowUp = false)
    }

    fun scheduleFollowUp(context: Context, reminder: Reminder, delayMinutes: Long) {
        if (reminder.isCompleted) return
        val triggerAt = System.currentTimeMillis() + delayMinutes * 60_000L
        scheduleInternal(context, reminder.id, triggerAt, isFollowUp = true)
    }

    fun scheduleFollowUpAt(context: Context, reminder: Reminder, triggerAtMillis: Long) {
        if (reminder.isCompleted) return
        val target = maxOf(triggerAtMillis, System.currentTimeMillis() + 1_000L)
        scheduleInternal(context, reminder.id, target, isFollowUp = true)
    }

    fun cancelFollowUp(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val followUpIntent = buildPendingIntent(context, reminderId, isFollowUp = true)
        alarmManager.cancel(followUpIntent)
        followUpIntent.cancel()
    }

    private fun cancelPrimary(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val primaryIntent = buildPendingIntent(context, reminderId, isFollowUp = false)
        alarmManager.cancel(primaryIntent)
        primaryIntent.cancel()
    }

    fun cancel(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val primaryIntent = buildPendingIntent(context, reminderId, isFollowUp = false)
        val followUpIntent = buildPendingIntent(context, reminderId, isFollowUp = true)
        alarmManager.cancel(primaryIntent)
        alarmManager.cancel(followUpIntent)
        primaryIntent.cancel()
        followUpIntent.cancel()

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NotificationChannels.notificationIdFor(reminderId))
    }

    fun rescheduleAll(context: Context) {
        val repo = ReminderRepository.getInstance(context)
        val settings = SettingsRepository.getInstance(context).current()
        val now = System.currentTimeMillis()
        var overdueIndex = 0

        repo.getAll().forEach { reminder ->
            if (reminder.isCompleted) {
                cancel(context, reminder.id)
                return@forEach
            }

            if (reminder.triggerAtMillis >= now) {
                cancelFollowUp(context, reminder.id)
                val target = maxOf(reminder.triggerAtMillis, now + 1_000L)
                scheduleInternal(context, reminder.id, target, isFollowUp = false)
            } else {
                val overdueMs = now - reminder.triggerAtMillis
                val isRecent = overdueMs <= STALE_OVERDUE_WINDOW_MS
                val isUrgent = reminder.urgency == UrgencyLevel.URGENT
                if (!isRecent && !isUrgent) {
                    cancelPrimary(context, reminder.id)
                    cancelFollowUp(context, reminder.id)
                    return@forEach
                }

                val isFollowUp = reminder.followUpCount > 0
                if (isFollowUp) {
                    if (!reminder.escalationEnabled) {
                        cancelPrimary(context, reminder.id)
                        cancelFollowUp(context, reminder.id)
                        return@forEach
                    }
                    val priorDelay = EscalationEngine.nextFollowUpDelayMinutes(
                        stage = reminder.escalationStage,
                        urgency = reminder.urgency,
                        followUpCount = (reminder.followUpCount - 1).coerceAtLeast(0),
                        calmFollowUpMinutes = settings.calmFollowUpMinutes
                    )
                    if (priorDelay == null) {
                        cancelPrimary(context, reminder.id)
                        cancelFollowUp(context, reminder.id)
                        return@forEach
                    }
                    cancelPrimary(context, reminder.id)
                } else {
                    cancelFollowUp(context, reminder.id)
                }

                val target = now + INITIAL_OVERDUE_DELAY_MS + overdueIndex * OVERDUE_STAGGER_STEP_MS
                overdueIndex += 1
                scheduleInternal(context, reminder.id, target, isFollowUp = isFollowUp)
            }
        }
    }

    private fun scheduleInternal(
        context: Context,
        reminderId: String,
        triggerAtMillis: Long,
        isFollowUp: Boolean
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, reminderId, isFollowUp)

        try {
            if (canScheduleExact(context)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    private fun buildPendingIntent(
        context: Context,
        reminderId: String,
        isFollowUp: Boolean
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = if (isFollowUp) "com.nudge.reminders.FOLLOW_UP" else "com.nudge.reminders.ALARM"
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_IS_FOLLOW_UP, isFollowUp)
        }
        val requestCode = (reminderId.hashCode() and 0x3FFFFFFF) * 2 + if (isFollowUp) 1 else 0
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
