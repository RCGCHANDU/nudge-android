package com.nudge.reminders.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object NotificationChannels {
    const val CHANNEL_CALM = "nudge_calm"
    const val CHANNEL_FOLLOWUP = "nudge_followup"
    const val CHANNEL_URGENT = "nudge_urgent_v2"
    const val CHANNEL_URGENT_FALLBACK = "nudge_urgent_fallback"
    private const val LEGACY_CHANNEL_URGENT = "nudge_urgent"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Remove the old noisy urgent channel so full-screen alerts never play double audio.
        manager.deleteNotificationChannel(LEGACY_CHANNEL_URGENT)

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

        // Silent channel for full-screen alerts: AlarmAlertActivity owns ramping audio + vibration
        // so there is never overlapping audio and Mute stops 100% of alarm playback.
        val urgentChannel = NotificationChannel(
            CHANNEL_URGENT,
            "Urgent alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen alerts for urgent items or proof challenges"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Audible fallback used only when Android blocks full-screen intents (API 34+ permission off).
        val urgentFallbackChannel = NotificationChannel(
            CHANNEL_URGENT_FALLBACK,
            "Urgent alerts (notification fallback)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Audible urgent notifications when full-screen alerts are turned off"
            setSound(alarmSound, alarmAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 200, 350, 200, 350)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(calmChannel)
        manager.createNotificationChannel(followUpChannel)
        manager.createNotificationChannel(urgentChannel)
        manager.createNotificationChannel(urgentFallbackChannel)
    }

    fun notificationIdFor(reminderId: String): Int {
        return reminderId.hashCode() and 0x7FFFFFFF
    }
}
