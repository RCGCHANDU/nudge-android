package com.nudge.reminders.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.model.Reminder

object AlarmScheduler {

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_IS_FOLLOW_UP = "extra_is_follow_up"

    fun canScheduleExact(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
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

    fun cancel(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildPendingIntent(context, reminderId, isFollowUp = false))
        alarmManager.cancel(buildPendingIntent(context, reminderId, isFollowUp = true))

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NotificationChannels.notificationIdFor(reminderId))
    }

    fun rescheduleAll(context: Context) {
        val repo = ReminderRepository.getInstance(context)
        val now = System.currentTimeMillis()
        repo.getAll()
            .filter { !it.isCompleted }
            .forEach { reminder ->
                val target = if (reminder.triggerAtMillis < now) now + 5_000L else reminder.triggerAtMillis
                scheduleInternal(context, reminder.id, target, isFollowUp = false)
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
        val requestCode = (reminderId.hashCode() and 0x3FFFFFFF) + if (isFollowUp) 1 else 0
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
