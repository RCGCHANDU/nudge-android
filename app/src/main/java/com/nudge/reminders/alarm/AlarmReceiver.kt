package com.nudge.reminders.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.nudge.reminders.AlarmAlertActivity
import com.nudge.reminders.MainActivity
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.ProofType

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID) ?: return
        val isFollowUp = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_FOLLOW_UP, false)

        NotificationChannels.ensureCreated(context)
        val repo = ReminderRepository.getInstance(context)
        val existing = repo.getById(reminderId) ?: return
        if (existing.isCompleted) return

        val effectiveStage = if (isFollowUp) {
            EscalationEngine.nextStage(existing.escalationStage)
        } else {
            maxOf(
                existing.escalationStage,
                EscalationEngine.initialStage(existing.urgency, existing.proofType)
            )
        }
        val reminder = repo.setEscalationStage(reminderId, effectiveStage) ?: existing

        val useFullScreen = EscalationEngine.shouldLaunchFullScreen(
            stage = reminder.escalationStage,
            urgency = reminder.urgency,
            proofType = reminder.proofType
        )

        val channelId = when {
            useFullScreen -> NotificationChannels.CHANNEL_URGENT
            reminder.escalationStage >= EscalationEngine.STAGE_FOLLOW_UP -> NotificationChannels.CHANNEL_FOLLOWUP
            else -> NotificationChannels.CHANNEL_CALM
        }

        val notificationId = NotificationChannels.notificationIdFor(reminder.id)

        val alertIntent = Intent(context, AlarmAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val alertPendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 10,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_DONE
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val donePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 20,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_SNOOZE
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 30,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val breakdownIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BREAKDOWN_ID, reminder.id)
        }
        val breakdownPendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 40,
            breakdownIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = buildString {
            when {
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

        val doneLabel = if (reminder.proofType != ProofType.NONE) "Prove & done" else "Done"

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(reminder.title)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(alertPendingIntent)
            .setAutoCancel(reminder.proofType == ProofType.NONE)
            .setOngoing(useFullScreen)
            .setCategory(if (useFullScreen) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(
                if (useFullScreen) NotificationCompat.PRIORITY_MAX
                else if (reminder.escalationStage >= 1) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, doneLabel, donePendingIntent)
            .addAction(0, "Snooze 10m", snoozePendingIntent)

        if (reminder.escalationStage >= EscalationEngine.STAGE_FOLLOW_UP || reminder.snoozeCount >= 1) {
            builder.addAction(0, "Break it down", breakdownPendingIntent)
        }

        if (useFullScreen) {
            builder.setFullScreenIntent(alertPendingIntent, true)
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted yet.
        }

        // Schedule next escalation step if enabled and not yet at max stage.
        if (reminder.escalationEnabled) {
            val nextDelay = EscalationEngine.nextFollowUpDelayMinutes(
                stage = reminder.escalationStage,
                urgency = reminder.urgency
            )
            if (nextDelay != null) {
                AlarmScheduler.scheduleFollowUp(context, reminder, nextDelay)
            }
        }
    }
}
