package com.nudge.reminders.domain

import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class EscalationEngineTest {

    private val zone: ZoneId = ZoneId.of("UTC")

    @Test
    fun calmStartsGentleUrgentStartsFullScreen() {
        assertEquals(EscalationEngine.STAGE_CALM, EscalationEngine.initialStage(UrgencyLevel.CALM, ProofType.NONE))
        assertEquals(EscalationEngine.STAGE_FOLLOW_UP, EscalationEngine.initialStage(UrgencyLevel.CALM, ProofType.PHOTO))
        assertEquals(EscalationEngine.STAGE_URGENT_ALERT, EscalationEngine.initialStage(UrgencyLevel.URGENT, ProofType.NONE))
        assertFalse(EscalationEngine.shouldLaunchFullScreen(0, UrgencyLevel.CALM, ProofType.NONE))
        assertTrue(EscalationEngine.shouldLaunchFullScreen(2, UrgencyLevel.CALM, ProofType.NONE))
        assertTrue(EscalationEngine.shouldLaunchFullScreen(0, UrgencyLevel.URGENT, ProofType.PHOTO))
    }

    @Test
    fun nextStageCapsAtUrgentAlert() {
        assertEquals(EscalationEngine.STAGE_FOLLOW_UP, EscalationEngine.nextStage(EscalationEngine.STAGE_CALM))
        assertEquals(EscalationEngine.STAGE_URGENT_ALERT, EscalationEngine.nextStage(EscalationEngine.STAGE_FOLLOW_UP))
        assertEquals(EscalationEngine.STAGE_URGENT_ALERT, EscalationEngine.nextStage(EscalationEngine.STAGE_URGENT_ALERT))
    }

    @Test
    fun followUpDelaysAllowBoundedStage2AndStopAtCap() {
        assertEquals(15L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.CALM))
        assertEquals(15L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.CALM))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.URGENT))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.URGENT))

        // Stage-2 urgent reminders follow up after 5m up to the cap so they aren't permanently silenced
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 0))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 1))
        assertNull(EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 2))
        assertNull(EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 5))

        // Escalated stage-2 calm reminders share the same bounded cap
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.CALM, followUpCount = 0))
        assertNull(EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.CALM, followUpCount = 2))
    }

    @Test
    fun suggestsBreakdownAfterTwoSnoozes() {
        val base = Reminder(
            id = "1",
            title = "Clean desk",
            triggerAtMillis = 1_000L,
            snoozeCount = 1,
            escalationStage = 0
        )
        assertFalse(EscalationEngine.shouldSuggestBreakdown(base))
        assertTrue(EscalationEngine.shouldSuggestBreakdown(base.copy(snoozeCount = 2)))
        assertTrue(EscalationEngine.shouldSuggestBreakdown(base.copy(escalationStage = 1)))
        assertFalse(
            EscalationEngine.shouldSuggestBreakdown(
                base.copy(
                    snoozeCount = 3,
                    microSteps = listOf(MicroStep(id = "s1", text = "Clear 3 items"))
                )
            )
        )
    }

    @Test
    fun weekdayRecurrenceSkipsWeekend() {
        // Friday, December 25, 2026 at 9:00 AM UTC
        val friday = ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val next = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = friday,
            rule = RepeatRule.WEEKDAYS,
            zoneId = zone,
            nowMillis = friday
        )
        val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next!!), zone)
        assertEquals(DayOfWeek.MONDAY, nextDt.dayOfWeek)
        assertEquals(28, nextDt.dayOfMonth)
        assertEquals(9, nextDt.hour)
        assertEquals(0, nextDt.minute)
    }

    @Test
    fun noneRecurrenceReturnsNull() {
        val now = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertNull(EscalationEngine.nextRecurrenceMillis(now, RepeatRule.NONE, zone, now))
    }

    @Test
    fun dailyRecurrenceWithAnchorTimePreservesWallClockAfterSnooze() {
        // Original daily reminder was 8:00 AM, snoozed to 8:27 AM, completed at 8:28 AM.
        val snoozedTrigger = ZonedDateTime.of(2026, 12, 21, 8, 27, 0, 0, zone).toInstant().toEpochMilli()
        val completedAt = ZonedDateTime.of(2026, 12, 21, 8, 28, 0, 0, zone).toInstant().toEpochMilli()
        val next = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = snoozedTrigger,
            rule = RepeatRule.DAILY,
            zoneId = zone,
            nowMillis = completedAt,
            anchorTime = LocalTime.of(8, 0)
        )
        val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next!!), zone)
        assertEquals(22, nextDt.dayOfMonth)
        assertEquals(8, nextDt.hour)
        assertEquals(0, nextDt.minute)
    }

    @Test
    fun weeklyRecurrenceWithAnchorTimePreservesWeekdayAndTimeAfterSnooze() {
        val snoozedTrigger = ZonedDateTime.of(2026, 12, 21, 9, 15, 0, 0, zone).toInstant().toEpochMilli()
        val completedAt = ZonedDateTime.of(2026, 12, 21, 9, 16, 0, 0, zone).toInstant().toEpochMilli()
        val next = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = snoozedTrigger,
            rule = RepeatRule.WEEKLY,
            zoneId = zone,
            nowMillis = completedAt,
            anchorTime = LocalTime.of(9, 0)
        )
        val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next!!), zone)
        assertEquals(DayOfWeek.MONDAY, nextDt.dayOfWeek)
        assertEquals(28, nextDt.dayOfMonth)
        assertEquals(9, nextDt.hour)
        assertEquals(0, nextDt.minute)
    }

    @Test
    fun lateNightSnoozeAcrossMidnightPreservesNextOccurrence() {
        // Sunday Dec 20 23:50 reminder snoozed 20 minutes into Monday Dec 21 00:10
        val snoozedTrigger = ZonedDateTime.of(2026, 12, 21, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        val completedAt = ZonedDateTime.of(2026, 12, 21, 0, 12, 0, 0, zone).toInstant().toEpochMilli()

        val nextDaily = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = snoozedTrigger,
            rule = RepeatRule.DAILY,
            zoneId = zone,
            nowMillis = completedAt,
            anchorTime = LocalTime.of(23, 50)
        )
        val nextDailyDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextDaily!!), zone)
        assertEquals(21, nextDailyDt.dayOfMonth)
        assertEquals(23, nextDailyDt.hour)
        assertEquals(50, nextDailyDt.minute)

        val nextWeekly = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = snoozedTrigger,
            rule = RepeatRule.WEEKLY,
            zoneId = zone,
            nowMillis = completedAt,
            anchorTime = LocalTime.of(23, 50)
        )
        val nextWeeklyDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextWeekly!!), zone)
        assertEquals(DayOfWeek.SUNDAY, nextWeeklyDt.dayOfWeek)
        assertEquals(27, nextWeeklyDt.dayOfMonth)
        assertEquals(23, nextWeeklyDt.hour)
        assertEquals(50, nextWeeklyDt.minute)
    }

    @Test
    fun dailyRecurrenceWithAnchorTimeRecoversAfterDstSpringForward() {
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08 is US DST spring-forward (2:00 AM jumps to 3:00 AM).
        val satTrigger = ZonedDateTime.of(2026, 3, 7, 2, 30, 0, 0, ny).toInstant().toEpochMilli()
        val satCompleted = ZonedDateTime.of(2026, 3, 7, 2, 31, 0, 0, ny).toInstant().toEpochMilli()
        val anchor = LocalTime.of(2, 30)

        val sunMillis = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = satTrigger,
            rule = RepeatRule.DAILY,
            zoneId = ny,
            nowMillis = satCompleted,
            anchorTime = anchor
        )!!
        val sunDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(sunMillis), ny)
        assertEquals(8, sunDt.dayOfMonth)
        assertEquals(3, sunDt.hour)
        assertEquals(30, sunDt.minute)

        val monMillis = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = sunMillis,
            rule = RepeatRule.DAILY,
            zoneId = ny,
            nowMillis = sunMillis + 60_000L,
            anchorTime = anchor
        )!!
        val monDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(monMillis), ny)
        assertEquals(9, monDt.dayOfMonth)
        assertEquals(2, monDt.hour)
        assertEquals(30, monDt.minute)
    }

    @Test
    fun hourly2RecurrenceAdvancesTwoHoursEvenWhenOverdue() {
        val start = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val overdueNow = ZonedDateTime.of(2026, 12, 22, 9, 30, 0, 0, zone).toInstant().toEpochMilli()
        val next = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = start,
            rule = RepeatRule.HOURLY_2,
            zoneId = zone,
            nowMillis = overdueNow,
            anchorTime = LocalTime.of(8, 0)
        )
        val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next!!), zone)
        assertEquals(22, nextDt.dayOfMonth)
        assertEquals(10, nextDt.hour)
        assertEquals(0, nextDt.minute)
    }

    @Test
    fun completingEarlyAdvancesToTomorrow() {
        val scheduled = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val earlyNow = ZonedDateTime.of(2026, 12, 21, 7, 30, 0, 0, zone).toInstant().toEpochMilli()
        val next = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = scheduled,
            rule = RepeatRule.DAILY,
            zoneId = zone,
            nowMillis = earlyNow,
            anchorTime = LocalTime.of(8, 0)
        )
        val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next!!), zone)
        assertEquals(22, nextDt.dayOfMonth)
        assertEquals(8, nextDt.hour)
        assertEquals(0, nextDt.minute)
    }

    @Test
    fun reminderAnchorLocalTimeHelperHandlesValidAndInvalidValues() {
        val valid = Reminder(id = "a", title = "Test", triggerAtMillis = 0L, anchorHour = 8, anchorMinute = 30)
        assertEquals(LocalTime.of(8, 30), valid.anchorLocalTime())

        val missing = Reminder(id = "b", title = "Test", triggerAtMillis = 0L)
        assertNull(missing.anchorLocalTime())

        val invalid = Reminder(id = "c", title = "Test", triggerAtMillis = 0L, anchorHour = 25, anchorMinute = 0)
        assertNull(invalid.anchorLocalTime())
    }
}
