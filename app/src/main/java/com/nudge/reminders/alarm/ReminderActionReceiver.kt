package com.nudge.reminders.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nudge.reminders.AlarmAlertActivity
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.model.ProofType

class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID) ?: return
        val repo = ReminderRepository.getInstance(context)
        val reminder = repo.getById(reminderId) ?: return

        when (intent.action) {
            ACTION_DONE -> {
                if (reminder.proofType != ProofType.NONE) {
                    val alertIntent = Intent(context, AlarmAlertActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                    }
                    context.startActivity(alertIntent)
                } else {
                    val nextOccurrence = repo.markCompleted(reminderId)
                    AlarmScheduler.cancel(context, reminderId)
                    if (nextOccurrence != null) {
                        AlarmScheduler.schedule(context, nextOccurrence)
                    }
                }
            }
            ACTION_SNOOZE -> {
                AlarmScheduler.cancel(context, reminderId)
                val updated = repo.recordSnooze(reminderId, snoozeMinutes = 10L)
                if (updated != null) {
                    AlarmScheduler.schedule(context, updated)
                }
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.nudge.reminders.ACTION_DONE"
        const val ACTION_SNOOZE = "com.nudge.reminders.ACTION_SNOOZE"
    }
}
