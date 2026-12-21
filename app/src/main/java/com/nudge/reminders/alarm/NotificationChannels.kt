package com.nudge.reminders.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object NotificationChannels {
    const val CHANNEL_CALM = "nudge_calm"
    const val CHANNEL_FOLLOWUP = "nudge_followup"
    const val CHANNEL_URGENT = "nudge_urgent"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val calmChannel = NotificationChannel(
            CHANNEL_CALM,
            "Calm nudges",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Quiet, gentle reminders for everyday tasks"
            enableVibration(false)
        }

        val followUpChannel = NotificationChannel(
            CHANNEL_FOLLOWUP,
            "Follow-ups",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Firmer check-ins when a reminder needs attention or a breakdown"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 180, 120, 180)
        }

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val urgentChannel = NotificationChannel(
            CHANNEL_URGENT,
            "Urgent alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen alerts for urgent items or proof challenges"
            setSound(alarmSound, alarmAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 200, 350, 200, 350)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }

        manager.createNotificationChannel(calmChannel)
        manager.createNotificationChannel(followUpChannel)
        manager.createNotificationChannel(urgentChannel)
    }

    fun notificationIdFor(reminderId: String): Int {
        return reminderId.hashCode() and 0x7FFFFFFF
    }
}
