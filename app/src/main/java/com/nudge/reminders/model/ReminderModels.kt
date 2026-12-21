package com.nudge.reminders.model

import java.time.LocalTime

enum class UrgencyLevel(val label: String) {
    CALM("Calm"),
    URGENT("Urgent")
}

enum class ProofType(val label: String) {
    NONE("No proof"),
    PHOTO("Photo"),
    STEPS("Steps"),
    NFC("NFC tag")
}

enum class RepeatRule(val label: String) {
    NONE("Once"),
    DAILY("Daily"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    CUSTOM_DAYS("Custom days"),
    HOURLY_2("Every 2h")
}

enum class AlarmSoundMode(val label: String) {
    ALARM("Alarm"),
    GENTLE("Gentle chime"),
    VIBRATE_ONLY("Vibrate only")
}

data class NudgeSettings(
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 22,
    val quietStartMinute: Int = 0,
    val quietEndHour: Int = 7,
    val quietEndMinute: Int = 0,
    val defaultSnoozeMinutes: Int = 10,
    val calmFollowUpMinutes: Int = 15,
    val alarmSoundMode: AlarmSoundMode = AlarmSoundMode.ALARM,
    val hasCompletedOnboarding: Boolean = false
)

data class MicroStep(
    val id: String,
    val text: String,
    val done: Boolean = false
)

data class Reminder(
    val id: String,
    val title: String,
    val triggerAtMillis: Long,
    val urgency: UrgencyLevel = UrgencyLevel.CALM,
    val proofType: ProofType = ProofType.NONE,
    val requiredSteps: Int = 15,
    val nfcTagId: String? = null,
    val repeatRule: RepeatRule = RepeatRule.NONE,
    val escalationEnabled: Boolean = true,
    val escalationStage: Int = 0,
    val snoozeCount: Int = 0,
    val microSteps: List<MicroStep> = emptyList(),
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    val lastProofNote: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val anchorHour: Int? = null,
    val anchorMinute: Int? = null,
    val followUpCount: Int = 0,
    val note: String = "",
    val customDays: Set<Int> = emptySet(),
    val streakCount: Int = 0,
    val bestStreak: Int = 0,
    val proofPhotoPath: String? = null
) {
    fun anchorLocalTime(): LocalTime? {
        val h = anchorHour ?: return null
        val m = anchorMinute ?: return null
        return if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
    }
}

data class ParsedReminder(
    val title: String,
    val triggerAtMillis: Long,
    val urgency: UrgencyLevel,
    val proofType: ProofType,
    val requiredSteps: Int,
    val repeatRule: RepeatRule,
    val detectedHints: List<String>,
    val customDays: Set<Int> = emptySet()
)
