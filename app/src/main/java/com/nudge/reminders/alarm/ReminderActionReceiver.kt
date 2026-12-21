package com.nudge.reminders.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.widget.NudgeWidgetProvider

class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID) ?: return
        val repo = ReminderRepository.getInstance(context)
        val reminder = repo.getById(reminderId) ?: return
        if (reminder.isCompleted) {
            AlarmScheduler.cancel(context, reminderId)
            NudgeWidgetProvider.requestUpdate(context)
            return
        }

        when (intent.action) {
            ACTION_DONE -> {
                if (reminder.proofType != ProofType.NONE) {
                    // Proof reminders launch AlarmAlertActivity directly from the notification
                    // action via PendingIntent.getActivity (no broadcast trampoline).
                    return
                }
                val nextOccurrence = repo.markCompleted(reminderId)
                AlarmScheduler.cancel(context, reminderId)
                if (nextOccurrence != null) {
                    AlarmScheduler.schedule(context, nextOccurrence)
                }
                NudgeWidgetProvider.requestUpdate(context)
            }
            ACTION_SNOOZE -> {
                AlarmScheduler.cancel(context, reminderId)
                val snoozeMinutes = SettingsRepository.getInstance(context)
                    .current()
                    .defaultSnoozeMinutes
                    .coerceAtLeast(1)
                    .toLong()
                val updated = repo.recordSnooze(reminderId, snoozeMinutes)
                if (updated != null) {
                    AlarmScheduler.schedule(context, updated)
                }
                NudgeWidgetProvider.requestUpdate(context)
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.nudge.reminders.ACTION_DONE"
        const val ACTION_SNOOZE = "com.nudge.reminders.ACTION_SNOOZE"
    }
}
