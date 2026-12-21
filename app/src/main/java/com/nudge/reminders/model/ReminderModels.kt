package com.nudge.reminders.model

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
    HOURLY_2("Every 2h")
}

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
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class ParsedReminder(
    val title: String,
    val triggerAtMillis: Long,
    val urgency: UrgencyLevel,
    val proofType: ProofType,
    val requiredSteps: Int,
    val repeatRule: RepeatRule,
    val detectedHints: List<String>
)
