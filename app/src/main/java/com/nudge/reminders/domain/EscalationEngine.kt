package com.nudge.reminders.domain

import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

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
    const val MAX_STAGE_2_FOLLOW_UPS = 2

    fun initialStage(urgency: UrgencyLevel, proofType: ProofType): Int = when {
        urgency == UrgencyLevel.URGENT -> STAGE_URGENT_ALERT
        proofType != ProofType.NONE -> STAGE_FOLLOW_UP
        else -> STAGE_CALM
    }

    fun nextStage(currentStage: Int): Int = (currentStage + 1).coerceAtMost(STAGE_URGENT_ALERT)

    /**
     * Returns the delay in minutes for the next follow-up, or null when follow-ups should stop.
     * - Stage 0/1: 15m for calm, 5m for urgent.
     * - Stage 2 (urgent / escalated full-screen alerts): 5m while followUpCount < MAX_STAGE_2_FOLLOW_UPS,
     *   then capped at null so it cannot ring forever.
     */
    fun nextFollowUpDelayMinutes(
        stage: Int,
        urgency: UrgencyLevel,
        followUpCount: Int = 0
    ): Long? = when {
        stage < STAGE_URGENT_ALERT -> if (urgency == UrgencyLevel.URGENT) 5L else 15L
        followUpCount < MAX_STAGE_2_FOLLOW_UPS -> 5L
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
        nowMillis: Long = System.currentTimeMillis(),
        anchorTime: LocalTime? = null
    ): Long? {
        if (rule == RepeatRule.NONE) return null

        val zoneNow = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val currentDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(currentTriggerMillis), zoneId)

        if (rule == RepeatRule.HOURLY_2) {
            var candidate = currentDt.plusHours(2)
            if (!candidate.isAfter(zoneNow)) {
                val hoursBehind = Duration.between(candidate, zoneNow).toHours()
                if (hoursBehind >= 2) {
                    candidate = candidate.plusHours((hoursBehind / 2) * 2)
                }
                while (!candidate.isAfter(zoneNow)) {
                    candidate = candidate.plusHours(2)
                }
            }
            return candidate.toInstant().toEpochMilli()
        }

        val targetTime = anchorTime ?: currentDt.toLocalTime()

        // If a late-night reminder was snoozed across midnight (e.g. 23:50 -> 00:10),
        // recover the original occurrence date so DAILY doesn't skip a day and WEEKLY keeps its weekday.
        var date: LocalDate = if (anchorTime != null && currentDt.toLocalTime().isBefore(anchorTime)) {
            val prevDayAnchor = ZonedDateTime.of(currentDt.toLocalDate().minusDays(1), anchorTime, zoneId)
            val elapsedSincePrevAnchor = Duration.between(prevDayAnchor, currentDt)
            if (!elapsedSincePrevAnchor.isNegative && elapsedSincePrevAnchor.toHours() <= 6L) {
                prevDayAnchor.toLocalDate()
            } else {
                currentDt.toLocalDate()
            }
        } else {
            currentDt.toLocalDate()
        }

        // Fast-forward huge overdue gaps in O(1) while preserving weekday alignment for WEEKLY.
        val daysBehind = ChronoUnit.DAYS.between(date, zoneNow.toLocalDate())
        if (daysBehind > 14L) {
            date = when (rule) {
                RepeatRule.DAILY, RepeatRule.WEEKDAYS -> zoneNow.toLocalDate().minusDays(1)
                RepeatRule.WEEKLY -> {
                    val weeksBehind = ChronoUnit.WEEKS.between(date, zoneNow.toLocalDate())
                    if (weeksBehind > 1L) date.plusWeeks(weeksBehind - 1L) else date
                }
                RepeatRule.HOURLY_2, RepeatRule.NONE -> date
            }
        }

        fun advanceDate(d: LocalDate): LocalDate = when (rule) {
            RepeatRule.DAILY -> d.plusDays(1)
            RepeatRule.WEEKDAYS -> {
                var next = d.plusDays(1)
                while (next.dayOfWeek == DayOfWeek.SATURDAY || next.dayOfWeek == DayOfWeek.SUNDAY) {
                    next = next.plusDays(1)
                }
                next
            }
            RepeatRule.WEEKLY -> d.plusWeeks(1)
            RepeatRule.HOURLY_2, RepeatRule.NONE -> d
        }

        var candidate: ZonedDateTime
        do {
            date = advanceDate(date)
            candidate = ZonedDateTime.of(date, targetTime, zoneId)
        } while (!candidate.isAfter(zoneNow) || !candidate.isAfter(currentDt))

        return candidate.toInstant().toEpochMilli()
    }
}
