package com.nudge.reminders.alarm

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.nudge.reminders.AlarmAlertActivity
import com.nudge.reminders.MainActivity
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.NudgeSettings
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.UrgencyLevel
import com.nudge.reminders.widget.NudgeWidgetProvider
import java.time.ZonedDateTime

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlarmScheduler.ACTION_REFILL_WINDOW) {
            AlarmScheduler.refillFutureWindow(context)
            return
        }

        val reminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID) ?: return
        val isFollowUp = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_FOLLOW_UP, false)

        try {
            NotificationChannels.ensureCreated(context)
            val repo = ReminderRepository.getInstance(context)
            val existing = repo.getById(reminderId) ?: return
            if (existing.isCompleted) return
            if (isFollowUp && !existing.escalationEnabled) return

            val settings = SettingsRepository.getInstance(context).current()
            val now = ZonedDateTime.now()
            val inQuietHours = EscalationEngine.isInQuietHours(now, settings)

            val reminder = repo.update(reminderId) { current ->
                if (current.isCompleted || (isFollowUp && !current.escalationEnabled)) {
                    return@update current
                }
                val suppress = inQuietHours && current.urgency != UrgencyLevel.URGENT
                val effectiveStage = if (isFollowUp) {
                    if (suppress) current.escalationStage
                    else EscalationEngine.nextStage(current.escalationStage)
                } else {
                    maxOf(
                        current.escalationStage,
                        EscalationEngine.initialStage(current.urgency, current.proofType)
                    )
                }
                current.copy(
                    escalationStage = effectiveStage,
                    followUpCount = if (isFollowUp) current.followUpCount else 0
                )
            } ?: return

            if (reminder.isCompleted) return
            if (isFollowUp && !reminder.escalationEnabled) return

            val suppressForQuietHours = inQuietHours && reminder.urgency != UrgencyLevel.URGENT

            val useFullScreen = if (suppressForQuietHours) {
                false
            } else {
                EscalationEngine.shouldLaunchFullScreen(
                    stage = reminder.escalationStage,
                    urgency = reminder.urgency,
                    proofType = reminder.proofType
                )
            }
            val canFullScreen = AlarmScheduler.canUseFullScreenIntent(context)
            val isUnlockedAndInteractive = isDeviceUnlockedAndInteractive(context)

            val channelId = NotificationChannels.selectChannelId(
                suppressForQuietHours = suppressForQuietHours,
                useFullScreen = useFullScreen,
                canUseFullScreenIntent = canFullScreen,
                isDeviceUnlockedAndInteractive = isUnlockedAndInteractive,
                escalationStage = reminder.escalationStage
            )

            val notificationId = NotificationChannels.notificationIdFor(reminder.id)
            val notification = buildReminderNotification(
                context = context,
                reminder = reminder,
                settings = settings,
                channelId = channelId,
                useFullScreen = useFullScreen,
                suppressForQuietHours = suppressForQuietHours,
                fromAudibleNotification = channelId == NotificationChannels.CHANNEL_URGENT_FALLBACK,
                silentReplacement = false
            )

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                manager.notify(notificationId, notification)
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS not granted yet.
            }

            // Schedule next escalation step if enabled and not yet capped.
            if (reminder.escalationEnabled) {
                val nextDelay = EscalationEngine.nextFollowUpDelayMinutes(
                    stage = reminder.escalationStage,
                    urgency = reminder.urgency,
                    followUpCount = reminder.followUpCount,
                    calmFollowUpMinutes = settings.calmFollowUpMinutes
                )
                if (suppressForQuietHours) {
                    if (nextDelay != null || isFollowUp) {
                        val latest = repo.getById(reminder.id)
                        if (latest != null && !latest.isCompleted && latest.escalationEnabled) {
                            val morningMillis = EscalationEngine.nextQuietHoursEndMillis(now, settings)
                            AlarmScheduler.scheduleFollowUpAt(context, latest, morningMillis)
                        }
                    }
                } else if (nextDelay != null) {
                    val updated = repo.update(reminder.id) { current ->
                        if (current.isCompleted || !current.escalationEnabled) {
                            current
                        } else {
                            current.copy(followUpCount = current.followUpCount + 1)
                        }
                    }
                    if (updated != null && !updated.isCompleted && updated.escalationEnabled) {
                        AlarmScheduler.scheduleFollowUp(context, updated, nextDelay)
                    }
                } else if (isFollowUp) {
                    // Mark the follow-up chain exhausted so reboot recovery won't re-fire it.
                    repo.update(reminder.id) { current ->
                        if (current.isCompleted) current
                        else current.copy(followUpCount = current.followUpCount + 1)
                    }
                }
            }

            NudgeWidgetProvider.requestUpdate(context)
        } finally {
            AlarmScheduler.onAlarmFired(context, reminderId, isFollowUp)
        }
    }

    private fun isDeviceUnlockedAndInteractive(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = powerManager?.isInteractive == true
        val isLocked = keyguardManager?.isKeyguardLocked == true
        return isInteractive && !isLocked
    }

    companion object {

        /**
         * Replaces an audible urgent heads-up notification with a silent ongoing notification
         * on [NotificationChannels.CHANNEL_URGENT] once [AlarmAlertActivity] takes over audio,
         * preventing double sound playback while keeping the ongoing notification intact.
         */
        fun postSilentOngoingReplacement(
            context: Context,
            reminder: Reminder,
            settings: NudgeSettings
        ) {
            NotificationChannels.ensureCreated(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notificationId = NotificationChannels.notificationIdFor(reminder.id)
            // Cancel first so Android's RingtonePlayer immediately stops any in-flight HUN audio/vibration.
            manager.cancel(notificationId)
            val notification = buildReminderNotification(
                context = context,
                reminder = reminder,
                settings = settings,
                channelId = NotificationChannels.CHANNEL_URGENT,
                useFullScreen = true,
                suppressForQuietHours = false,
                fromAudibleNotification = false,
                silentReplacement = true
            )
            try {
                manager.notify(notificationId, notification)
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS not granted.
            }
        }

        private fun buildReminderNotification(
            context: Context,
            reminder: Reminder,
            settings: NudgeSettings,
            channelId: String,
            useFullScreen: Boolean,
            suppressForQuietHours: Boolean,
            fromAudibleNotification: Boolean,
            silentReplacement: Boolean
        ): Notification {
            val baseRequestCode = (reminder.id.hashCode() and 0x0FFFFFFF) * 8

            val alertIntent = Intent(context, AlarmAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                putExtra(AlarmScheduler.EXTRA_SHOULD_RING, useFullScreen)
                putExtra(AlarmScheduler.EXTRA_TEST_MODE, false)
                putExtra(AlarmScheduler.EXTRA_FROM_AUDIBLE_NOTIFICATION, fromAudibleNotification)
            }
            val alertPendingIntent = PendingIntent.getActivity(
                context,
                baseRequestCode + 1,
                alertIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val quietContentIntent = Intent(context, AlarmAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                putExtra(AlarmScheduler.EXTRA_SHOULD_RING, false)
                putExtra(AlarmScheduler.EXTRA_TEST_MODE, false)
                putExtra(AlarmScheduler.EXTRA_FROM_AUDIBLE_NOTIFICATION, false)
            }
            val quietContentPendingIntent = PendingIntent.getActivity(
                context,
                baseRequestCode + 2,
                quietContentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val donePendingIntent = if (reminder.proofType != ProofType.NONE) {
                // Launch AlarmAlertActivity directly to avoid Android 12+ notification trampoline blocks.
                alertPendingIntent
            } else {
                val doneIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                    action = ReminderActionReceiver.ACTION_DONE
                    putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                }
                PendingIntent.getBroadcast(
                    context,
                    baseRequestCode + 3,
                    doneIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_SNOOZE
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val snoozePendingIntent = PendingIntent.getBroadcast(
                context,
                baseRequestCode + 4,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val breakdownIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_BREAKDOWN_ID, reminder.id)
            }
            val breakdownPendingIntent = PendingIntent.getActivity(
                context,
                baseRequestCode + 5,
                breakdownIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val bodyText = buildString {
                when {
                    suppressForQuietHours ->
                        if (reminder.escalationEnabled) {
                            append("Quiet hours active — will follow up in the morning")
                        } else {
                            append("Quiet hours active — whenever you're ready")
                        }
                    useFullScreen && reminder.proofType != ProofType.NONE ->
                        append("Needs ${reminder.proofType.label.lowercase()} proof to dismiss")
                    useFullScreen ->
                        append("Urgent reminder — tap to handle now")
                    reminder.escalationStage >= EscalationEngine.STAGE_FOLLOW_UP ->
                        append("Gentle follow-up — want to break this into tiny steps?")
                    else ->
                        append("Whenever you're ready")
                }
                if (reminder.snoozeCount > 0) {
                    append(" · Snoozed ${reminder.snoozeCount}×")
                }
            }
            val bigText = if (reminder.note.isNotBlank()) {
                "$bodyText\n${reminder.note.trim()}"
            } else {
                bodyText
            }

            val doneLabel = if (reminder.proofType != ProofType.NONE) "Prove & done" else "Done"
            val snoozeMinutes = settings.defaultSnoozeMinutes.coerceAtLeast(1)
            val snoozeLabel = "Snooze ${snoozeMinutes}m"
            val contentPendingIntent = if (useFullScreen) alertPendingIntent else quietContentPendingIntent

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(reminder.title)
                .setContentText(bodyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
                .setContentIntent(contentPendingIntent)
                .setAutoCancel(reminder.proofType == ProofType.NONE && !useFullScreen)
                .setOngoing(useFullScreen)
                .setCategory(if (useFullScreen) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                .setPriority(
                    when {
                        suppressForQuietHours -> NotificationCompat.PRIORITY_LOW
                        useFullScreen -> NotificationCompat.PRIORITY_MAX
                        reminder.escalationStage >= 1 -> NotificationCompat.PRIORITY_HIGH
                        else -> NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(0, doneLabel, donePendingIntent)
                .addAction(0, snoozeLabel, snoozePendingIntent)

            if (suppressForQuietHours || silentReplacement) {
                builder.setSilent(true)
            }
            if (silentReplacement) {
                builder.setOnlyAlertOnce(true)
            }

            if (reminder.escalationStage >= EscalationEngine.STAGE_FOLLOW_UP || reminder.snoozeCount >= 1) {
                builder.addAction(0, "Break it down", breakdownPendingIntent)
            }

            if (useFullScreen && !silentReplacement) {
                builder.setFullScreenIntent(alertPendingIntent, true)
            }

            return builder.build()
        }
    }
}
