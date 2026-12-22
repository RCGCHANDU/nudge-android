package com.nudge.reminders.domain

import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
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
        assertEquals("Stretch", result.title)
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
        assertEquals("Lock front door", result.title)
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

    @Test
    fun parsesVoiceDottedAmPmFormats() {
        val pmResult = NaturalLanguageParser.parse("Pay bill tomorrow at 6 p.m.", fixedNow)
        assertEquals("Pay bill", pmResult.title)
        val pmScheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(pmResult.triggerAtMillis), zone)
        assertEquals(22, pmScheduled.dayOfMonth)
        assertEquals(18, pmScheduled.hour)
        assertEquals(0, pmScheduled.minute)

        val amResult = NaturalLanguageParser.parse("Take meds at 8:30 a.m.", fixedNow)
        assertEquals("Take meds", amResult.title)
        val amScheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(amResult.triggerAtMillis), zone)
        assertEquals(22, amScheduled.dayOfMonth)
        assertEquals(8, amScheduled.hour)
        assertEquals(30, amScheduled.minute)
    }

    @Test
    fun appliesPartOfDayHintsToBareHours() {
        val tonight = NaturalLanguageParser.parse("Dinner tonight at 8", fixedNow)
        assertEquals("Dinner", tonight.title)
        val tonightDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(tonight.triggerAtMillis), zone)
        assertEquals(21, tonightDt.dayOfMonth)
        assertEquals(20, tonightDt.hour)
        assertEquals(0, tonightDt.minute)

        val afternoon = NaturalLanguageParser.parse("Meeting tomorrow afternoon at 3", fixedNow)
        assertEquals("Meeting", afternoon.title)
        val afternoonDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(afternoon.triggerAtMillis), zone)
        assertEquals(22, afternoonDt.dayOfMonth)
        assertEquals(15, afternoonDt.hour)
        assertEquals(0, afternoonDt.minute)

        val everyNight = NaturalLanguageParser.parse("Lock door every night at 10", fixedNow)
        assertEquals("Lock door", everyNight.title)
        assertEquals(RepeatRule.DAILY, everyNight.repeatRule)
        val nightDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(everyNight.triggerAtMillis), zone)
        assertEquals(21, nightDt.dayOfMonth)
        assertEquals(22, nightDt.hour)
        assertEquals(0, nightDt.minute)
    }

    @Test
    fun advancesPastExplicitDateAndTimeIntoFuture() {
        val todayPast = NaturalLanguageParser.parse("Call mom today at 8am", fixedNow)
        assertEquals("Call mom", todayPast.title)
        val todayPastDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(todayPast.triggerAtMillis), zone)
        assertEquals(22, todayPastDt.dayOfMonth)
        assertEquals(8, todayPastDt.hour)

        val tonightMidnight = NaturalLanguageParser.parse("Lock door tonight at midnight", fixedNow)
        assertEquals("Lock door", tonightMidnight.title)
        val midnightDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(tonightMidnight.triggerAtMillis), zone)
        assertEquals(22, midnightDt.dayOfMonth)
        assertEquals(0, midnightDt.hour)
        assertEquals(0, midnightDt.minute)

        val pastMonday = NaturalLanguageParser.parse("Call doctor Monday at 8am", fixedNow)
        assertEquals("Call doctor", pastMonday.title)
        val pastMondayDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(pastMonday.triggerAtMillis), zone)
        assertEquals(DayOfWeek.MONDAY, pastMondayDt.dayOfWeek)
        assertEquals(28, pastMondayDt.dayOfMonth)
        assertEquals(8, pastMondayDt.hour)

        val everyMondayPast9 = NaturalLanguageParser.parse("Take out trash every Monday", fixedNow)
        assertEquals("Take out trash", everyMondayPast9.title)
        assertEquals(RepeatRule.WEEKLY, everyMondayPast9.repeatRule)
        val everyMonDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(everyMondayPast9.triggerAtMillis), zone)
        assertEquals(DayOfWeek.MONDAY, everyMonDt.dayOfWeek)
        assertEquals(28, everyMonDt.dayOfMonth)
        assertEquals(9, everyMonDt.hour)
    }

    @Test
    fun doesNotHijackOrdinaryWordsForProofOrUrgency() {
        val walkDogs = NaturalLanguageParser.parse("Walk 2 dogs at 6pm", fixedNow)
        assertEquals("Walk 2 dogs", walkDogs.title)
        assertEquals(ProofType.NONE, walkDogs.proofType)

        val walkTheDog = NaturalLanguageParser.parse("Walk the dog at 6pm", fixedNow)
        assertEquals("Walk the dog", walkTheDog.title)
        assertEquals(ProofType.NONE, walkTheDog.proofType)

        val reviewSteps = NaturalLanguageParser.parse("Review next steps at 4pm", fixedNow)
        assertEquals("Review next steps", reviewSteps.title)
        assertEquals(ProofType.NONE, reviewSteps.proofType)

        val getUp = NaturalLanguageParser.parse("Get up at 7am", fixedNow)
        assertEquals("Get up", getUp.title)
        assertEquals(ProofType.NONE, getUp.proofType)

        val cameraRepair = NaturalLanguageParser.parse("Pick up camera from repair", fixedNow)
        assertEquals("Pick up camera from repair", cameraRepair.title)
        assertEquals(ProofType.NONE, cameraRepair.proofType)

        val takePicture = NaturalLanguageParser.parse("Take a picture at 6pm", fixedNow)
        assertEquals("Take a picture", takePicture.title)
        assertEquals(ProofType.NONE, takePicture.proofType)

        val takePhoto = NaturalLanguageParser.parse("Take a photo", fixedNow)
        assertEquals("Take a photo", takePhoto.title)
        assertEquals(ProofType.NONE, takePhoto.proofType)

        val urgentCare = NaturalLanguageParser.parse("Go to urgent care at 3pm", fixedNow)
        assertEquals("Go to urgent care", urgentCare.title)
        assertEquals(UrgencyLevel.CALM, urgentCare.urgency)
    }

    @Test
    fun parsesExplicitProofPhrasesClampsLargeStepsAndStripsDontForgetTo() {
        val largeSteps = NaturalLanguageParser.parse("Walk 1000 steps at 6pm", fixedNow)
        assertEquals(ProofType.STEPS, largeSteps.proofType)
        assertEquals(500, largeSteps.requiredSteps)

        val stepProof = NaturalLanguageParser.parse("Stretch in 10 mins step proof", fixedNow)
        assertEquals("Stretch", stepProof.title)
        assertEquals(ProofType.STEPS, stepProof.proofType)
        assertEquals(15, stepProof.requiredSteps)

        val photoProof = NaturalLanguageParser.parse("Turn off stove in 20m photo proof", fixedNow)
        assertEquals("Turn off stove", photoProof.title)
        assertEquals(ProofType.PHOTO, photoProof.proofType)

        val withPicture = NaturalLanguageParser.parse("Lock door at 9pm with a picture", fixedNow)
        assertEquals("Lock door", withPicture.title)
        assertEquals(ProofType.PHOTO, withPicture.proofType)

        val snapPic = NaturalLanguageParser.parse("Check oven at 8pm snap a pic", fixedNow)
        assertEquals("Check oven", snapPic.title)
        assertEquals(ProofType.PHOTO, snapPic.proofType)

        val dontForget = NaturalLanguageParser.parse("Don't forget to call mom at 5pm", fixedNow)
        assertEquals("Call mom", dontForget.title)
        assertEquals(UrgencyLevel.URGENT, dontForget.urgency)
    }

    @Test
    fun handlesHyphenatedPlacesInvalidFirstTimeAndPhrasalVerbs() {
        val sevenEleven = NaturalLanguageParser.parse("Stop at 7-Eleven at 6pm", fixedNow)
        assertEquals("Stop at 7-Eleven", sevenEleven.title)
        val sevenDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(sevenEleven.triggerAtMillis), zone)
        assertEquals(18, sevenDt.hour)
        assertEquals(0, sevenDt.minute)

        val invalidFirst = NaturalLanguageParser.parse("Meeting at 15pm actually at 6pm", fixedNow)
        val invalidDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(invalidFirst.triggerAtMillis), zone)
        assertEquals(18, invalidDt.hour)
        assertEquals(0, invalidDt.minute)

        assertEquals("Turn oven on", NaturalLanguageParser.parse("Turn oven on at 6pm", fixedNow).title)
        assertEquals("Check in", NaturalLanguageParser.parse("Check in at 5pm", fixedNow).title)
        assertEquals("Wake up", NaturalLanguageParser.parse("Wake up at 7am", fixedNow).title)
        assertEquals("Work out", NaturalLanguageParser.parse("Work out at 6pm", fixedNow).title)
    }

    @Test
    fun guardsHugeRelativeOffsetsAndPreservesSecondsOnShortTimers() {
        val overflowMin = NaturalLanguageParser.parse("Call mom in 99999999999999999999m", fixedNow)
        assertEquals("Call mom", overflowMin.title)
        assertTrue(overflowMin.triggerAtMillis > fixedNow.toInstant().toEpochMilli())

        val overflowHours = NaturalLanguageParser.parse("Call mom in 3000000000000h", fixedNow)
        assertEquals("Call mom", overflowHours.title)
        assertTrue(overflowHours.triggerAtMillis > fixedNow.toInstant().toEpochMilli())

        val at55Seconds = ZonedDateTime.of(2026, 12, 21, 10, 0, 55, 0, zone)
        val oneMin = NaturalLanguageParser.parse("Check timer in 1 min", at55Seconds)
        assertEquals(at55Seconds.plusMinutes(1).toInstant().toEpochMilli(), oneMin.triggerAtMillis)

        val zeroMin = NaturalLanguageParser.parse("Check timer in 0 mins", at55Seconds)
        assertTrue(zeroMin.triggerAtMillis >= at55Seconds.plusMinutes(1).toInstant().toEpochMilli())
    }

    @Test
    fun appliesWeekdaysSkipToRelativeTimeAndHandlesMultiWeekday() {
        // Saturday Dec 26, 2026 10:00 AM UTC
        val saturday = ZonedDateTime.of(2026, 12, 26, 10, 0, 0, 0, zone)
        val relWeekday = NaturalLanguageParser.parse("Stretch in 20 mins every weekday", saturday)
        assertEquals(RepeatRule.WEEKDAYS, relWeekday.repeatRule)
        val relDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(relWeekday.triggerAtMillis), zone)
        assertEquals(DayOfWeek.MONDAY, relDt.dayOfWeek)
        assertEquals(28, relDt.dayOfMonth)
        assertEquals(10, relDt.hour)
        assertEquals(20, relDt.minute)

        // Monday 10 AM: Monday 7am passed, so Wednesday 7am is soonest; title has no stray "and"
        val multiMonNow = NaturalLanguageParser.parse("Gym every Monday and Wednesday at 7am", fixedNow)
        assertEquals("Gym", multiMonNow.title)
        assertEquals(RepeatRule.CUSTOM_DAYS, multiMonNow.repeatRule)
        assertEquals(setOf(1, 3), multiMonNow.customDays)
        val wedDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(multiMonNow.triggerAtMillis), zone)
        assertEquals(DayOfWeek.WEDNESDAY, wedDt.dayOfWeek)
        assertEquals(23, wedDt.dayOfMonth)
        assertEquals(7, wedDt.hour)

        // Sunday 10 AM: Monday 7am is sooner than Wednesday 7am
        val sunday = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, zone)
        val multiSunNow = NaturalLanguageParser.parse("Gym every Monday and Wednesday at 7am", sunday)
        assertEquals("Gym", multiSunNow.title)
        assertEquals(RepeatRule.CUSTOM_DAYS, multiSunNow.repeatRule)
        assertEquals(setOf(1, 3), multiSunNow.customDays)
        val monDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(multiSunNow.triggerAtMillis), zone)
        assertEquals(DayOfWeek.MONDAY, monDt.dayOfWeek)
        assertEquals(21, monDt.dayOfMonth)
        assertEquals(7, monDt.hour)
    }

    @Test
    fun resolvesDstFallBackAmbiguousHourOnSameNight() {
        val ny = ZoneId.of("America/New_York")
        // Sunday Nov 1, 2026 at 1:15 AM EST (-05:00), after clocks fell back from 2:00 AM EDT
        val afterFallBack = ZonedDateTime.of(2026, 11, 1, 1, 15, 0, 0, ny).withLaterOffsetAtOverlap()
        assertEquals(ZoneOffset.ofHours(-5), afterFallBack.offset)

        val result = NaturalLanguageParser.parse("Check oven at 1:30am", afterFallBack)
        assertEquals("Check oven", result.title)
        val scheduled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(result.triggerAtMillis), ny)
        assertEquals(1, scheduled.dayOfMonth)
        assertEquals(1, scheduled.hour)
        assertEquals(30, scheduled.minute)
        assertEquals(ZoneOffset.ofHours(-5), scheduled.offset)
    }

    @Test
    fun parsesMonthlyRecurrencePhrases() {
        val monthly = NaturalLanguageParser.parse("Pay rent monthly at 9am", fixedNow)
        assertEquals("Pay rent", monthly.title)
        assertEquals(RepeatRule.MONTHLY, monthly.repeatRule)
        assertEquals(emptySet<Int>(), monthly.customDays)
        assertTrue(monthly.detectedHints.contains("Monthly"))
        val monthlyDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(monthly.triggerAtMillis), zone)
        // 9am passed at 10am -> tomorrow 9am
        assertEquals(22, monthlyDt.dayOfMonth)
        assertEquals(9, monthlyDt.hour)
        assertEquals(0, monthlyDt.minute)

        val everyMonth = NaturalLanguageParser.parse("Review budget every month at 6pm", fixedNow)
        assertEquals("Review budget", everyMonth.title)
        assertEquals(RepeatRule.MONTHLY, everyMonth.repeatRule)
        assertTrue(everyMonth.detectedHints.contains("Monthly"))
        val everyMonthDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(everyMonth.triggerAtMillis), zone)
        assertEquals(21, everyMonthDt.dayOfMonth)
        assertEquals(18, everyMonthDt.hour)
    }

    @Test
    fun parsesAbbreviatedMultiDayCustomPatternsWithoutHijackingOrdinaryWords() {
        val monWedFri = NaturalLanguageParser.parse("Yoga every Mon, Wed, Fri at 6pm", fixedNow)
        assertEquals("Yoga", monWedFri.title)
        assertEquals(RepeatRule.CUSTOM_DAYS, monWedFri.repeatRule)
        assertEquals(setOf(1, 3, 5), monWedFri.customDays)
        val monDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(monWedFri.triggerAtMillis), zone)
        assertEquals(DayOfWeek.MONDAY, monDt.dayOfWeek)
        assertEquals(21, monDt.dayOfMonth)
        assertEquals(18, monDt.hour)

        val tueThu = NaturalLanguageParser.parse("Standup every Tue and Thu at 9:30am", fixedNow)
        assertEquals("Standup", tueThu.title)
        assertEquals(RepeatRule.CUSTOM_DAYS, tueThu.repeatRule)
        assertEquals(setOf(2, 4), tueThu.customDays)
        val tueDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(tueThu.triggerAtMillis), zone)
        assertEquals(DayOfWeek.TUESDAY, tueDt.dayOfWeek)
        assertEquals(22, tueDt.dayOfMonth)
        assertEquals(9, tueDt.hour)
        assertEquals(30, tueDt.minute)

        val singleAbbrev = NaturalLanguageParser.parse("Take out trash every Mon at 8pm", fixedNow)
        assertEquals("Take out trash", singleAbbrev.title)
        assertEquals(RepeatRule.WEEKLY, singleAbbrev.repeatRule)
        assertEquals(emptySet<Int>(), singleAbbrev.customDays)

        // Ordinary words "sun" / "SAT" outside "every ..." must not be misread as weekdays
        val sunCream = NaturalLanguageParser.parse("Buy sun cream at 3pm", fixedNow)
        assertEquals("Buy sun cream", sunCream.title)
        assertEquals(RepeatRule.NONE, sunCream.repeatRule)
        val sunCreamDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(sunCream.triggerAtMillis), zone)
        assertEquals(21, sunCreamDt.dayOfMonth)
        assertEquals(15, sunCreamDt.hour)

        val satPrep = NaturalLanguageParser.parse("Take SAT prep at 4pm", fixedNow)
        assertEquals("Take SAT prep", satPrep.title)
        assertEquals(RepeatRule.NONE, satPrep.repeatRule)
        val satPrepDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(satPrep.triggerAtMillis), zone)
        assertEquals(21, satPrepDt.dayOfMonth)
        assertEquals(16, satPrepDt.hour)
    }

    @Test
    fun parsesCustomRepeatingIntervalsForMinutesHoursDaysAndWeeks() {
        val every15Mins = NaturalLanguageParser.parse("Check posture every 15 minutes", fixedNow)
        assertEquals("Check posture", every15Mins.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, every15Mins.repeatRule)
        assertEquals(15, every15Mins.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.MINUTES, every15Mins.repeatIntervalUnit)
        assertTrue(every15Mins.detectedHints.contains("Every 15m"))
        assertEquals(fixedNow.plusMinutes(15).toInstant().toEpochMilli(), every15Mins.triggerAtMillis)

        val every3Hours = NaturalLanguageParser.parse("Drink water every 3 hours", fixedNow)
        assertEquals("Drink water", every3Hours.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, every3Hours.repeatRule)
        assertEquals(3, every3Hours.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.HOURS, every3Hours.repeatIntervalUnit)
        assertTrue(every3Hours.detectedHints.contains("Every 3h"))
        assertEquals(fixedNow.plusHours(3).toInstant().toEpochMilli(), every3Hours.triggerAtMillis)

        val every2Hours = NaturalLanguageParser.parse("Take eye break every 2h", fixedNow)
        assertEquals("Take eye break", every2Hours.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, every2Hours.repeatRule)
        assertEquals(2, every2Hours.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.HOURS, every2Hours.repeatIntervalUnit)
        assertEquals(fixedNow.plusHours(2).toInstant().toEpochMilli(), every2Hours.triggerAtMillis)

        val every3DaysAt8 = NaturalLanguageParser.parse("Water plants every 3 days at 8am", fixedNow)
        assertEquals("Water plants", every3DaysAt8.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, every3DaysAt8.repeatRule)
        assertEquals(3, every3DaysAt8.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.DAYS, every3DaysAt8.repeatIntervalUnit)
        assertTrue(every3DaysAt8.detectedHints.contains("Every 3 days"))
        val plantsDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(every3DaysAt8.triggerAtMillis), zone)
        assertEquals(22, plantsDt.dayOfMonth)
        assertEquals(8, plantsDt.hour)

        val every2Weeks = NaturalLanguageParser.parse("Change bedsheets every 2 weeks at 6pm", fixedNow)
        assertEquals("Change bedsheets", every2Weeks.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, every2Weeks.repeatRule)
        assertEquals(2, every2Weeks.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.WEEKS, every2Weeks.repeatIntervalUnit)
        assertTrue(every2Weeks.detectedHints.contains("Every 2 weeks"))
        val sheetsDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(every2Weeks.triggerAtMillis), zone)
        assertEquals(21, sheetsDt.dayOfMonth)
        assertEquals(18, sheetsDt.hour)
    }

    @Test
    fun parsesSpokenAndShorthandCustomIntervalsAndClampsExtremes() {
        val otherDay = NaturalLanguageParser.parse("Run every other day at 7am", fixedNow)
        assertEquals("Run", otherDay.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, otherDay.repeatRule)
        assertEquals(2, otherDay.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.DAYS, otherDay.repeatIntervalUnit)

        val biweekly = NaturalLanguageParser.parse("Pay cleaner biweekly Friday at 5pm", fixedNow)
        assertEquals("Pay cleaner", biweekly.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, biweekly.repeatRule)
        assertEquals(2, biweekly.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.WEEKS, biweekly.repeatIntervalUnit)
        val cleanerDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(biweekly.triggerAtMillis), zone)
        assertEquals(DayOfWeek.FRIDAY, cleanerDt.dayOfWeek)
        assertEquals(17, cleanerDt.hour)

        val hourly = NaturalLanguageParser.parse("Stand up hourly", fixedNow)
        assertEquals("Stand up", hourly.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, hourly.repeatRule)
        assertEquals(1, hourly.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.HOURS, hourly.repeatIntervalUnit)
        assertEquals(fixedNow.plusHours(1).toInstant().toEpochMilli(), hourly.triggerAtMillis)

        val halfHour = NaturalLanguageParser.parse("Rest eyes every half hour", fixedNow)
        assertEquals("Rest eyes", halfHour.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, halfHour.repeatRule)
        assertEquals(30, halfHour.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.MINUTES, halfHour.repeatIntervalUnit)
        assertEquals(fixedNow.plusMinutes(30).toInstant().toEpochMilli(), halfHour.triggerAtMillis)

        val wordNumbers = NaturalLanguageParser.parse("Take pills every three hours at 2pm", fixedNow)
        assertEquals("Take pills", wordNumbers.title)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, wordNumbers.repeatRule)
        assertEquals(3, wordNumbers.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.HOURS, wordNumbers.repeatIntervalUnit)
        val pillsDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(wordNumbers.triggerAtMillis), zone)
        assertEquals(14, pillsDt.hour)

        val clampedHigh = NaturalLanguageParser.parse("Backup every 99999 days", fixedNow)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, clampedHigh.repeatRule)
        assertEquals(RepeatIntervalDefaults.MAX_VALUE, clampedHigh.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.DAYS, clampedHigh.repeatIntervalUnit)

        val clampedZero = NaturalLanguageParser.parse("Check oven every 0 minutes", fixedNow)
        assertEquals(RepeatRule.CUSTOM_INTERVAL, clampedZero.repeatRule)
        assertEquals(RepeatIntervalDefaults.MIN_VALUE, clampedZero.repeatIntervalValue)
        assertEquals(RepeatIntervalUnit.MINUTES, clampedZero.repeatIntervalUnit)

        // Make sure "every 3 months" doesn't mis-match the single-letter "m" unit
        val threeMonths = NaturalLanguageParser.parse("Replace filter every 3 months at 9am", fixedNow)
        assertEquals(RepeatRule.NONE, threeMonths.repeatRule)
    }

    @Test
    fun parsesOneWordEverydayAsDaily() {
        val proteinShake = NaturalLanguageParser.parse("Protein shake everyday at 7pm urgent photo", fixedNow)
        assertEquals("Protein shake", proteinShake.title)
        assertEquals(RepeatRule.DAILY, proteinShake.repeatRule)
        assertEquals(UrgencyLevel.URGENT, proteinShake.urgency)
        assertEquals(ProofType.PHOTO, proteinShake.proofType)
        assertTrue(proteinShake.detectedHints.contains("Daily"))
        val shakeDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(proteinShake.triggerAtMillis), zone)
        assertEquals(21, shakeDt.dayOfMonth)
        assertEquals(19, shakeDt.hour)
        assertEquals(0, shakeDt.minute)

        val capitalized = NaturalLanguageParser.parse("Stretch Everyday at 8am", fixedNow)
        assertEquals("Stretch", capitalized.title)
        assertEquals(RepeatRule.DAILY, capitalized.repeatRule)
    }

    @Test
    fun parsesExplicitNoteProofPhrasesWithoutHijackingOrdinaryWords() {
        val withNoteProof = NaturalLanguageParser.parse("Finish report at 6pm with note proof", fixedNow)
        assertEquals("Finish report", withNoteProof.title)
        assertEquals(ProofType.NOTE, withNoteProof.proofType)
        assertTrue(withNoteProof.detectedHints.contains("Note proof"))

        val typeProof = NaturalLanguageParser.parse("Journal tonight type proof", fixedNow)
        assertEquals("Journal", typeProof.title)
        assertEquals(ProofType.NOTE, typeProof.proofType)

        val withTypeProof = NaturalLanguageParser.parse("Daily reflection at 9pm with type proof", fixedNow)
        assertEquals("Reflection", withTypeProof.title)
        assertEquals(RepeatRule.DAILY, withTypeProof.repeatRule)
        assertEquals(ProofType.NOTE, withTypeProof.proofType)

        val noteProof = NaturalLanguageParser.parse("Wrap up work at 5pm note proof", fixedNow)
        assertEquals("Wrap up work", noteProof.title)
        assertEquals(ProofType.NOTE, noteProof.proofType)

        val proofNote = NaturalLanguageParser.parse("Study chapter 4 at 4pm with a proof note", fixedNow)
        assertEquals("Study chapter 4", proofNote.title)
        assertEquals(ProofType.NOTE, proofNote.proofType)

        // Ordinary uses of "note", "notes", "type" must NOT trigger Note proof
        val writeNote = NaturalLanguageParser.parse("Write a note to mom at 5pm", fixedNow)
        assertEquals("Write a note to mom", writeNote.title)
        assertEquals(ProofType.NONE, writeNote.proofType)

        val checkNotes = NaturalLanguageParser.parse("Check meeting notes at 3pm", fixedNow)
        assertEquals("Check meeting notes", checkNotes.title)
        assertEquals(ProofType.NONE, checkNotes.proofType)

        val typeEssay = NaturalLanguageParser.parse("Type essay at 4pm", fixedNow)
        assertEquals("Type essay", typeEssay.title)
        assertEquals(ProofType.NONE, typeEssay.proofType)
    }
}
