package com.nudge.reminders.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import com.nudge.reminders.domain.EscalationEngine

object NotificationChannels {
    const val CHANNEL_CALM = "nudge_calm"
    const val CHANNEL_FOLLOWUP = "nudge_followup"
    const val CHANNEL_URGENT = "nudge_urgent_v3"
    const val CHANNEL_URGENT_FALLBACK = "nudge_urgent_fallback_v2"

    private const val LEGACY_CHANNEL_URGENT_V1 = "nudge_urgent"
    private const val LEGACY_CHANNEL_URGENT_V2 = "nudge_urgent_v2"
    private const val LEGACY_CHANNEL_URGENT_FALLBACK_V1 = "nudge_urgent_fallback"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Delete superseded urgent channels so existing installs receive the updated
        // sound, vibration, and DND-bypass channel attributes.
        manager.deleteNotificationChannel(LEGACY_CHANNEL_URGENT_V1)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_URGENT_V2)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_URGENT_FALLBACK_V1)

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

        // Silent channel for full-screen alerts (screen locked or off): AlarmAlertActivity owns
        // ramping audio + vibration so there is never overlapping audio and Mute stops 100% of playback.
        val urgentChannel = NotificationChannel(
            CHANNEL_URGENT,
            "Urgent alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen alerts for urgent items or proof challenges"
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Audible + vibrating alarm-usage channel used when the device is unlocked & interactive
        // (Heads-Up Notification path) or when USE_FULL_SCREEN_INTENT is denied.
        val urgentFallbackChannel = NotificationChannel(
            CHANNEL_URGENT_FALLBACK,
            "Urgent alerts (heads-up & fallback)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Audible urgent notifications when screen is unlocked or full-screen alerts are turned off"
            setSound(alarmSound, alarmAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 200, 350, 200, 350)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(calmChannel)
        manager.createNotificationChannel(followUpChannel)
        manager.createNotificationChannel(urgentChannel)
        manager.createNotificationChannel(urgentFallbackChannel)
    }

    /**
     * Pure-Kotlin channel selection rule:
     * - Quiet hours (non-urgent): calm channel (posted silently).
     * - Urgent / full-screen when locked or screen off AND FSI allowed: silent [CHANNEL_URGENT]
     *   because Android auto-launches AlarmAlertActivity which plays ramping alarm audio.
     * - Urgent / full-screen when unlocked & interactive (HUN path) OR FSI denied:
     *   audible + vibrating [CHANNEL_URGENT_FALLBACK] so the heads-up notification rings & vibrates.
     * - Follow-up stage: [CHANNEL_FOLLOWUP].
     * - Otherwise: [CHANNEL_CALM].
     */
    fun selectChannelId(
        suppressForQuietHours: Boolean,
        useFullScreen: Boolean,
        canUseFullScreenIntent: Boolean,
        isDeviceUnlockedAndInteractive: Boolean,
        escalationStage: Int
    ): String = when {
        suppressForQuietHours -> CHANNEL_CALM
        useFullScreen && canUseFullScreenIntent && !isDeviceUnlockedAndInteractive -> CHANNEL_URGENT
        useFullScreen -> CHANNEL_URGENT_FALLBACK
        escalationStage >= EscalationEngine.STAGE_FOLLOW_UP -> CHANNEL_FOLLOWUP
        else -> CHANNEL_CALM
    }

    fun notificationIdFor(reminderId: String): Int {
        return reminderId.hashCode() and 0x7FFFFFFF
    }
}
