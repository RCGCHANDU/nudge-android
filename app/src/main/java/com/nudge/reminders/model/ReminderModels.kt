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
    NFC("NFC tag"),
    NOTE("Note")
}

object NoteProofDefaults {
    const val MIN_LENGTH = 5
    const val MAX_LENGTH = 500
    const val MAX_PROMPT_LENGTH = 120
    const val DEFAULT_PROMPT = "What did you do or plan next?"

    fun normalizeNote(raw: String): String = raw.trim().take(MAX_LENGTH)

    fun isValidNote(raw: String): Boolean = normalizeNote(raw).length >= MIN_LENGTH

    fun effectivePrompt(customPrompt: String): String =
        customPrompt.trim().ifBlank { DEFAULT_PROMPT }
}

enum class RepeatIntervalUnit(
    val singularLabel: String,
    val pluralLabel: String,
    val chipLabel: String
) {
    MINUTES("minute", "minutes", "Minutes"),
    HOURS("hour", "hours", "Hours"),
    DAYS("day", "days", "Days"),
    WEEKS("week", "weeks", "Weeks");

    fun labelFor(count: Int): String = if (count == 1) singularLabel else pluralLabel
}

enum class RepeatRule(val label: String) {
    NONE("Once"),
    DAILY("Daily"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    CUSTOM_DAYS("Custom days"),
    CUSTOM_INTERVAL("Custom interval"),
    HOURLY_2("Every 2h")
}

object RepeatIntervalDefaults {
    const val MIN_VALUE = 1
    const val MAX_VALUE = 999
    const val DEFAULT_VALUE = 2
    val DEFAULT_UNIT = RepeatIntervalUnit.HOURS

    fun formatCompact(value: Int, unit: RepeatIntervalUnit): String {
        val safeValue = value.coerceIn(MIN_VALUE, MAX_VALUE)
        return when (unit) {
            RepeatIntervalUnit.MINUTES -> if (safeValue == 1) "Every minute" else "Every ${safeValue}m"
            RepeatIntervalUnit.HOURS -> if (safeValue == 1) "Every hour" else "Every ${safeValue}h"
            RepeatIntervalUnit.DAYS -> if (safeValue == 1) "Every day" else "Every $safeValue days"
            RepeatIntervalUnit.WEEKS -> if (safeValue == 1) "Every week" else "Every $safeValue weeks"
        }
    }

    fun formatFull(value: Int, unit: RepeatIntervalUnit): String {
        val safeValue = value.coerceIn(MIN_VALUE, MAX_VALUE)
        return if (safeValue == 1) {
            "Every ${unit.singularLabel}"
        } else {
            "Every $safeValue ${unit.pluralLabel}"
        }
    }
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
    val proofNotePrompt: String = "",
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
    val repeatIntervalValue: Int = RepeatIntervalDefaults.DEFAULT_VALUE,
    val repeatIntervalUnit: RepeatIntervalUnit = RepeatIntervalDefaults.DEFAULT_UNIT,
    val streakCount: Int = 0,
    val bestStreak: Int = 0,
    val proofPhotoPath: String? = null,
    val spawnedNextId: String? = null,
    val preCompleteStreakCount: Int? = null,
    val preCompleteBestStreak: Int? = null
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
    val customDays: Set<Int> = emptySet(),
    val repeatIntervalValue: Int = RepeatIntervalDefaults.DEFAULT_VALUE,
    val repeatIntervalUnit: RepeatIntervalUnit = RepeatIntervalDefaults.DEFAULT_UNIT
)
