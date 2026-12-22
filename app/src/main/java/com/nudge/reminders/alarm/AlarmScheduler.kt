package com.nudge.reminders.alarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.model.Reminder

object AlarmScheduler {

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_IS_FOLLOW_UP = "extra_is_follow_up"
    const val EXTRA_TEST_MODE = "extra_test_mode"
    const val EXTRA_SHOULD_RING = "extra_should_ring"
    const val EXTRA_FROM_AUDIBLE_NOTIFICATION = "extra_from_audible_notification"
    const val ACTION_REFILL_WINDOW = "com.nudge.reminders.REFILL_WINDOW"

    private const val TAG = "AlarmScheduler"
    private const val REFILL_REQUEST_CODE = -1001

    private val scheduleLock = Any()
    private val scheduledPrimaryTriggers = HashMap<String, Long>()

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
        synchronized(scheduleLock) {
            val now = System.currentTimeMillis()
            val repo = ReminderRepository.getInstance(context)
            val plan = AlarmSchedulePlanner.planFutureWindow(
                reminders = repo.getAll(),
                nowMillis = now,
                includeReminder = reminder
            )

            if (plan.deferredIds.isEmpty()) {
                val target = maxOf(reminder.triggerAtMillis, now + 1_000L)
                if (scheduleInternal(context, reminder.id, target, isFollowUp = false)) {
                    scheduledPrimaryTriggers[reminder.id] = target
                }
                if (hasPendingRefillAlarm(context)) {
                    // Promote any previously-deferred reminders if the list just shrank into the window.
                    plan.window.forEach { entry ->
                        if (entry.reminderId != reminder.id &&
                            scheduledPrimaryTriggers[entry.reminderId] != entry.triggerAtMillis
                        ) {
                            if (scheduleInternal(context, entry.reminderId, entry.triggerAtMillis, isFollowUp = false)) {
                                scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                            }
                        }
                    }
                    cancelRefillAlarm(context)
                }
                return
            }

            // More than MAX_SCHEDULED_PRIMARY_ALARMS active future reminders: maintain rolling horizon.
            val hadWarmCache = scheduledPrimaryTriggers.isNotEmpty()
            val deferredSet = plan.deferredIds.toHashSet()
            val toEvict = mutableSetOf<String>()
            scheduledPrimaryTriggers.keys.forEach { id ->
                if (id in deferredSet) toEvict.add(id)
            }
            // Also evict the first deferred item even across process restarts (slot 400 -> 401).
            plan.deferredIds.firstOrNull()?.let { toEvict.add(it) }
            if (reminder.id in deferredSet) {
                toEvict.add(reminder.id)
            }
            toEvict.forEach { id ->
                cancelPrimaryAndFollowUpLocked(context, id)
            }

            val targetEntry = plan.window.firstOrNull { it.reminderId == reminder.id }
            if (targetEntry != null) {
                if (scheduleInternal(context, targetEntry.reminderId, targetEntry.triggerAtMillis, isFollowUp = false)) {
                    scheduledPrimaryTriggers[targetEntry.reminderId] = targetEntry.triggerAtMillis
                }
            } else {
                // This reminder moved outside the active window; promote the boundary entry into the freed slot.
                val boundaryEntry = plan.window.lastOrNull()
                if (boundaryEntry != null &&
                    scheduledPrimaryTriggers[boundaryEntry.reminderId] != boundaryEntry.triggerAtMillis
                ) {
                    if (scheduleInternal(context, boundaryEntry.reminderId, boundaryEntry.triggerAtMillis, isFollowUp = false)) {
                        scheduledPrimaryTriggers[boundaryEntry.reminderId] = boundaryEntry.triggerAtMillis
                    }
                }
            }

            if (hadWarmCache) {
                plan.window.forEach { entry ->
                    if (entry.reminderId != reminder.id &&
                        scheduledPrimaryTriggers[entry.reminderId] != entry.triggerAtMillis
                    ) {
                        if (scheduleInternal(context, entry.reminderId, entry.triggerAtMillis, isFollowUp = false)) {
                            scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                        }
                    }
                }
            }

            updateRefillAlarm(context, plan.refillTriggerAtMillis)
        }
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
        val followUpIntent = buildPendingIntent(context, reminderId, isFollowUp = true, noCreate = true) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(followUpIntent)
        followUpIntent.cancel()
    }

    private fun cancelPrimaryLocked(context: Context, reminderId: String) {
        scheduledPrimaryTriggers.remove(reminderId)
        val primaryIntent = buildPendingIntent(context, reminderId, isFollowUp = false, noCreate = true) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(primaryIntent)
        primaryIntent.cancel()
    }

    private fun cancelPrimaryAndFollowUpLocked(context: Context, reminderId: String) {
        cancelPrimaryLocked(context, reminderId)
        cancelFollowUp(context, reminderId)
    }

    private fun cancelAlarmsAndNotificationLocked(context: Context, reminderId: String) {
        cancelPrimaryAndFollowUpLocked(context, reminderId)
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NotificationChannels.notificationIdFor(reminderId))
    }

    fun cancel(context: Context, reminderId: String) {
        synchronized(scheduleLock) {
            cancelAlarmsAndNotificationLocked(context, reminderId)
            replenishFutureWindowLocked(context, excludeReminderId = reminderId)
        }
    }

    fun onAlarmFired(context: Context, reminderId: String, isFollowUp: Boolean) {
        if (isFollowUp) return
        synchronized(scheduleLock) {
            scheduledPrimaryTriggers.remove(reminderId)
            replenishFutureWindowLocked(context, excludeReminderId = reminderId)
        }
    }

    fun refillFutureWindow(context: Context) {
        synchronized(scheduleLock) {
            val now = System.currentTimeMillis()
            val repo = ReminderRepository.getInstance(context)
            val plan = AlarmSchedulePlanner.planFutureWindow(
                reminders = repo.getAll(),
                nowMillis = now
            )

            // Free any deferred slots first before scheduling newly promoted entries.
            plan.deferredIds.forEach { id ->
                cancelPrimaryAndFollowUpLocked(context, id)
            }

            plan.window.forEach { entry ->
                if (scheduledPrimaryTriggers[entry.reminderId] != entry.triggerAtMillis) {
                    if (scheduleInternal(context, entry.reminderId, entry.triggerAtMillis, isFollowUp = false)) {
                        scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                    }
                }
            }

            updateRefillAlarm(context, plan.refillTriggerAtMillis)
        }
    }

    fun rescheduleAll(context: Context) {
        synchronized(scheduleLock) {
            val repo = ReminderRepository.getInstance(context)
            val settings = SettingsRepository.getInstance(context).current()
            val now = System.currentTimeMillis()
            val plan = AlarmSchedulePlanner.planRescheduleAll(
                reminders = repo.getAll(),
                nowMillis = now,
                calmFollowUpMinutes = settings.calmFollowUpMinutes
            )

            // Cancel completed, stale, and deferred alarms FIRST to free AlarmManager slots
            // before registering the rolling window.
            plan.toCancelFully.forEach { id ->
                cancelAlarmsAndNotificationLocked(context, id)
            }
            plan.toCancelAlarmsOnly.forEach { id ->
                cancelPrimaryAndFollowUpLocked(context, id)
            }
            scheduledPrimaryTriggers.clear()

            plan.toSchedule.forEach { entry ->
                if (entry.isFollowUp) {
                    cancelPrimaryLocked(context, entry.reminderId)
                } else {
                    cancelFollowUp(context, entry.reminderId)
                }
                val scheduled = scheduleInternal(
                    context = context,
                    reminderId = entry.reminderId,
                    triggerAtMillis = entry.triggerAtMillis,
                    isFollowUp = entry.isFollowUp
                )
                if (scheduled && !entry.isFollowUp) {
                    scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                }
            }

            updateRefillAlarm(context, plan.refillTriggerAtMillis)
        }
    }

    private fun replenishFutureWindowLocked(context: Context, excludeReminderId: String? = null) {
        val repo = ReminderRepository.getInstance(context)
        val now = System.currentTimeMillis()
        val all = repo.getAll()
        val activeFutureCount = all.count { r ->
            !r.isCompleted && r.id != excludeReminderId && r.triggerAtMillis >= now
        }
        val refillPending = hasPendingRefillAlarm(context)
        if (activeFutureCount < AlarmSchedulePlanner.MAX_SCHEDULED_PRIMARY_ALARMS && !refillPending) {
            return
        }

        val plan = AlarmSchedulePlanner.planFutureWindow(
            reminders = all,
            nowMillis = now,
            excludeReminderId = excludeReminderId
        )

        if (scheduledPrimaryTriggers.isEmpty()) {
            // Cold start after process kill while rolling horizon was active: ensure the full window is populated.
            plan.window.forEach { entry ->
                if (scheduleInternal(context, entry.reminderId, entry.triggerAtMillis, isFollowUp = false)) {
                    scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                }
            }
        } else {
            plan.window.forEach { entry ->
                if (scheduledPrimaryTriggers[entry.reminderId] != entry.triggerAtMillis) {
                    if (scheduleInternal(context, entry.reminderId, entry.triggerAtMillis, isFollowUp = false)) {
                        scheduledPrimaryTriggers[entry.reminderId] = entry.triggerAtMillis
                    }
                }
            }
        }

        updateRefillAlarm(context, plan.refillTriggerAtMillis)
    }

    private fun updateRefillAlarm(context: Context, refillTriggerAtMillis: Long?) {
        if (refillTriggerAtMillis == null) {
            cancelRefillAlarm(context)
        } else {
            val refillIntent = buildRefillPendingIntent(context)
            schedulePendingIntent(
                context = context,
                triggerAtMillis = refillTriggerAtMillis,
                pendingIntent = refillIntent,
                label = "refill-window"
            )
        }
    }

    private fun cancelRefillAlarm(context: Context) {
        val existing = buildRefillPendingIntent(context, noCreate = true) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(existing)
        existing.cancel()
    }

    private fun hasPendingRefillAlarm(context: Context): Boolean {
        return buildRefillPendingIntent(context, noCreate = true) != null
    }

    private fun buildRefillPendingIntent(context: Context, noCreate: Boolean = false): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_REFILL_WINDOW
        }
        val flags = if (noCreate) {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, REFILL_REQUEST_CODE, intent, flags)
    }

    private fun scheduleInternal(
        context: Context,
        reminderId: String,
        triggerAtMillis: Long,
        isFollowUp: Boolean
    ): Boolean {
        val pendingIntent = buildPendingIntent(context, reminderId, isFollowUp)
        val label = if (isFollowUp) "follow-up:$reminderId" else "primary:$reminderId"
        return schedulePendingIntent(context, triggerAtMillis, pendingIntent, label)
    }

    private fun schedulePendingIntent(
        context: Context,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent?,
        label: String
    ): Boolean {
        if (pendingIntent == null) return false
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        return try {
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
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "AlarmManager concurrent alarm limit reached while scheduling $label", e)
            false
        }
    }

    private fun buildPendingIntent(
        context: Context,
        reminderId: String,
        isFollowUp: Boolean,
        noCreate: Boolean = false
    ): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = if (isFollowUp) "com.nudge.reminders.FOLLOW_UP" else "com.nudge.reminders.ALARM"
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_IS_FOLLOW_UP, isFollowUp)
        }
        val requestCode = (reminderId.hashCode() and 0x3FFFFFFF) * 2 + if (isFollowUp) 1 else 0
        val flags = if (noCreate) {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            flags
        )
    }
}
