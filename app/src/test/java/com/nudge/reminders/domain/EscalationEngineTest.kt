package com.nudge.reminders.domain

import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.NoteProofDefaults
import com.nudge.reminders.model.NudgeSettings
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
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

    @Test
    fun followUpDelayHonorsCustomCalmMinutesAndClampsBounds() {
        assertEquals(10L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.CALM, calmFollowUpMinutes = 10))
        assertEquals(30L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.CALM, calmFollowUpMinutes = 30))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.CALM, calmFollowUpMinutes = 1))
        assertEquals(120L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.CALM, calmFollowUpMinutes = 300))

        // Urgent reminders stay at 5m regardless of calmFollowUpMinutes
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.URGENT, calmFollowUpMinutes = 30))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.URGENT, calmFollowUpMinutes = 30))
        assertEquals(
            5L,
            EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 1, calmFollowUpMinutes = 30)
        )
        assertNull(
            EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT, followUpCount = 2, calmFollowUpMinutes = 30)
        )
    }

    @Test
    fun monthlyRecurrenceHandlesEndOfMonthLeapYearAndOverdueJumps() {
        // Jan 31, 2026 -> Feb 28, 2026
        val jan31 = ZonedDateTime.of(2026, 1, 31, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextFeb = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = jan31,
            rule = RepeatRule.MONTHLY,
            zoneId = zone,
            nowMillis = jan31 + 60_000L,
            anchorTime = LocalTime.of(9, 0)
        )!!
        val febDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextFeb), zone)
        assertEquals(2026, febDt.year)
        assertEquals(2, febDt.monthValue)
        assertEquals(28, febDt.dayOfMonth)
        assertEquals(9, febDt.hour)
        assertEquals(0, febDt.minute)

        // Overdue Jan 31 reminder completed March 5 jumps to March 31 preserving original day-of-month
        val march5 = ZonedDateTime.of(2026, 3, 5, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val overdueMar = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = jan31,
            rule = RepeatRule.MONTHLY,
            zoneId = zone,
            nowMillis = march5,
            anchorTime = LocalTime.of(9, 0)
        )!!
        val marDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(overdueMar), zone)
        assertEquals(2026, marDt.year)
        assertEquals(3, marDt.monthValue)
        assertEquals(31, marDt.dayOfMonth)
        assertEquals(9, marDt.hour)
        assertEquals(0, marDt.minute)

        // Leap year: Jan 31, 2028 -> Feb 29, 2028
        val leapJan31 = ZonedDateTime.of(2028, 1, 31, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val leapFeb = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = leapJan31,
            rule = RepeatRule.MONTHLY,
            zoneId = zone,
            nowMillis = leapJan31 + 60_000L,
            anchorTime = LocalTime.of(8, 30)
        )!!
        val leapFebDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(leapFeb), zone)
        assertEquals(2028, leapFebDt.year)
        assertEquals(2, leapFebDt.monthValue)
        assertEquals(29, leapFebDt.dayOfMonth)
        assertEquals(8, leapFebDt.hour)
        assertEquals(30, leapFebDt.minute)
    }

    @Test
    fun customDaysRecurrenceAdvancesToNextSelectedDayAndFallsBackWhenEmpty() {
        // Monday Dec 21, 2026 at 7:15 AM (snoozed from 7:00 AM anchor); custom days = Mon(1), Wed(3), Fri(5)
        val monSnoozed = ZonedDateTime.of(2026, 12, 21, 7, 15, 0, 0, zone).toInstant().toEpochMilli()
        val monDone = ZonedDateTime.of(2026, 12, 21, 7, 16, 0, 0, zone).toInstant().toEpochMilli()
        val days = setOf(1, 3, 5)

        val wedMillis = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = monSnoozed,
            rule = RepeatRule.CUSTOM_DAYS,
            zoneId = zone,
            nowMillis = monDone,
            anchorTime = LocalTime.of(7, 0),
            customDays = days
        )!!
        val wedDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(wedMillis), zone)
        assertEquals(DayOfWeek.WEDNESDAY, wedDt.dayOfWeek)
        assertEquals(23, wedDt.dayOfMonth)
        assertEquals(7, wedDt.hour)
        assertEquals(0, wedDt.minute)

        // Friday Dec 25 -> wraps to Monday Dec 28
        val fri = ZonedDateTime.of(2026, 12, 25, 7, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextMonMillis = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = fri,
            rule = RepeatRule.CUSTOM_DAYS,
            zoneId = zone,
            nowMillis = fri + 60_000L,
            anchorTime = LocalTime.of(7, 0),
            customDays = days
        )!!
        val nextMonDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextMonMillis), zone)
        assertEquals(DayOfWeek.MONDAY, nextMonDt.dayOfWeek)
        assertEquals(28, nextMonDt.dayOfMonth)
        assertEquals(7, nextMonDt.hour)

        // Empty or invalid customDays falls back cleanly to DAILY
        val fallbackDaily = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = monSnoozed,
            rule = RepeatRule.CUSTOM_DAYS,
            zoneId = zone,
            nowMillis = monDone,
            anchorTime = LocalTime.of(7, 0),
            customDays = emptySet()
        )!!
        val tueDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(fallbackDaily), zone)
        assertEquals(DayOfWeek.TUESDAY, tueDt.dayOfWeek)
        assertEquals(22, tueDt.dayOfMonth)
        assertEquals(7, tueDt.hour)
        assertEquals(0, tueDt.minute)
    }

    @Test
    fun quietHoursChecksOvernightDaytimeDisabledAndBoundaries() {
        val disabled = NudgeSettings(
            quietHoursEnabled = false,
            quietStartHour = 22,
            quietStartMinute = 0,
            quietEndHour = 7,
            quietEndMinute = 0
        )
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 23, 0, 0, 0, zone), disabled))

        val overnight = disabled.copy(quietHoursEnabled = true)
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 21, 59, 59, 0, zone), overnight))
        assertTrue(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 22, 0, 0, 0, zone), overnight))
        assertTrue(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 22, 0, 0, 0, 0, zone), overnight))
        assertTrue(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 22, 6, 59, 59, 0, zone), overnight))
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 22, 7, 0, 0, 0, zone), overnight))
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 22, 12, 0, 0, 0, zone), overnight))

        val daytime = NudgeSettings(
            quietHoursEnabled = true,
            quietStartHour = 13,
            quietStartMinute = 0,
            quietEndHour = 15,
            quietEndMinute = 0
        )
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 12, 59, 0, 0, zone), daytime))
        assertTrue(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 13, 0, 0, 0, zone), daytime))
        assertTrue(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 14, 59, 59, 0, zone), daytime))
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 15, 0, 0, 0, zone), daytime))

        val zeroLength = NudgeSettings(
            quietHoursEnabled = true,
            quietStartHour = 22,
            quietStartMinute = 0,
            quietEndHour = 22,
            quietEndMinute = 0
        )
        assertFalse(EscalationEngine.isInQuietHours(ZonedDateTime.of(2026, 12, 21, 22, 0, 0, 0, zone), zeroLength))
    }

    @Test
    fun nextQuietHoursEndMillisReturnsNextStrictlyFutureEndInstant() {
        val overnight = NudgeSettings(
            quietHoursEnabled = true,
            quietStartHour = 22,
            quietStartMinute = 0,
            quietEndHour = 7,
            quietEndMinute = 0
        )

        // Late evening Dec 21 -> next morning Dec 22 07:00
        val lateNight = ZonedDateTime.of(2026, 12, 21, 23, 15, 0, 0, zone)
        val endFromNight = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(EscalationEngine.nextQuietHoursEndMillis(lateNight, overnight)),
            zone
        )
        assertEquals(22, endFromNight.dayOfMonth)
        assertEquals(7, endFromNight.hour)
        assertEquals(0, endFromNight.minute)

        // Early morning Dec 22 02:30 -> same morning Dec 22 07:00
        val earlyMorning = ZonedDateTime.of(2026, 12, 22, 2, 30, 0, 0, zone)
        val endFromEarly = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(EscalationEngine.nextQuietHoursEndMillis(earlyMorning, overnight)),
            zone
        )
        assertEquals(22, endFromEarly.dayOfMonth)
        assertEquals(7, endFromEarly.hour)
        assertEquals(0, endFromEarly.minute)

        // Exact boundary 07:00 -> strictly after now -> next day Dec 23 07:00
        val exactEnd = ZonedDateTime.of(2026, 12, 22, 7, 0, 0, 0, zone)
        val endFromExact = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(EscalationEngine.nextQuietHoursEndMillis(exactEnd, overnight)),
            zone
        )
        assertEquals(23, endFromExact.dayOfMonth)
        assertEquals(7, endFromExact.hour)
        assertEquals(0, endFromExact.minute)
    }

    @Test
    fun tomorrowMorningMillisUsesNextDayAndPreservesZone() {
        val ny = ZoneId.of("America/New_York")
        val newYearsEve = ZonedDateTime.of(2026, 12, 31, 21, 45, 0, 0, ny)

        val defaultTomorrow = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(EscalationEngine.tomorrowMorningMillis(newYearsEve)),
            ny
        )
        assertEquals(2027, defaultTomorrow.year)
        assertEquals(1, defaultTomorrow.monthValue)
        assertEquals(1, defaultTomorrow.dayOfMonth)
        assertEquals(9, defaultTomorrow.hour)
        assertEquals(0, defaultTomorrow.minute)

        val customTomorrow = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(EscalationEngine.tomorrowMorningMillis(newYearsEve, hour = 7, minute = 30)),
            ny
        )
        assertEquals(2027, customTomorrow.year)
        assertEquals(1, customTomorrow.monthValue)
        assertEquals(1, customTomorrow.dayOfMonth)
        assertEquals(7, customTomorrow.hour)
        assertEquals(30, customTomorrow.minute)
    }

    @Test
    fun nextStreakCountReturnsZeroForNonRepeatingReminders() {
        val scheduled = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(0, EscalationEngine.nextStreakCount(0, scheduled, scheduled, RepeatRule.NONE, zone))
        assertEquals(0, EscalationEngine.nextStreakCount(5, scheduled, scheduled, RepeatRule.NONE, zone))
        assertEquals(0, EscalationEngine.nextStreakCount(5, scheduled, scheduled + 86_400_000L * 5, RepeatRule.NONE, zone))
    }

    @Test
    fun nextStreakCountDailyHandlesOnTimeEarlyAfterMidnightAndMissed() {
        val scheduledMorning = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        // Starting from 0 on-time -> 1
        assertEquals(1, EscalationEngine.nextStreakCount(0, scheduledMorning, scheduledMorning + 60_000L, RepeatRule.DAILY, zone))

        // Early completion (same morning before trigger, or previous evening) still increments
        val earlySameDay = ZonedDateTime.of(2026, 12, 21, 7, 15, 0, 0, zone).toInstant().toEpochMilli()
        val earlyPrevDay = ZonedDateTime.of(2026, 12, 20, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(4, EscalationEngine.nextStreakCount(3, scheduledMorning, earlySameDay, RepeatRule.DAILY, zone))
        assertEquals(4, EscalationEngine.nextStreakCount(3, scheduledMorning, earlyPrevDay, RepeatRule.DAILY, zone))

        // Slightly after midnight grace (23:45 scheduled -> 00:20 next day)
        val lateNightScheduled = ZonedDateTime.of(2026, 12, 21, 23, 45, 0, 0, zone).toInstant().toEpochMilli()
        val afterMidnight = ZonedDateTime.of(2026, 12, 22, 0, 20, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(5, EscalationEngine.nextStreakCount(4, lateNightScheduled, afterMidnight, RepeatRule.DAILY, zone))

        // End of next calendar day boundary (Dec 22 23:59) -> still within +1 day grace
        val endOfNextDay = ZonedDateTime.of(2026, 12, 22, 23, 59, 59, 0, zone).toInstant().toEpochMilli()
        assertEquals(5, EscalationEngine.nextStreakCount(4, scheduledMorning, endOfNextDay, RepeatRule.DAILY, zone))

        // Past grace window (Dec 23 00:00 or multiple days later) -> fresh start at 1
        val twoDaysLater = ZonedDateTime.of(2026, 12, 23, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val fiveDaysLater = ZonedDateTime.of(2026, 12, 26, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(1, EscalationEngine.nextStreakCount(4, scheduledMorning, twoDaysLater, RepeatRule.DAILY, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(12, scheduledMorning, fiveDaysLater, RepeatRule.DAILY, zone))

        // Negative current streak coerces safely to 0 before incrementing
        assertEquals(1, EscalationEngine.nextStreakCount(-3, scheduledMorning, scheduledMorning, RepeatRule.DAILY, zone))
    }

    @Test
    fun nextStreakCountWeekdaysHonorsNextDayGraceAndResetsWhenMissed() {
        // Friday Dec 25, 2026 09:00 UTC
        val friday = ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val fridayEvening = ZonedDateTime.of(2026, 12, 25, 19, 0, 0, 0, zone).toInstant().toEpochMilli()
        val saturdayGrace = ZonedDateTime.of(2026, 12, 26, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val sundayLate = ZonedDateTime.of(2026, 12, 27, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val mondayLate = ZonedDateTime.of(2026, 12, 28, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(3, EscalationEngine.nextStreakCount(2, friday, fridayEvening, RepeatRule.WEEKDAYS, zone))
        assertEquals(3, EscalationEngine.nextStreakCount(2, friday, saturdayGrace, RepeatRule.WEEKDAYS, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(2, friday, sundayLate, RepeatRule.WEEKDAYS, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(7, friday, mondayLate, RepeatRule.WEEKDAYS, zone))
    }

    @Test
    fun nextStreakCountWeeklyAndCustomDaysAllowTwoDayGrace() {
        // Monday Dec 21, 2026 09:00 UTC
        val monday = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val earlySunday = ZonedDateTime.of(2026, 12, 20, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val wednesdayEnd = ZonedDateTime.of(2026, 12, 23, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val thursdayStart = ZonedDateTime.of(2026, 12, 24, 0, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(6, EscalationEngine.nextStreakCount(5, monday, earlySunday, RepeatRule.WEEKLY, zone))
        assertEquals(6, EscalationEngine.nextStreakCount(5, monday, wednesdayEnd, RepeatRule.WEEKLY, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(5, monday, thursdayStart, RepeatRule.WEEKLY, zone))

        assertEquals(4, EscalationEngine.nextStreakCount(3, monday, earlySunday, RepeatRule.CUSTOM_DAYS, zone))
        assertEquals(4, EscalationEngine.nextStreakCount(3, monday, wednesdayEnd, RepeatRule.CUSTOM_DAYS, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(3, monday, thursdayStart, RepeatRule.CUSTOM_DAYS, zone))
    }

    @Test
    fun nextStreakCountMonthlyAllowsFiveDayGraceAcrossMonthRollover() {
        // Jan 31, 2026 09:00 UTC -> +5 days is Feb 5, 2026
        val jan31 = ZonedDateTime.of(2026, 1, 31, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val jan30Early = ZonedDateTime.of(2026, 1, 30, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val feb5End = ZonedDateTime.of(2026, 2, 5, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val feb6Start = ZonedDateTime.of(2026, 2, 6, 0, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(7, EscalationEngine.nextStreakCount(6, jan31, jan30Early, RepeatRule.MONTHLY, zone))
        assertEquals(7, EscalationEngine.nextStreakCount(6, jan31, feb5End, RepeatRule.MONTHLY, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(6, jan31, feb6Start, RepeatRule.MONTHLY, zone))
    }

    @Test
    fun nextStreakCountHourly2UsesThreeHourWindow() {
        val scheduled = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val early = scheduled - 30 * 60_000L
        val exactBoundary = scheduled + 3L * 3_600_000L
        val justPastBoundary = exactBoundary + 1L
        val muchLater = scheduled + 10L * 3_600_000L

        assertEquals(5, EscalationEngine.nextStreakCount(4, scheduled, early, RepeatRule.HOURLY_2, zone))
        assertEquals(5, EscalationEngine.nextStreakCount(4, scheduled, scheduled, RepeatRule.HOURLY_2, zone))
        assertEquals(5, EscalationEngine.nextStreakCount(4, scheduled, exactBoundary, RepeatRule.HOURLY_2, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(4, scheduled, justPastBoundary, RepeatRule.HOURLY_2, zone))
        assertEquals(1, EscalationEngine.nextStreakCount(4, scheduled, muchLater, RepeatRule.HOURLY_2, zone))
    }

    @Test
    fun nextStreakCountRespectsProvidedTimeZone() {
        val ny = ZoneId.of("America/New_York")
        // Dec 21 22:00 EST (Dec 22 03:00 UTC)
        val scheduled = ZonedDateTime.of(2026, 12, 21, 22, 0, 0, 0, ny).toInstant().toEpochMilli()
        // Dec 22 22:30 EST -> local date is Dec 22 (within +1 day in NY)
        val nextEveningNy = ZonedDateTime.of(2026, 12, 22, 22, 30, 0, 0, ny).toInstant().toEpochMilli()
        // Dec 23 00:30 EST -> local date is Dec 23 (missed in NY)
        val pastGraceNy = ZonedDateTime.of(2026, 12, 23, 0, 30, 0, 0, ny).toInstant().toEpochMilli()

        assertEquals(4, EscalationEngine.nextStreakCount(3, scheduled, nextEveningNy, RepeatRule.DAILY, ny))
        assertEquals(1, EscalationEngine.nextStreakCount(3, scheduled, pastGraceNy, RepeatRule.DAILY, ny))
    }

    @Test
    fun v1ModelDefaultsPreserveBackwardCompatibility() {
        val defaultSettings = NudgeSettings()
        assertFalse(defaultSettings.hasCompletedOnboarding)

        val defaultReminder = Reminder(id = "r1", title = "Drink water", triggerAtMillis = 1_000L)
        assertEquals(0, defaultReminder.streakCount)
        assertEquals(0, defaultReminder.bestStreak)
        assertNull(defaultReminder.proofPhotoPath)
    }

    @Test
    fun customIntervalRecurrenceHandlesMinutesHoursDaysAndWeeks() {
        val base = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        // Every 45 minutes (on-time & overdue jump)
        val next45m = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = base,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = base + 60_000L,
            repeatIntervalValue = 45,
            repeatIntervalUnit = RepeatIntervalUnit.MINUTES
        )!!
        val next45mDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next45m), zone)
        assertEquals(8, next45mDt.hour)
        assertEquals(45, next45mDt.minute)

        val overdue45mNow = ZonedDateTime.of(2026, 12, 21, 10, 40, 0, 0, zone).toInstant().toEpochMilli()
        val nextOverdue45m = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = base,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = overdue45mNow,
            repeatIntervalValue = 45,
            repeatIntervalUnit = RepeatIntervalUnit.MINUTES
        )!!
        val nextOverdue45mDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextOverdue45m), zone)
        assertEquals(11, nextOverdue45mDt.hour)
        assertEquals(0, nextOverdue45mDt.minute)

        // Every 3 hours (overdue across a day preserves 3h cadence)
        val overdue3hNow = ZonedDateTime.of(2026, 12, 22, 10, 15, 0, 0, zone).toInstant().toEpochMilli()
        val next3h = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = base,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = overdue3hNow,
            repeatIntervalValue = 3,
            repeatIntervalUnit = RepeatIntervalUnit.HOURS
        )!!
        val next3hDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next3h), zone)
        assertEquals(22, next3hDt.dayOfMonth)
        assertEquals(11, next3hDt.hour)
        assertEquals(0, next3hDt.minute)

        // Every 3 days with anchor time preserved after snooze + overdue phase alignment
        val snoozedTrigger = ZonedDateTime.of(2026, 12, 21, 8, 25, 0, 0, zone).toInstant().toEpochMilli()
        val next3d = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = snoozedTrigger,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = snoozedTrigger + 60_000L,
            anchorTime = LocalTime.of(8, 0),
            repeatIntervalValue = 3,
            repeatIntervalUnit = RepeatIntervalUnit.DAYS
        )!!
        val next3dDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next3d), zone)
        assertEquals(24, next3dDt.dayOfMonth)
        assertEquals(8, next3dDt.hour)
        assertEquals(0, next3dDt.minute)

        // Overdue 3-day cadence from Dec 1 completed Dec 22 -> lands on Dec 25 (1 + 8*3 = 25)
        val dec1 = ZonedDateTime.of(2026, 12, 1, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec22Noon = ZonedDateTime.of(2026, 12, 22, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val overdue3d = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = dec1,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = dec22Noon,
            anchorTime = LocalTime.of(8, 0),
            repeatIntervalValue = 3,
            repeatIntervalUnit = RepeatIntervalUnit.DAYS
        )!!
        val overdue3dDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(overdue3d), zone)
        assertEquals(12, overdue3dDt.monthValue)
        assertEquals(25, overdue3dDt.dayOfMonth)
        assertEquals(8, overdue3dDt.hour)

        // Every 2 weeks preserves weekday & wall-clock anchor even after huge overdue gap
        val dec7Mon = ZonedDateTime.of(2026, 12, 7, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val jan10 = ZonedDateTime.of(2027, 1, 10, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val next2w = EscalationEngine.nextRecurrenceMillis(
            currentTriggerMillis = dec7Mon,
            rule = RepeatRule.CUSTOM_INTERVAL,
            zoneId = zone,
            nowMillis = jan10,
            anchorTime = LocalTime.of(9, 0),
            repeatIntervalValue = 2,
            repeatIntervalUnit = RepeatIntervalUnit.WEEKS
        )!!
        val next2wDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next2w), zone)
        // Dec 7 -> Dec 21 -> Jan 4 -> Jan 18 (Monday)
        assertEquals(2027, next2wDt.year)
        assertEquals(1, next2wDt.monthValue)
        assertEquals(18, next2wDt.dayOfMonth)
        assertEquals(DayOfWeek.MONDAY, next2wDt.dayOfWeek)
        assertEquals(9, next2wDt.hour)
    }

    @Test
    fun nextStreakCountCustomIntervalRespectsUnitGraceWindows() {
        val scheduled = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        // 30 minutes -> 45m grace
        assertEquals(
            4,
            EscalationEngine.nextStreakCount(
                3, scheduled, scheduled + 45 * 60_000L,
                RepeatRule.CUSTOM_INTERVAL, zone, 30, RepeatIntervalUnit.MINUTES
            )
        )
        assertEquals(
            1,
            EscalationEngine.nextStreakCount(
                3, scheduled, scheduled + 46 * 60_000L,
                RepeatRule.CUSTOM_INTERVAL, zone, 30, RepeatIntervalUnit.MINUTES
            )
        )

        // 3 hours -> 4.5h grace (270m)
        assertEquals(
            5,
            EscalationEngine.nextStreakCount(
                4, scheduled, scheduled + 270 * 60_000L,
                RepeatRule.CUSTOM_INTERVAL, zone, 3, RepeatIntervalUnit.HOURS
            )
        )
        assertEquals(
            1,
            EscalationEngine.nextStreakCount(
                4, scheduled, scheduled + 271 * 60_000L,
                RepeatRule.CUSTOM_INTERVAL, zone, 3, RepeatIntervalUnit.HOURS
            )
        )

        // 3 days -> +3 days grace (Dec 24 end ok, Dec 25 resets)
        val dec24End = ZonedDateTime.of(2026, 12, 24, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val dec25Start = ZonedDateTime.of(2026, 12, 25, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            6,
            EscalationEngine.nextStreakCount(
                5, scheduled, dec24End,
                RepeatRule.CUSTOM_INTERVAL, zone, 3, RepeatIntervalUnit.DAYS
            )
        )
        assertEquals(
            1,
            EscalationEngine.nextStreakCount(
                5, scheduled, dec25Start,
                RepeatRule.CUSTOM_INTERVAL, zone, 3, RepeatIntervalUnit.DAYS
            )
        )

        // 2 weeks -> +4 days grace (Dec 25 end ok, Dec 26 resets)
        val dec25End = ZonedDateTime.of(2026, 12, 25, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val dec26Start = ZonedDateTime.of(2026, 12, 26, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            7,
            EscalationEngine.nextStreakCount(
                6, scheduled, dec25End,
                RepeatRule.CUSTOM_INTERVAL, zone, 2, RepeatIntervalUnit.WEEKS
            )
        )
        assertEquals(
            1,
            EscalationEngine.nextStreakCount(
                6, scheduled, dec26Start,
                RepeatRule.CUSTOM_INTERVAL, zone, 2, RepeatIntervalUnit.WEEKS
            )
        )
    }

    @Test
    fun repeatIntervalDefaultsFormatLabelsCleanly() {
        assertEquals("Every minute", RepeatIntervalDefaults.formatCompact(1, RepeatIntervalUnit.MINUTES))
        assertEquals("Every 15m", RepeatIntervalDefaults.formatCompact(15, RepeatIntervalUnit.MINUTES))
        assertEquals("Every hour", RepeatIntervalDefaults.formatCompact(1, RepeatIntervalUnit.HOURS))
        assertEquals("Every 3h", RepeatIntervalDefaults.formatCompact(3, RepeatIntervalUnit.HOURS))
        assertEquals("Every day", RepeatIntervalDefaults.formatCompact(1, RepeatIntervalUnit.DAYS))
        assertEquals("Every 3 days", RepeatIntervalDefaults.formatCompact(3, RepeatIntervalUnit.DAYS))
        assertEquals("Every week", RepeatIntervalDefaults.formatCompact(1, RepeatIntervalUnit.WEEKS))
        assertEquals("Every 2 weeks", RepeatIntervalDefaults.formatCompact(2, RepeatIntervalUnit.WEEKS))

        assertEquals("Every 3 hours", RepeatIntervalDefaults.formatFull(3, RepeatIntervalUnit.HOURS))
        assertEquals("Every 15 minutes", RepeatIntervalDefaults.formatFull(15, RepeatIntervalUnit.MINUTES))
        assertEquals("Every week", RepeatIntervalDefaults.formatFull(1, RepeatIntervalUnit.WEEKS))
    }

    @Test
    fun rollbackStreakOnReopenDecrementsOrResetsCleanly() {
        // First completion (0 -> 1) reopened without sibling rolls back to 0 / best 0
        assertEquals(0 to 0, EscalationEngine.rollbackStreakOnReopen(1, 1, RepeatRule.WEEKLY, hasActiveRecurringSibling = false))

        // Ongoing streak at peak (4 / best 4) rolls back to 3 / best 3
        assertEquals(3 to 3, EscalationEngine.rollbackStreakOnReopen(4, 4, RepeatRule.DAILY, hasActiveRecurringSibling = false))

        // Ongoing streak below historical best (2 / best 7) preserves historical best 7
        assertEquals(1 to 7, EscalationEngine.rollbackStreakOnReopen(2, 7, RepeatRule.DAILY, hasActiveRecurringSibling = false))

        // Already at 0 never goes negative and preserves prior best
        assertEquals(0 to 3, EscalationEngine.rollbackStreakOnReopen(0, 3, RepeatRule.DAILY, hasActiveRecurringSibling = false))

        // Reopening when active recurring sibling already exists resets streak to 0
        assertEquals(0 to 0, EscalationEngine.rollbackStreakOnReopen(1, 1, RepeatRule.WEEKLY, hasActiveRecurringSibling = true))
        assertEquals(0 to 5, EscalationEngine.rollbackStreakOnReopen(3, 5, RepeatRule.DAILY, hasActiveRecurringSibling = true))

        // Non-repeating reminder stays at 0
        assertEquals(0 to 0, EscalationEngine.rollbackStreakOnReopen(0, 0, RepeatRule.NONE, hasActiveRecurringSibling = false))
    }

    @Test
    fun planReopenRemovesUntouchedSpawnedNextAndRestoresOriginalRecurringReminder() {
        val now = ZonedDateTime.of(2026, 12, 22, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
        val originalTrigger = ZonedDateTime.of(2026, 12, 27, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextTrigger = ZonedDateTime.of(2027, 1, 3, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        val completed = Reminder(
            id = "orig-1",
            title = "Take vitamin D",
            triggerAtMillis = originalTrigger,
            repeatRule = RepeatRule.WEEKLY,
            isCompleted = true,
            completedAtMillis = now - 5_000L,
            streakCount = 1,
            bestStreak = 1,
            spawnedNextId = "spawn-2",
            preCompleteStreakCount = 0,
            preCompleteBestStreak = 0
        )
        val spawned = Reminder(
            id = "spawn-2",
            title = "Take vitamin D",
            triggerAtMillis = nextTrigger,
            repeatRule = RepeatRule.WEEKLY,
            isCompleted = false,
            createdAtMillis = now - 5_000L,
            streakCount = 1,
            bestStreak = 1
        )

        val plan = EscalationEngine.planReopen(completed, listOf(completed, spawned), nowMillis = now)!!
        assertEquals("spawn-2", plan.removedSpawnedId)
        assertFalse(plan.reopened.isCompleted)
        assertNull(plan.reopened.completedAtMillis)
        assertEquals(RepeatRule.WEEKLY, plan.reopened.repeatRule)
        assertEquals(originalTrigger, plan.reopened.triggerAtMillis)
        assertEquals(0, plan.reopened.streakCount)
        assertEquals(0, plan.reopened.bestStreak)
        assertNull(plan.reopened.spawnedNextId)
        assertNull(plan.reopened.preCompleteStreakCount)
        assertNull(plan.reopened.preCompleteBestStreak)
    }

    @Test
    fun planReopenRestoresExactPreCompleteStreakEvenAfterOverdueReset() {
        val now = ZonedDateTime.of(2026, 12, 25, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val pastTrigger = ZonedDateTime.of(2026, 12, 21, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextTrigger = ZonedDateTime.of(2026, 12, 26, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        val completed = Reminder(
            id = "daily-1",
            title = "Stretch",
            triggerAtMillis = pastTrigger,
            repeatRule = RepeatRule.DAILY,
            isCompleted = true,
            completedAtMillis = now - 2_000L,
            streakCount = 1,
            bestStreak = 5,
            spawnedNextId = "daily-2",
            preCompleteStreakCount = 5,
            preCompleteBestStreak = 5
        )
        val spawned = Reminder(
            id = "daily-2",
            title = "Stretch",
            triggerAtMillis = nextTrigger,
            repeatRule = RepeatRule.DAILY,
            isCompleted = false,
            createdAtMillis = now - 2_000L,
            streakCount = 1,
            bestStreak = 5
        )

        val plan = EscalationEngine.planReopen(completed, listOf(completed, spawned), nowMillis = now)!!
        assertEquals("daily-2", plan.removedSpawnedId)
        assertEquals(RepeatRule.DAILY, plan.reopened.repeatRule)
        assertEquals(5, plan.reopened.streakCount)
        assertEquals(5, plan.reopened.bestStreak)
        // Past trigger bumps forward 30m so it doesn't fire immediately
        assertEquals(now + 30 * 60_000L, plan.reopened.triggerAtMillis)
    }

    @Test
    fun planReopenMatchesLegacyCompletedReminderWithoutSpawnedNextIdByTimestamp() {
        val completedAt = ZonedDateTime.of(2026, 12, 22, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val now = completedAt + 60_000L
        val originalTrigger = ZonedDateTime.of(2026, 12, 23, 19, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextTrigger = ZonedDateTime.of(2026, 12, 24, 19, 0, 0, 0, zone).toInstant().toEpochMilli()

        val legacyCompleted = Reminder(
            id = "legacy-1",
            title = "Protein shake",
            triggerAtMillis = originalTrigger,
            repeatRule = RepeatRule.DAILY,
            isCompleted = true,
            completedAtMillis = completedAt,
            streakCount = 1,
            bestStreak = 1,
            spawnedNextId = null,
            preCompleteStreakCount = null,
            preCompleteBestStreak = null
        )
        val legacySpawned = Reminder(
            id = "legacy-2",
            title = "Protein shake",
            triggerAtMillis = nextTrigger,
            repeatRule = RepeatRule.DAILY,
            isCompleted = false,
            createdAtMillis = completedAt,
            streakCount = 1,
            bestStreak = 1
        )

        val plan = EscalationEngine.planReopen(legacyCompleted, listOf(legacyCompleted, legacySpawned), nowMillis = now)!!
        assertEquals("legacy-2", plan.removedSpawnedId)
        assertEquals(RepeatRule.DAILY, plan.reopened.repeatRule)
        assertEquals(0, plan.reopened.streakCount)
        assertEquals(0, plan.reopened.bestStreak)
    }

    @Test
    fun planReopenPreservesTouchedOrCompletedSpawnedOccurrenceAndPreventsDuplicateChain() {
        val now = ZonedDateTime.of(2026, 12, 22, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
        val originalTrigger = ZonedDateTime.of(2026, 12, 23, 19, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextTrigger = ZonedDateTime.of(2026, 12, 24, 19, 0, 0, 0, zone).toInstant().toEpochMilli()

        val completed = Reminder(
            id = "c-1",
            title = "Drink water",
            triggerAtMillis = originalTrigger,
            repeatRule = RepeatRule.CUSTOM_INTERVAL,
            repeatIntervalValue = 3,
            repeatIntervalUnit = RepeatIntervalUnit.HOURS,
            isCompleted = true,
            completedAtMillis = now - 5_000L,
            streakCount = 2,
            bestStreak = 2,
            spawnedNextId = "c-2",
            preCompleteStreakCount = 1,
            preCompleteBestStreak = 1
        )

        // If spawned next was snoozed by the user, do NOT remove it; reopen as one-off (NONE, streak 0)
        val snoozedSpawned = Reminder(
            id = "c-2",
            title = "Drink water",
            triggerAtMillis = nextTrigger,
            repeatRule = RepeatRule.CUSTOM_INTERVAL,
            repeatIntervalValue = 3,
            repeatIntervalUnit = RepeatIntervalUnit.HOURS,
            isCompleted = false,
            snoozeCount = 1,
            createdAtMillis = now - 5_000L,
            streakCount = 2,
            bestStreak = 2
        )
        val planSnoozed = EscalationEngine.planReopen(completed, listOf(completed, snoozedSpawned), nowMillis = now)!!
        assertNull(planSnoozed.removedSpawnedId)
        assertEquals(RepeatRule.NONE, planSnoozed.reopened.repeatRule)
        assertEquals(0, planSnoozed.reopened.streakCount)

        // If spawned next was edited (note changed), do NOT remove it
        val editedSpawned = snoozedSpawned.copy(snoozeCount = 0, note = "Add electrolytes")
        val planEdited = EscalationEngine.planReopen(completed, listOf(completed, editedSpawned), nowMillis = now)!!
        assertNull(planEdited.removedSpawnedId)
        assertEquals(RepeatRule.NONE, planEdited.reopened.repeatRule)
        assertEquals(0, planEdited.reopened.streakCount)

        // If spawned next was already completed AND a third occurrence is active, do NOT remove either
        val completedSpawned = snoozedSpawned.copy(snoozeCount = 0, isCompleted = true, completedAtMillis = now - 1_000L)
        val activeThird = snoozedSpawned.copy(id = "c-3", snoozeCount = 0, streakCount = 3, bestStreak = 3)
        val planChain = EscalationEngine.planReopen(
            completed,
            listOf(completed, completedSpawned, activeThird),
            nowMillis = now
        )!!
        assertNull(planChain.removedSpawnedId)
        assertEquals(RepeatRule.NONE, planChain.reopened.repeatRule)
        assertEquals(0, planChain.reopened.streakCount)
    }

    @Test
    fun shouldConfirmEarlyCompletionTargetsOnlyActiveUpcomingDates() {
        val now = ZonedDateTime.of(2026, 12, 22, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val earlierToday = ZonedDateTime.of(2026, 12, 22, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val laterToday = ZonedDateTime.of(2026, 12, 22, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val tomorrowStart = ZonedDateTime.of(2026, 12, 23, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val nextWeek = ZonedDateTime.of(2026, 12, 27, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertFalse(
            EscalationEngine.shouldConfirmEarlyCompletion(
                Reminder(id = "1", title = "Past", triggerAtMillis = earlierToday),
                nowMillis = now,
                zoneId = zone
            )
        )
        assertFalse(
            EscalationEngine.shouldConfirmEarlyCompletion(
                Reminder(id = "2", title = "Later today", triggerAtMillis = laterToday),
                nowMillis = now,
                zoneId = zone
            )
        )
        assertTrue(
            EscalationEngine.shouldConfirmEarlyCompletion(
                Reminder(id = "3", title = "Tomorrow", triggerAtMillis = tomorrowStart),
                nowMillis = now,
                zoneId = zone
            )
        )
        assertTrue(
            EscalationEngine.shouldConfirmEarlyCompletion(
                Reminder(id = "4", title = "Take vitamin D", triggerAtMillis = nextWeek),
                nowMillis = now,
                zoneId = zone
            )
        )
        // Already completed items on the Done tab never prompt for early completion
        assertFalse(
            EscalationEngine.shouldConfirmEarlyCompletion(
                Reminder(id = "5", title = "Done future", triggerAtMillis = nextWeek, isCompleted = true),
                nowMillis = now,
                zoneId = zone
            )
        )
    }

    @Test
    fun noteProofValidationDefaultsAndEscalationRulesWorkCleanly() {
        assertFalse(NoteProofDefaults.isValidNote(""))
        assertFalse(NoteProofDefaults.isValidNote("     "))
        assertFalse(NoteProofDefaults.isValidNote("abcd"))
        assertFalse(NoteProofDefaults.isValidNote("  abcd  "))
        assertTrue(NoteProofDefaults.isValidNote("abcde"))
        assertTrue(NoteProofDefaults.isValidNote("  Done!  "))

        assertEquals("Finished chapter 3", NoteProofDefaults.normalizeNote("  Finished chapter 3  "))
        assertEquals(
            NoteProofDefaults.MAX_LENGTH,
            NoteProofDefaults.normalizeNote("a".repeat(NoteProofDefaults.MAX_LENGTH + 50)).length
        )

        assertEquals(NoteProofDefaults.DEFAULT_PROMPT, NoteProofDefaults.effectivePrompt(""))
        assertEquals(NoteProofDefaults.DEFAULT_PROMPT, NoteProofDefaults.effectivePrompt("   "))
        assertEquals("What's your top priority?", NoteProofDefaults.effectivePrompt("  What's your top priority?  "))

        assertEquals(EscalationEngine.STAGE_FOLLOW_UP, EscalationEngine.initialStage(UrgencyLevel.CALM, ProofType.NOTE))
        assertEquals(EscalationEngine.STAGE_URGENT_ALERT, EscalationEngine.initialStage(UrgencyLevel.URGENT, ProofType.NOTE))
        assertTrue(EscalationEngine.shouldLaunchFullScreen(0, UrgencyLevel.URGENT, ProofType.NOTE))

        // Editing proofNotePrompt on a spawned next occurrence treats it as touched on reopen
        val now = ZonedDateTime.of(2026, 12, 22, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
        val orig = Reminder(
            id = "n-1",
            title = "Reflect",
            triggerAtMillis = now + 3_600_000L,
            repeatRule = RepeatRule.DAILY,
            proofType = ProofType.NOTE,
            isCompleted = true,
            completedAtMillis = now - 1_000L,
            streakCount = 1,
            bestStreak = 1,
            spawnedNextId = "n-2",
            preCompleteStreakCount = 0,
            preCompleteBestStreak = 0
        )
        val editedPromptNext = Reminder(
            id = "n-2",
            title = "Reflect",
            triggerAtMillis = now + 90_000_000L,
            repeatRule = RepeatRule.DAILY,
            proofType = ProofType.NOTE,
            proofNotePrompt = "Write 1 win from today",
            isCompleted = false,
            createdAtMillis = now - 1_000L,
            streakCount = 1,
            bestStreak = 1
        )
        val plan = EscalationEngine.planReopen(orig, listOf(orig, editedPromptNext), nowMillis = now)!!
        assertNull(plan.removedSpawnedId)
        assertEquals(RepeatRule.NONE, plan.reopened.repeatRule)
    }
}
