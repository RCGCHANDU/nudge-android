package com.nudge.reminders.domain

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
    fun followUpDelaysStopAtMaxStage() {
        assertEquals(15L, EscalationEngine.nextFollowUpDelayMinutes(0, UrgencyLevel.CALM))
        assertEquals(5L, EscalationEngine.nextFollowUpDelayMinutes(1, UrgencyLevel.URGENT))
        assertNull(EscalationEngine.nextFollowUpDelayMinutes(2, UrgencyLevel.URGENT))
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
    }
}
