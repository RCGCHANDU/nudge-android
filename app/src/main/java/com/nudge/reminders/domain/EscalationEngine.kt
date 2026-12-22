package com.nudge.reminders.domain

import com.nudge.reminders.model.NudgeSettings
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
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
     * - Stage 0/1: calmFollowUpMinutes (clamped 5..120) for calm, 5m for urgent.
     * - Stage 2 (urgent / escalated full-screen alerts): 5m while followUpCount < MAX_STAGE_2_FOLLOW_UPS,
     *   then capped at null so it cannot ring forever.
     */
    fun nextFollowUpDelayMinutes(
        stage: Int,
        urgency: UrgencyLevel,
        followUpCount: Int = 0,
        calmFollowUpMinutes: Int = 15
    ): Long? = when {
        stage < STAGE_URGENT_ALERT -> if (urgency == UrgencyLevel.URGENT) {
            5L
        } else {
            calmFollowUpMinutes.toLong().coerceIn(5L, 120L)
        }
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

    /**
     * Returns true when tapping the check circle on [reminder] should prompt for early-completion
     * confirmation: active reminders scheduled for a future calendar date (Upcoming tab).
     */
    fun shouldConfirmEarlyCompletion(
        reminder: Reminder,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (reminder.isCompleted) return false
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val triggerDate = Instant.ofEpochMilli(reminder.triggerAtMillis).atZone(zoneId).toLocalDate()
        return triggerDate.isAfter(today)
    }

    fun nextRecurrenceMillis(
        currentTriggerMillis: Long,
        rule: RepeatRule,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis(),
        anchorTime: LocalTime? = null,
        customDays: Set<Int> = emptySet(),
        repeatIntervalValue: Int = 1,
        repeatIntervalUnit: RepeatIntervalUnit = RepeatIntervalUnit.HOURS
    ): Long? {
        if (rule == RepeatRule.NONE) return null

        val zoneNow = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val currentDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(currentTriggerMillis), zoneId)
        val safeInterval = repeatIntervalValue
            .coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
            .toLong()

        if (rule == RepeatRule.HOURLY_2 ||
            (rule == RepeatRule.CUSTOM_INTERVAL && repeatIntervalUnit == RepeatIntervalUnit.HOURS)
        ) {
            val stepHours = if (rule == RepeatRule.HOURLY_2) 2L else safeInterval
            var candidate = currentDt.plusHours(stepHours)
            if (!candidate.isAfter(zoneNow)) {
                val hoursBehind = Duration.between(candidate, zoneNow).toHours()
                if (hoursBehind >= stepHours) {
                    candidate = candidate.plusHours((hoursBehind / stepHours) * stepHours)
                }
                while (!candidate.isAfter(zoneNow)) {
                    candidate = candidate.plusHours(stepHours)
                }
            }
            return candidate.toInstant().toEpochMilli()
        }

        if (rule == RepeatRule.CUSTOM_INTERVAL && repeatIntervalUnit == RepeatIntervalUnit.MINUTES) {
            var candidate = currentDt.plusMinutes(safeInterval)
            if (!candidate.isAfter(zoneNow)) {
                val minsBehind = Duration.between(candidate, zoneNow).toMinutes()
                if (minsBehind >= safeInterval) {
                    candidate = candidate.plusMinutes((minsBehind / safeInterval) * safeInterval)
                }
                while (!candidate.isAfter(zoneNow)) {
                    candidate = candidate.plusMinutes(safeInterval)
                }
            }
            return candidate.toInstant().toEpochMilli()
        }

        val targetTime = anchorTime ?: currentDt.toLocalTime()

        // If a late-night reminder was snoozed across midnight (e.g. 23:50 -> 00:10),
        // recover the original occurrence date so DAILY doesn't skip a day and WEEKLY/MONTHLY/CUSTOM_DAYS/CUSTOM_INTERVAL stay aligned.
        val baseDate: LocalDate = if (anchorTime != null && currentDt.toLocalTime().isBefore(anchorTime)) {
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

        if (rule == RepeatRule.MONTHLY) {
            val rawMonthDiff = ChronoUnit.MONTHS.between(
                YearMonth.from(baseDate),
                YearMonth.from(zoneNow.toLocalDate())
            )
            var monthsToAdd = maxOf(1L, rawMonthDiff - 1L)
            var candidate: ZonedDateTime
            while (true) {
                val nextDate = baseDate.plusMonths(monthsToAdd)
                candidate = ZonedDateTime.of(nextDate, targetTime, zoneId)
                if (candidate.isAfter(zoneNow) && candidate.isAfter(currentDt)) {
                    return candidate.toInstant().toEpochMilli()
                }
                monthsToAdd++
            }
        }

        val validCustomDays = if (rule == RepeatRule.CUSTOM_DAYS) {
            customDays.filter { it in 1..7 }.toSet()
        } else {
            emptySet()
        }
        val effectiveRule = if (rule == RepeatRule.CUSTOM_DAYS && validCustomDays.isEmpty()) {
            RepeatRule.DAILY
        } else {
            rule
        }

        var date = baseDate

        // Fast-forward huge overdue gaps in O(1) while preserving phase/weekday alignment.
        val daysBehind = ChronoUnit.DAYS.between(date, zoneNow.toLocalDate())
        if (daysBehind > 14L) {
            date = when (effectiveRule) {
                RepeatRule.DAILY, RepeatRule.WEEKDAYS, RepeatRule.CUSTOM_DAYS -> zoneNow.toLocalDate().minusDays(1)
                RepeatRule.WEEKLY -> {
                    val weeksBehind = ChronoUnit.WEEKS.between(date, zoneNow.toLocalDate())
                    if (weeksBehind > 1L) date.plusWeeks(weeksBehind - 1L) else date
                }
                RepeatRule.CUSTOM_INTERVAL -> when (repeatIntervalUnit) {
                    RepeatIntervalUnit.DAYS -> {
                        val cyclesBehind = daysBehind / safeInterval
                        if (cyclesBehind > 1L) date.plusDays((cyclesBehind - 1L) * safeInterval) else date
                    }
                    RepeatIntervalUnit.WEEKS -> {
                        val weeksBehind = ChronoUnit.WEEKS.between(date, zoneNow.toLocalDate())
                        val cyclesBehind = weeksBehind / safeInterval
                        if (cyclesBehind > 1L) date.plusWeeks((cyclesBehind - 1L) * safeInterval) else date
                    }
                    RepeatIntervalUnit.MINUTES, RepeatIntervalUnit.HOURS -> date
                }
                RepeatRule.MONTHLY, RepeatRule.HOURLY_2, RepeatRule.NONE -> date
            }
        }

        fun advanceDate(d: LocalDate): LocalDate = when (effectiveRule) {
            RepeatRule.DAILY -> d.plusDays(1)
            RepeatRule.WEEKDAYS -> {
                var next = d.plusDays(1)
                while (next.dayOfWeek == DayOfWeek.SATURDAY || next.dayOfWeek == DayOfWeek.SUNDAY) {
                    next = next.plusDays(1)
                }
                next
            }
            RepeatRule.WEEKLY -> d.plusWeeks(1)
            RepeatRule.CUSTOM_DAYS -> {
                var next = d.plusDays(1)
                while (next.dayOfWeek.value !in validCustomDays) {
                    next = next.plusDays(1)
                }
                next
            }
            RepeatRule.CUSTOM_INTERVAL -> when (repeatIntervalUnit) {
                RepeatIntervalUnit.DAYS -> d.plusDays(safeInterval)
                RepeatIntervalUnit.WEEKS -> d.plusWeeks(safeInterval)
                RepeatIntervalUnit.MINUTES, RepeatIntervalUnit.HOURS -> d
            }
            RepeatRule.MONTHLY, RepeatRule.HOURLY_2, RepeatRule.NONE -> d
        }

        var candidate: ZonedDateTime
        do {
            date = advanceDate(date)
            candidate = ZonedDateTime.of(date, targetTime, zoneId)
        } while (!candidate.isAfter(zoneNow) || !candidate.isAfter(currentDt))

        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Computes the updated streak count when a reminder occurrence is completed.
     * - Non-repeating reminders always return 0.
     * - Repeating reminders increment when completed within a fair grace window for their rule,
     *   otherwise reset to 1 (a fresh start today).
     */
    fun nextStreakCount(
        currentStreak: Int,
        scheduledTriggerMillis: Long,
        completedAtMillis: Long,
        rule: RepeatRule,
        zoneId: ZoneId = ZoneId.systemDefault(),
        repeatIntervalValue: Int = 1,
        repeatIntervalUnit: RepeatIntervalUnit = RepeatIntervalUnit.HOURS
    ): Int {
        if (rule == RepeatRule.NONE) return 0

        val safeInterval = repeatIntervalValue
            .coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
            .toLong()

        val onTime = when (rule) {
            RepeatRule.HOURLY_2 -> {
                completedAtMillis <= scheduledTriggerMillis + 3L * 3_600_000L
            }
            RepeatRule.DAILY, RepeatRule.WEEKDAYS -> {
                val scheduledDate = Instant.ofEpochMilli(scheduledTriggerMillis).atZone(zoneId).toLocalDate()
                val completedDate = Instant.ofEpochMilli(completedAtMillis).atZone(zoneId).toLocalDate()
                !completedDate.isAfter(scheduledDate.plusDays(1))
            }
            RepeatRule.WEEKLY, RepeatRule.CUSTOM_DAYS -> {
                val scheduledDate = Instant.ofEpochMilli(scheduledTriggerMillis).atZone(zoneId).toLocalDate()
                val completedDate = Instant.ofEpochMilli(completedAtMillis).atZone(zoneId).toLocalDate()
                !completedDate.isAfter(scheduledDate.plusDays(2))
            }
            RepeatRule.MONTHLY -> {
                val scheduledDate = Instant.ofEpochMilli(scheduledTriggerMillis).atZone(zoneId).toLocalDate()
                val completedDate = Instant.ofEpochMilli(completedAtMillis).atZone(zoneId).toLocalDate()
                !completedDate.isAfter(scheduledDate.plusDays(5))
            }
            RepeatRule.CUSTOM_INTERVAL -> when (repeatIntervalUnit) {
                RepeatIntervalUnit.MINUTES -> {
                    val graceMillis = maxOf(15L * 60_000L, safeInterval * 90_000L)
                    completedAtMillis <= scheduledTriggerMillis + graceMillis
                }
                RepeatIntervalUnit.HOURS -> {
                    val graceMillis = safeInterval * 90L * 60_000L
                    completedAtMillis <= scheduledTriggerMillis + graceMillis
                }
                RepeatIntervalUnit.DAYS -> {
                    val scheduledDate = Instant.ofEpochMilli(scheduledTriggerMillis).atZone(zoneId).toLocalDate()
                    val completedDate = Instant.ofEpochMilli(completedAtMillis).atZone(zoneId).toLocalDate()
                    val graceDays = if (safeInterval == 1L) 1L else minOf(safeInterval, 3L)
                    !completedDate.isAfter(scheduledDate.plusDays(graceDays))
                }
                RepeatIntervalUnit.WEEKS -> {
                    val scheduledDate = Instant.ofEpochMilli(scheduledTriggerMillis).atZone(zoneId).toLocalDate()
                    val completedDate = Instant.ofEpochMilli(completedAtMillis).atZone(zoneId).toLocalDate()
                    val graceDays = minOf(safeInterval * 2L, 5L)
                    !completedDate.isAfter(scheduledDate.plusDays(graceDays))
                }
            }
            RepeatRule.NONE -> false
        }

        return if (onTime) {
            currentStreak.coerceAtLeast(0) + 1
        } else {
            1
        }
    }

    /**
     * Rolls back the streak counters when a completed reminder is reopened from Done.
     * - When reopened as a one-off copy (non-repeating or an active recurring sibling already exists),
     *   resets streakCount to 0.
     * - Otherwise decrements streakCount by 1 (clamped to >= 0).
     * - Also rolls back bestStreak if it was set by that just-undone completion (bestStreak == streakCount).
     */
    fun rollbackStreakOnReopen(
        currentStreak: Int,
        currentBestStreak: Int,
        repeatRule: RepeatRule,
        hasActiveRecurringSibling: Boolean
    ): Pair<Int, Int> {
        val safeStreak = currentStreak.coerceAtLeast(0)
        val safeBest = maxOf(currentBestStreak.coerceAtLeast(0), safeStreak)
        if (repeatRule == RepeatRule.NONE || hasActiveRecurringSibling) {
            val rolledBest = if (safeBest == safeStreak) 0 else safeBest
            return 0 to rolledBest
        }
        val rolledStreak = (safeStreak - 1).coerceAtLeast(0)
        val rolledBest = if (safeBest == safeStreak) rolledStreak else safeBest
        return rolledStreak to rolledBest
    }

    data class ReopenPlan(
        val reopened: Reminder,
        val removedSpawnedId: String?
    )

    /**
     * Plans reopening a completed reminder from the Done tab.
     * - If the completion auto-spawned a next recurring occurrence that is still untouched
     *   (matched by [Reminder.spawnedNextId], or by exact completion-timestamp fingerprint for
     *   legacy records), marks that extra upcoming copy for removal and restores the original
     *   repeating reminder with its pre-completion streak.
     * - If the spawned next occurrence was already completed, snoozed, fired, or edited,
     *   leaves it intact and reopens this item safely without duplicating the recurring chain.
     */
    fun planReopen(
        target: Reminder,
        allReminders: List<Reminder>,
        nowMillis: Long = System.currentTimeMillis()
    ): ReopenPlan? {
        if (!target.isCompleted) return null

        val matchedSpawned: Reminder? = when {
            !target.spawnedNextId.isNullOrBlank() -> allReminders.firstOrNull { other ->
                other.id == target.spawnedNextId && other.id != target.id
            }
            target.repeatRule != RepeatRule.NONE && target.completedAtMillis != null -> {
                val completedAt = target.completedAtMillis
                allReminders.firstOrNull { other ->
                    other.id != target.id &&
                        !other.isCompleted &&
                        other.repeatRule == target.repeatRule &&
                        other.title.equals(target.title, ignoreCase = true) &&
                        other.customDays == target.customDays &&
                        other.repeatIntervalValue == target.repeatIntervalValue &&
                        other.repeatIntervalUnit == target.repeatIntervalUnit &&
                        kotlin.math.abs(other.createdAtMillis - completedAt) <= 1_000L
                }
            }
            else -> null
        }

        val removedSpawnedId = matchedSpawned
            ?.takeIf { isUntouchedSpawnedOccurrence(candidate = it, completedParent = target) }
            ?.id

        val hasRemainingRecurringSibling = target.repeatRule != RepeatRule.NONE &&
            allReminders.any { other ->
                other.id != target.id &&
                    other.id != removedSpawnedId &&
                    !other.isCompleted &&
                    other.repeatRule == target.repeatRule &&
                    other.title.equals(target.title, ignoreCase = true)
            }

        val (restoredStreak, restoredBestStreak) = if (
            target.repeatRule != RepeatRule.NONE &&
            !hasRemainingRecurringSibling &&
            target.preCompleteStreakCount != null
        ) {
            val safeStreak = target.preCompleteStreakCount.coerceAtLeast(0)
            val safeBest = (target.preCompleteBestStreak ?: target.bestStreak)
                .coerceAtLeast(safeStreak)
            safeStreak to safeBest
        } else {
            rollbackStreakOnReopen(
                currentStreak = target.streakCount,
                currentBestStreak = target.bestStreak,
                repeatRule = target.repeatRule,
                hasActiveRecurringSibling = hasRemainingRecurringSibling
            )
        }

        val newTrigger = if (target.triggerAtMillis > nowMillis) {
            target.triggerAtMillis
        } else {
            nowMillis + 30 * 60_000L
        }

        val reopened = target.copy(
            isCompleted = false,
            completedAtMillis = null,
            triggerAtMillis = newTrigger,
            repeatRule = if (hasRemainingRecurringSibling) RepeatRule.NONE else target.repeatRule,
            customDays = if (hasRemainingRecurringSibling) emptySet() else target.customDays,
            escalationStage = 0,
            snoozeCount = 0,
            followUpCount = 0,
            lastProofNote = null,
            streakCount = restoredStreak,
            bestStreak = restoredBestStreak,
            proofPhotoPath = null,
            spawnedNextId = null,
            preCompleteStreakCount = null,
            preCompleteBestStreak = null
        )
        return ReopenPlan(reopened = reopened, removedSpawnedId = removedSpawnedId)
    }

    private fun isUntouchedSpawnedOccurrence(
        candidate: Reminder,
        completedParent: Reminder
    ): Boolean {
        return !candidate.isCompleted &&
            candidate.snoozeCount == 0 &&
            candidate.followUpCount == 0 &&
            candidate.escalationStage == 0 &&
            candidate.microSteps.none { it.done } &&
            candidate.title == completedParent.title &&
            candidate.note == completedParent.note &&
            candidate.repeatRule == completedParent.repeatRule &&
            candidate.customDays == completedParent.customDays &&
            candidate.repeatIntervalValue == completedParent.repeatIntervalValue &&
            candidate.repeatIntervalUnit == completedParent.repeatIntervalUnit &&
            candidate.urgency == completedParent.urgency &&
            candidate.proofType == completedParent.proofType &&
            candidate.proofNotePrompt == completedParent.proofNotePrompt
    }

    fun isInQuietHours(dateTime: ZonedDateTime, settings: NudgeSettings): Boolean {
        if (!settings.quietHoursEnabled) return false
        val start = LocalTime.of(
            settings.quietStartHour.coerceIn(0, 23),
            settings.quietStartMinute.coerceIn(0, 59)
        )
        val end = LocalTime.of(
            settings.quietEndHour.coerceIn(0, 23),
            settings.quietEndMinute.coerceIn(0, 59)
        )
        if (start == end) return false
        val current = dateTime.toLocalTime()
        return if (start.isBefore(end)) {
            !current.isBefore(start) && current.isBefore(end)
        } else {
            !current.isBefore(start) || current.isBefore(end)
        }
    }

    fun nextQuietHoursEndMillis(now: ZonedDateTime, settings: NudgeSettings): Long {
        val endTime = LocalTime.of(
            settings.quietEndHour.coerceIn(0, 23),
            settings.quietEndMinute.coerceIn(0, 59)
        )
        val todayEnd = ZonedDateTime.of(now.toLocalDate(), endTime, now.zone)
        val candidate = if (todayEnd.isAfter(now)) {
            todayEnd
        } else {
            val laterTodayEnd = todayEnd.withLaterOffsetAtOverlap()
            if (laterTodayEnd.isAfter(now)) {
                laterTodayEnd
            } else {
                ZonedDateTime.of(now.toLocalDate().plusDays(1), endTime, now.zone)
            }
        }
        return candidate.toInstant().toEpochMilli()
    }

    fun tomorrowMorningMillis(
        now: ZonedDateTime = ZonedDateTime.now(),
        hour: Int = 9,
        minute: Int = 0
    ): Long {
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        return ZonedDateTime.of(now.toLocalDate().plusDays(1), time, now.zone)
            .toInstant()
            .toEpochMilli()
    }
}
