package com.nudge.reminders.domain

import com.nudge.reminders.model.ParsedReminder
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Pure-Kotlin natural-language reminder parser.
 * Zero android.* imports so it runs directly in JVM unit tests.
 */
object NaturalLanguageParser {

    private val relativeCompoundRegex = Regex(
        """\bin\s+(\d+)\s*(?:hours?|hrs?|h)\s*(?:and\s*)?(\d+)\s*(?:minutes?|mins?|m)\b""",
        RegexOption.IGNORE_CASE
    )
    private val relativeSingleRegex = Regex(
        """\bin\s+(\d+)\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h)\b""",
        RegexOption.IGNORE_CASE
    )
    private val halfHourRegex = Regex("""\bin\s+half\s+an\s+hour\b""", RegexOption.IGNORE_CASE)

    private val clockTimeRegex = Regex(
        """\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b|\b(?:at\s+)(\d{1,2})(?::(\d{2}))\b|\bat\s+([01]?\d|2[0-3])\b""",
        RegexOption.IGNORE_CASE
    )
    private val bare24HourRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")

    private val every2HoursRegex = Regex("""\bevery\s+(?:2|two)\s*(?:hours?|hrs?|h)\b""", RegexOption.IGNORE_CASE)
    private val everyWeekdayRegex = Regex("""\bevery\s+weekday(?:s)?\b|\bweekdays\b""", RegexOption.IGNORE_CASE)
    private val everyDayRegex = Regex(
        """\b(?:every\s+day|daily|every\s+morning|every\s+evening|every\s+night)\b""",
        RegexOption.IGNORE_CASE
    )
    private val everySpecificDayRegex = Regex(
        """\bevery\s+(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE
    )
    private val weeklyRegex = Regex("""\b(?:every\s+week|weekly)\b""", RegexOption.IGNORE_CASE)

    private val nextDayRegex = Regex(
        """\b(next\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE
    )
    private val tomorrowPhraseRegex = Regex(
        """\btomorrow(?:\s+(morning|afternoon|evening|night))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val tonightRegex = Regex("""\btonight\b""", RegexOption.IGNORE_CASE)
    private val thisPartRegex = Regex("""\bthis\s+(morning|afternoon|evening)\b""", RegexOption.IGNORE_CASE)
    private val todayRegex = Regex("""\btoday\b""", RegexOption.IGNORE_CASE)
    private val noonRegex = Regex("""\b(?:at\s+)?noon\b""", RegexOption.IGNORE_CASE)
    private val midnightRegex = Regex("""\b(?:at\s+)?midnight\b""", RegexOption.IGNORE_CASE)

    private val urgencyRegex = Regex(
        """\b(?:urgent|important|critical|asap|must|don'?t\s+forget)\b""",
        RegexOption.IGNORE_CASE
    )
    private val stepCountRegex = Regex(
        """\b(?:walk\s+)?(\d{1,3})\s*steps?\b|\bwalk\s+(\d{1,3})\b""",
        RegexOption.IGNORE_CASE
    )
    private val stepKeywordRegex = Regex(
        """\b(?:walk|steps?|get\s+up|move\s+around)\b""",
        RegexOption.IGNORE_CASE
    )
    private val photoRegex = Regex(
        """\b(?:with\s+(?:a\s+)?(?:photo|pic|picture)|photo\s+proof|snap\s+(?:a\s+)?(?:photo|pic)|photo|picture|pic|camera|snap)\b""",
        RegexOption.IGNORE_CASE
    )
    private val nfcRegex = Regex(
        """\b(?:nfc\s+tag|tap\s+tag|scan\s+tag|tag\s+proof|nfc)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawInput: String, now: ZonedDateTime = ZonedDateTime.now()): ParsedReminder {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            val defaultTime = nextDefaultTime(now)
            return ParsedReminder(
                title = "",
                triggerAtMillis = defaultTime.toInstant().toEpochMilli(),
                urgency = UrgencyLevel.CALM,
                proofType = ProofType.NONE,
                requiredSteps = 15,
                repeatRule = RepeatRule.NONE,
                detectedHints = emptyList()
            )
        }

        var working = input
        val hints = mutableListOf<String>()

        // 1. Urgency
        var urgency = UrgencyLevel.CALM
        if (urgencyRegex.containsMatchIn(working)) {
            urgency = UrgencyLevel.URGENT
            hints += "Urgent"
            working = working.replace(urgencyRegex, " ")
        }

        // 2. Proof type
        var proofType = ProofType.NONE
        var requiredSteps = 15

        val stepCountMatch = stepCountRegex.find(working)
        when {
            nfcRegex.containsMatchIn(working) -> {
                proofType = ProofType.NFC
                hints += "NFC proof"
                working = working.replace(nfcRegex, " ")
            }
            stepCountMatch != null -> {
                val parsedCount = (stepCountMatch.groupValues[1].ifEmpty { stepCountMatch.groupValues[2] })
                    .toIntOrNull()
                    ?.coerceIn(5, 500) ?: 15
                proofType = ProofType.STEPS
                requiredSteps = parsedCount
                hints += "$parsedCount steps"
                working = working.replace(stepCountRegex, " ")
            }
            photoRegex.containsMatchIn(working) -> {
                proofType = ProofType.PHOTO
                hints += "Photo proof"
                working = working.replace(photoRegex, " ")
            }
            stepKeywordRegex.containsMatchIn(working) -> {
                proofType = ProofType.STEPS
                requiredSteps = 15
                hints += "15 steps"
                // Leave verbs like "walk" or "get up" inside the title if no explicit step count was given.
            }
        }

        // 3. Recurrence
        var repeatRule = RepeatRule.NONE
        var recurrenceHintTime: LocalTime? = null
        var recurrenceTargetDay: DayOfWeek? = null

        val specificDayMatch = everySpecificDayRegex.find(working)
        when {
            every2HoursRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.HOURLY_2
                hints += "Every 2h"
                working = working.replace(every2HoursRegex, " ")
            }
            everyWeekdayRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.WEEKDAYS
                hints += "Weekdays"
                working = working.replace(everyWeekdayRegex, " ")
            }
            specificDayMatch != null -> {
                repeatRule = RepeatRule.WEEKLY
                recurrenceTargetDay = parseDayOfWeek(specificDayMatch.groupValues[1])
                hints += "Weekly"
                working = working.replace(everySpecificDayRegex, " ")
            }
            everyDayRegex.containsMatchIn(working) -> {
                val matched = everyDayRegex.find(working)?.value?.lowercase().orEmpty()
                repeatRule = RepeatRule.DAILY
                recurrenceHintTime = when {
                    matched.contains("morning") -> LocalTime.of(8, 0)
                    matched.contains("evening") -> LocalTime.of(19, 0)
                    matched.contains("night") -> LocalTime.of(21, 0)
                    else -> null
                }
                hints += "Daily"
                working = working.replace(everyDayRegex, " ")
            }
            weeklyRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.WEEKLY
                hints += "Weekly"
                working = working.replace(weeklyRegex, " ")
            }
        }

        // 4. Relative time (highest priority)
        var targetDateTime: ZonedDateTime? = null

        val compoundMatch = relativeCompoundRegex.find(working)
        val halfHourMatch = halfHourRegex.find(working)
        val singleRelMatch = relativeSingleRegex.find(working)

        when {
            compoundMatch != null -> {
                val hours = compoundMatch.groupValues[1].toLong()
                val mins = compoundMatch.groupValues[2].toLong()
                targetDateTime = now.plusHours(hours).plusMinutes(mins).withSecond(0).withNano(0)
                hints += "In ${hours}h ${mins}m"
                working = working.replaceRange(compoundMatch.range, " ")
            }
            halfHourMatch != null -> {
                targetDateTime = now.plusMinutes(30).withSecond(0).withNano(0)
                hints += "In 30m"
                working = working.replaceRange(halfHourMatch.range, " ")
            }
            singleRelMatch != null -> {
                val amount = singleRelMatch.groupValues[1].toLong()
                val unit = singleRelMatch.groupValues[2].lowercase()
                targetDateTime = when {
                    unit.startsWith("s") -> now.plusSeconds(amount).withNano(0)
                    unit.startsWith("h") -> now.plusHours(amount).withSecond(0).withNano(0)
                    else -> now.plusMinutes(amount).withSecond(0).withNano(0)
                }
                hints += "In $amount${unit.first()}"
                working = working.replaceRange(singleRelMatch.range, " ")
            }
        }

        // 5. Absolute date + time if no relative time matched
        val resolvedDateTime: ZonedDateTime = targetDateTime ?: run {
            var explicitDate: LocalDate? = null
            var defaultPartTime: LocalTime? = recurrenceHintTime

            val tomorrowMatch = tomorrowPhraseRegex.find(working)
            val thisPartMatch = thisPartRegex.find(working)
            val weekdayMatch = nextDayRegex.find(working)

            when {
                tomorrowMatch != null -> {
                    explicitDate = now.toLocalDate().plusDays(1)
                    defaultPartTime = partOfDayTime(tomorrowMatch.groupValues[1]) ?: defaultPartTime
                    working = working.replaceRange(tomorrowMatch.range, " ")
                }
                tonightRegex.containsMatchIn(working) -> {
                    explicitDate = now.toLocalDate()
                    defaultPartTime = LocalTime.of(20, 0)
                    working = working.replace(tonightRegex, " ")
                }
                thisPartMatch != null -> {
                    explicitDate = now.toLocalDate()
                    defaultPartTime = partOfDayTime(thisPartMatch.groupValues[1]) ?: defaultPartTime
                    working = working.replaceRange(thisPartMatch.range, " ")
                }
                todayRegex.containsMatchIn(working) -> {
                    explicitDate = now.toLocalDate()
                    working = working.replace(todayRegex, " ")
                }
                weekdayMatch != null -> {
                    val isNext = weekdayMatch.groupValues[1].isNotBlank()
                    val dow = parseDayOfWeek(weekdayMatch.groupValues[2])
                    if (dow != null) {
                        explicitDate = if (isNext) {
                            now.toLocalDate().with(TemporalAdjusters.next(dow))
                        } else {
                            val candidate = now.toLocalDate().with(TemporalAdjusters.nextOrSame(dow))
                            candidate
                        }
                        working = working.replaceRange(weekdayMatch.range, " ")
                    }
                }
                recurrenceTargetDay != null -> {
                    explicitDate = now.toLocalDate().with(TemporalAdjusters.nextOrSame(recurrenceTargetDay))
                }
            }

            var explicitTime: LocalTime? = null
            val clockMatch = clockTimeRegex.find(working)
            val bare24Match = bare24HourRegex.find(working)
            when {
                noonRegex.containsMatchIn(working) -> {
                    explicitTime = LocalTime.of(12, 0)
                    working = working.replace(noonRegex, " ")
                }
                midnightRegex.containsMatchIn(working) -> {
                    explicitTime = LocalTime.of(0, 0)
                    working = working.replace(midnightRegex, " ")
                }
                clockMatch != null -> {
                    explicitTime = extractClockTime(clockMatch)
                    if (explicitTime != null) {
                        working = working.replaceRange(clockMatch.range, " ")
                    }
                }
                bare24Match != null -> {
                    val h = bare24Match.groupValues[1].toIntOrNull()
                    val m = bare24Match.groupValues[2].toIntOrNull()
                    if (h != null && m != null && h in 0..23 && m in 0..59) {
                        explicitTime = LocalTime.of(h, m)
                        working = working.replaceRange(bare24Match.range, " ")
                    }
                }
            }

            var candidateDateTime: ZonedDateTime = when {
                explicitDate != null && explicitTime != null -> {
                    val candidate = ZonedDateTime.of(explicitDate, explicitTime, now.zone)
                    if (!candidate.isAfter(now)) {
                        if (repeatRule == RepeatRule.WEEKLY) candidate.plusWeeks(1) else candidate
                    } else {
                        candidate
                    }
                }
                explicitDate != null -> {
                    val chosenTime = defaultPartTime ?: LocalTime.of(9, 0)
                    val candidate = ZonedDateTime.of(explicitDate, chosenTime, now.zone)
                    if (!candidate.isAfter(now) && explicitDate == now.toLocalDate()) {
                        now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                    } else {
                        candidate
                    }
                }
                explicitTime != null -> {
                    val todayCandidate = ZonedDateTime.of(now.toLocalDate(), explicitTime, now.zone)
                    if (todayCandidate.isAfter(now)) todayCandidate else todayCandidate.plusDays(1)
                }
                defaultPartTime != null -> {
                    val todayCandidate = ZonedDateTime.of(now.toLocalDate(), defaultPartTime, now.zone)
                    if (todayCandidate.isAfter(now)) todayCandidate else todayCandidate.plusDays(1)
                }
                repeatRule == RepeatRule.HOURLY_2 -> {
                    now.plusHours(2).withSecond(0).withNano(0)
                }
                else -> nextDefaultTime(now)
            }

            // Ensure recurring rules land on a weekday when requested
            if (repeatRule == RepeatRule.WEEKDAYS) {
                while (candidateDateTime.dayOfWeek == DayOfWeek.SATURDAY ||
                    candidateDateTime.dayOfWeek == DayOfWeek.SUNDAY
                ) {
                    candidateDateTime = candidateDateTime.plusDays(1)
                }
            }
            candidateDateTime
        }

        val cleanedTitle = cleanTitle(working).ifBlank { input }
        return ParsedReminder(
            title = cleanedTitle,
            triggerAtMillis = resolvedDateTime.toInstant().toEpochMilli(),
            urgency = urgency,
            proofType = proofType,
            requiredSteps = requiredSteps,
            repeatRule = repeatRule,
            detectedHints = hints
        )
    }

    private fun extractClockTime(match: MatchResult): LocalTime? {
        val g1 = match.groupValues[1]
        val g2 = match.groupValues[2]
        val g3 = match.groupValues[3]
        val g4 = match.groupValues[4]
        val g5 = match.groupValues[5]
        val g6 = match.groupValues[6]

        return when {
            g1.isNotEmpty() && g3.isNotEmpty() -> {
                val rawHour = g1.toIntOrNull() ?: return null
                val minute = g2.toIntOrNull() ?: 0
                if (rawHour !in 1..12 || minute !in 0..59) return null
                val isPm = g3.equals("pm", ignoreCase = true)
                val hour24 = when {
                    isPm && rawHour < 12 -> rawHour + 12
                    !isPm && rawHour == 12 -> 0
                    else -> rawHour
                }
                LocalTime.of(hour24, minute)
            }
            g4.isNotEmpty() && g5.isNotEmpty() -> {
                val h = g4.toIntOrNull() ?: return null
                val m = g5.toIntOrNull() ?: return null
                if (h !in 0..23 || m !in 0..59) return null
                LocalTime.of(h, m)
            }
            g6.isNotEmpty() -> {
                val h = g6.toIntOrNull() ?: return null
                if (h !in 0..23) return null
                LocalTime.of(h, 0)
            }
            else -> null
        }
    }

    private fun partOfDayTime(part: String): LocalTime? = when (part.lowercase()) {
        "morning" -> LocalTime.of(8, 0)
        "afternoon" -> LocalTime.of(14, 0)
        "evening" -> LocalTime.of(19, 0)
        "night" -> LocalTime.of(21, 0)
        else -> null
    }

    private fun parseDayOfWeek(word: String): DayOfWeek? = when (word.lowercase()) {
        "monday" -> DayOfWeek.MONDAY
        "tuesday" -> DayOfWeek.TUESDAY
        "wednesday" -> DayOfWeek.WEDNESDAY
        "thursday" -> DayOfWeek.THURSDAY
        "friday" -> DayOfWeek.FRIDAY
        "saturday" -> DayOfWeek.SATURDAY
        "sunday" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun nextDefaultTime(now: ZonedDateTime): ZonedDateTime {
        val base = now.plusMinutes(20)
        val remainder = base.minute % 30
        val addMinutes = if (remainder == 0) 30L else (30 - remainder).toLong()
        return base.plusMinutes(addMinutes).withSecond(0).withNano(0)
    }

    private fun cleanTitle(raw: String): String {
        var s = raw
            .replace(Regex("""[,;\-–—]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        // Trim dangling prepositions/articles left behind at the start or end
        s = s.replace(Regex("""^(?:at|on|by|for|with|and|to\s+remember|remind\s+me\s+to)\s+""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\s+(?:at|on|by|for|with|and|every|in|proof)$""", RegexOption.IGNORE_CASE), "")
        s = s.trim()
        if (s.isNotEmpty() && s[0].isLowerCase()) {
            s = s[0].uppercaseChar() + s.substring(1)
        }
        return s
    }
}
