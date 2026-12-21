package com.nudge.reminders.domain

import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure-Kotlin escalation ladder & recurrence calculator.
 * Stage 0: Calm notification
 * Stage 1: Firm follow-up with "Break it down" prompt
 * Stage 2: Full-screen urgent alert with ramping sound + proof challenge
 */
object EscalationEngine {

    const val STAGE_CALM = 0
    const val STAGE_FOLLOW_UP = 1
    const val STAGE_URGENT_ALERT = 2

    fun initialStage(urgency: UrgencyLevel, proofType: ProofType): Int = when {
        urgency == UrgencyLevel.URGENT -> STAGE_URGENT_ALERT
        proofType != ProofType.NONE -> STAGE_FOLLOW_UP
        else -> STAGE_CALM
    }

    fun nextStage(currentStage: Int): Int = (currentStage + 1).coerceAtMost(STAGE_URGENT_ALERT)

    fun nextFollowUpDelayMinutes(stage: Int, urgency: UrgencyLevel): Long? = when (stage) {
        STAGE_CALM -> if (urgency == UrgencyLevel.URGENT) 5L else 15L
        STAGE_FOLLOW_UP -> if (urgency == UrgencyLevel.URGENT) 5L else 15L
        else -> null
    }

    fun shouldLaunchFullScreen(stage: Int, urgency: UrgencyLevel, proofType: ProofType): Boolean {
        return stage >= STAGE_URGENT_ALERT || (urgency == UrgencyLevel.URGENT && proofType != ProofType.NONE)
    }

    fun shouldSuggestBreakdown(reminder: Reminder): Boolean {
        return reminder.microSteps.isEmpty() &&
            (reminder.snoozeCount >= 2 || reminder.escalationStage >= STAGE_FOLLOW_UP)
    }

    fun nextRecurrenceMillis(
        currentTriggerMillis: Long,
        rule: RepeatRule,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        if (rule == RepeatRule.NONE) return null

        val zoneNow = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        var candidate = ZonedDateTime.ofInstant(Instant.ofEpochMilli(currentTriggerMillis), zoneId)

        fun advanceOnce(dt: ZonedDateTime): ZonedDateTime = when (rule) {
            RepeatRule.DAILY -> dt.plusDays(1)
            RepeatRule.WEEKDAYS -> {
                var next = dt.plusDays(1)
                while (next.dayOfWeek == DayOfWeek.SATURDAY || next.dayOfWeek == DayOfWeek.SUNDAY) {
                    next = next.plusDays(1)
                }
                next
            }
            RepeatRule.WEEKLY -> dt.plusWeeks(1)
            RepeatRule.HOURLY_2 -> dt.plusHours(2)
            RepeatRule.NONE -> dt
        }

        do {
            candidate = advanceOnce(candidate)
        } while (!candidate.isAfter(zoneNow))

        return candidate.toInstant().toEpochMilli()
    }
}
