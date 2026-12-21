package com.nudge.reminders.domain

import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class NaturalLanguageParserTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    // Monday, December 21, 2026 at 10:00 AM UTC
    private val fixedNow: ZonedDateTime = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, zone)

    @Test
    fun parsesDailyMorningPhotoReminder() {
        val result = NaturalLanguageParser.parse(
            "Take vitamin D every morning at 8am photo",
            fixedNow
        )
        assertEquals("Take vitamin D", result.title)
        assertEquals(RepeatRule.DAILY, result.repeatRule)
        assertEquals(ProofType.PHOTO, result.proofType)
        assertEquals(UrgencyLevel.CALM, result.urgency)

        val scheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(result.triggerAtMillis), zone)
        // 8am already passed at 10am, so should move to tomorrow 8:00 AM
        assertEquals(22, scheduled.dayOfMonth)
        assertEquals(8, scheduled.hour)
        assertEquals(0, scheduled.minute)
    }

    @Test
    fun parsesRelativeMinutesAndCustomStepCount() {
        val result = NaturalLanguageParser.parse(
            "Stretch in 20 mins walk 25 steps",
            fixedNow
        )
        assertEquals(ProofType.STEPS, result.proofType)
        assertEquals(25, result.requiredSteps)
        val scheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(result.triggerAtMillis), zone)
        assertEquals(10, scheduled.hour)
        assertEquals(20, scheduled.minute)
    }

    @Test
    fun parsesTomorrowUrgentClockTime() {
        val result = NaturalLanguageParser.parse(
            "Pay electricity bill tomorrow 6pm urgent",
            fixedNow
        )
        assertEquals("Pay electricity bill", result.title)
        assertEquals(UrgencyLevel.URGENT, result.urgency)
        assertEquals(ProofType.NONE, result.proofType)

        val scheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(result.triggerAtMillis), zone)
        assertEquals(22, scheduled.dayOfMonth)
        assertEquals(18, scheduled.hour)
        assertEquals(0, scheduled.minute)
    }

    @Test
    fun parsesCompoundRelativeOffsetAndNfcProof() {
        val result = NaturalLanguageParser.parse(
            "Lock front door in 1h 30m nfc tag",
            fixedNow
        )
        assertEquals(ProofType.NFC, result.proofType)
        val scheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(result.triggerAtMillis), zone)
        assertEquals(11, scheduled.hour)
        assertEquals(30, scheduled.minute)
    }

    @Test
    fun defaultsCleanlyWhenNoTimeProvided() {
        val result = NaturalLanguageParser.parse("Call mom", fixedNow)
        assertEquals("Call mom", result.title)
        assertTrue(result.triggerAtMillis > fixedNow.toInstant().toEpochMilli())
    }
}
