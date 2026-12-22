package com.nudge.reminders.domain

import com.nudge.reminders.model.ParsedReminder
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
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

    private const val MAX_RELATIVE_HOURS = 24L * 365L
    private const val MAX_RELATIVE_MINUTES = 60L * 24L * 365L
    private const val MAX_RELATIVE_SECONDS = 60L * 60L * 24L * 365L

    private enum class PartOfDay {
        MORNING,
        AFTERNOON,
        EVENING_OR_NIGHT
    }

    private enum class DateSource {
        NONE,
        TODAY_OR_TONIGHT,
        TOMORROW,
        WEEKDAY
    }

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
        """\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*([ap](?:\.\s*m\.?|m))(?![A-Za-z0-9])|\bat\s+(\d{1,2}):(\d{2})\b(?![-\w])|\bat\s+([01]?\d|2[0-3])\b(?!\s*[-./]\s*\w|:\d)""",
        RegexOption.IGNORE_CASE
    )
    private val bare24HourRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b(?![-\w])""")

    private val weekdayWordPattern = """(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)"""
    private val everyWeekdayWordPattern =
        """(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|tues|weds|thurs|thur|mon|tue|wed|thu|fri|sat|sun)"""
    private val weekdayTokenRegex = Regex("""\b$everyWeekdayWordPattern\b""", RegexOption.IGNORE_CASE)

    private val everyHalfHourRegex = Regex(
        """\bevery\s+half(?:\s+an)?\s+hour\b""",
        RegexOption.IGNORE_CASE
    )
    private val everyQuarterHourRegex = Regex(
        """\bevery\s+quarter(?:\s+of\s+an)?\s+hour\b""",
        RegexOption.IGNORE_CASE
    )
    private val everyCustomIntervalRegex = Regex(
        """\bevery\s+(\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty[-\s]?five|sixty|other)\s*(minutes?|mins?|min|m|hours?|hrs?|hr|h|days?|d|weeks?|wks?|wk|w)\b""",
        RegexOption.IGNORE_CASE
    )
    private val hourlyRegex = Regex("""\b(?:every\s+hour|hourly)\b""", RegexOption.IGNORE_CASE)
    private val everyMinuteRegex = Regex("""\bevery\s+minute\b""", RegexOption.IGNORE_CASE)
    private val biweeklyRegex = Regex("""\b(?:bi-?weekly|fortnightly)\b""", RegexOption.IGNORE_CASE)
    private val everyWeekdayRegex = Regex("""\bevery\s+weekday(?:s)?\b|\bweekdays\b""", RegexOption.IGNORE_CASE)
    private val monthlyRegex = Regex("""\b(?:every\s+month|monthly)\b""", RegexOption.IGNORE_CASE)
    private val everyDayRegex = Regex(
        """\b(?:every\s*day|daily|every\s+morning|every\s+afternoon|every\s+evening|every\s+night)\b""",
        RegexOption.IGNORE_CASE
    )
    private val everySpecificDaysRegex = Regex(
        """\bevery\s+($everyWeekdayWordPattern\b\.?(?:\s*(?:,\s*(?:\band\b|&)|,|/|\band\b|&)\s*$everyWeekdayWordPattern\b\.?)*)""",
        RegexOption.IGNORE_CASE
    )
    private val weeklyRegex = Regex("""\b(?:every\s+week|weekly)\b""", RegexOption.IGNORE_CASE)

    private val nextDayRegex = Regex(
        """\b(?:on\s+)?(next\s+)?($weekdayWordPattern)\b""",
        RegexOption.IGNORE_CASE
    )
    private val tomorrowPhraseRegex = Regex(
        """\btomorrow(?:\s+(morning|afternoon|evening|night))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val tonightRegex = Regex("""\btonight\b""", RegexOption.IGNORE_CASE)
    private val thisPartRegex = Regex("""\bthis\s+(morning|afternoon|evening|night)\b""", RegexOption.IGNORE_CASE)
    private val inThePartRegex = Regex("""\bin\s+the\s+(morning|afternoon|evening)\b""", RegexOption.IGNORE_CASE)
    private val todayRegex = Regex("""\btoday\b""", RegexOption.IGNORE_CASE)
    private val noonRegex = Regex("""\b(?:at\s+)?noon\b""", RegexOption.IGNORE_CASE)
    private val midnightRegex = Regex("""\b(?:at\s+)?midnight\b""", RegexOption.IGNORE_CASE)

    private val urgencyRegex = Regex(
        """\b(?:urgent(?!\s+care\b)|important|critical|asap|must|don'?t\s+forget(?:\s+to)?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val stepCountRegex = Regex(
        """\b(?:(?:with|walk)\s+)?(\d+)\s*steps?\b""",
        RegexOption.IGNORE_CASE
    )
    private val stepProofRegex = Regex(
        """\b(?:with\s+)?steps?\s+proof\b""",
        RegexOption.IGNORE_CASE
    )
    private val explicitPhotoRegex = Regex(
        """\b(?:with\s+(?:a\s+)?(?:photo|pic|picture)|(?:photo|picture)\s+proof|snap\s+(?:a\s+)?(?:photo|pic))\b""",
        RegexOption.IGNORE_CASE
    )
    private val trailingPhotoRegex = Regex(
        """(?:^|\s+)(photo|pic)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val nonProofPhotoPrecedingWords = setOf(
        "a", "an", "the", "my", "our", "your", "his", "her", "their", "this", "that",
        "family", "group", "passport", "id", "profile", "old", "new",
        "print", "edit", "send", "share", "upload", "frame", "post", "take"
    )
    private val nfcRegex = Regex(
        """\b(?:with\s+(?:an?\s+)?)?(?:nfc\s+tag|nfc\s+proof|tap\s+tag|scan\s+tag|tag\s+proof|nfc)\b""",
        RegexOption.IGNORE_CASE
    )
    private val noteProofRegex = Regex(
        """\b(?:with\s+(?:a\s+)?(?:note|typed?\s+note|written)\s+proof|(?:with\s+)?(?:note|type|typed|typing|text|written)\s+proof|with\s+(?:a\s+)?proof\s+note)\b""",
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
                detectedHints = emptyList(),
                customDays = emptySet()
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

        // 2. Proof type (explicit intent only; never hijack ordinary words like "walk", "camera", "picture")
        var proofType = ProofType.NONE
        var requiredSteps = 15

        val stepCountMatch = stepCountRegex.find(working)
        val trimmedForTrailingPhoto = working.trimEnd()
        val trailingPhotoRange = findTrailingPhotoProofRange(trimmedForTrailingPhoto)

        when {
            nfcRegex.containsMatchIn(working) -> {
                proofType = ProofType.NFC
                hints += "NFC proof"
                working = working.replace(nfcRegex, " ")
            }
            noteProofRegex.containsMatchIn(working) -> {
                proofType = ProofType.NOTE
                hints += "Note proof"
                working = working.replace(noteProofRegex, " ")
            }
            stepCountMatch != null -> {
                val parsedCount = parseClampedLong(stepCountMatch.groupValues[1], 5L, 500L).toInt()
                proofType = ProofType.STEPS
                requiredSteps = parsedCount
                hints += "$parsedCount steps"
                working = working.replaceRange(stepCountMatch.range, " ")
            }
            stepProofRegex.containsMatchIn(working) -> {
                proofType = ProofType.STEPS
                requiredSteps = 15
                hints += "15 steps"
                working = working.replace(stepProofRegex, " ")
            }
            explicitPhotoRegex.containsMatchIn(working) -> {
                proofType = ProofType.PHOTO
                hints += "Photo proof"
                working = working.replace(explicitPhotoRegex, " ")
            }
            trailingPhotoRange != null -> {
                proofType = ProofType.PHOTO
                hints += "Photo proof"
                working = trimmedForTrailingPhoto.replaceRange(trailingPhotoRange, " ")
            }
        }

        // 3. Recurrence
        var repeatRule = RepeatRule.NONE
        var recurrenceHintTime: LocalTime? = null
        var recurrencePartOfDay: PartOfDay? = null
        var recurrenceTargetDays: List<DayOfWeek> = emptyList()
        var customDays: Set<Int> = emptySet()
        var repeatIntervalValue = RepeatIntervalDefaults.DEFAULT_VALUE
        var repeatIntervalUnit = RepeatIntervalDefaults.DEFAULT_UNIT

        val halfHourIntervalMatch = everyHalfHourRegex.find(working)
        val quarterHourIntervalMatch = everyQuarterHourRegex.find(working)
        val customIntervalMatch = everyCustomIntervalRegex.find(working)
        val specificDaysMatch = everySpecificDaysRegex.find(working)
        when {
            halfHourIntervalMatch != null -> {
                repeatRule = RepeatRule.CUSTOM_INTERVAL
                repeatIntervalValue = 30
                repeatIntervalUnit = RepeatIntervalUnit.MINUTES
                hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                working = working.replaceRange(halfHourIntervalMatch.range, " ")
            }
            quarterHourIntervalMatch != null -> {
                repeatRule = RepeatRule.CUSTOM_INTERVAL
                repeatIntervalValue = 15
                repeatIntervalUnit = RepeatIntervalUnit.MINUTES
                hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                working = working.replaceRange(quarterHourIntervalMatch.range, " ")
            }
            customIntervalMatch != null -> {
                val parsedValue = parseIntervalNumber(customIntervalMatch.groupValues[1])
                val parsedUnit = parseIntervalUnit(customIntervalMatch.groupValues[2])
                if (parsedValue != null && parsedUnit != null) {
                    repeatRule = RepeatRule.CUSTOM_INTERVAL
                    repeatIntervalValue = parsedValue
                    repeatIntervalUnit = parsedUnit
                    hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                    working = working.replaceRange(customIntervalMatch.range, " ")
                }
            }
            hourlyRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.CUSTOM_INTERVAL
                repeatIntervalValue = 1
                repeatIntervalUnit = RepeatIntervalUnit.HOURS
                hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                working = working.replace(hourlyRegex, " ")
            }
            everyMinuteRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.CUSTOM_INTERVAL
                repeatIntervalValue = 1
                repeatIntervalUnit = RepeatIntervalUnit.MINUTES
                hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                working = working.replace(everyMinuteRegex, " ")
            }
            biweeklyRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.CUSTOM_INTERVAL
                repeatIntervalValue = 2
                repeatIntervalUnit = RepeatIntervalUnit.WEEKS
                hints += RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
                working = working.replace(biweeklyRegex, " ")
            }
            everyWeekdayRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.WEEKDAYS
                hints += "Weekdays"
                working = working.replace(everyWeekdayRegex, " ")
            }
            monthlyRegex.containsMatchIn(working) -> {
                repeatRule = RepeatRule.MONTHLY
                hints += "Monthly"
                working = working.replace(monthlyRegex, " ")
            }
            specificDaysMatch != null -> {
                recurrenceTargetDays = weekdayTokenRegex
                    .findAll(specificDaysMatch.groupValues[1])
                    .mapNotNull { parseDayOfWeek(it.value) }
                    .distinct()
                    .toList()
                if (recurrenceTargetDays.size > 1) {
                    repeatRule = RepeatRule.CUSTOM_DAYS
                    customDays = recurrenceTargetDays.map { it.value }.toSet()
                    hints += recurrenceTargetDays
                        .sortedBy { it.value }
                        .joinToString(", ") { shortDayLabel(it) }
                } else {
                    repeatRule = RepeatRule.WEEKLY
                    hints += "Weekly"
                }
                working = working.replaceRange(specificDaysMatch.range, " ")
            }
            everyDayRegex.containsMatchIn(working) -> {
                val matched = everyDayRegex.find(working)?.value?.lowercase().orEmpty()
                repeatRule = RepeatRule.DAILY
                when {
                    matched.contains("morning") -> {
                        recurrenceHintTime = LocalTime.of(8, 0)
                        recurrencePartOfDay = PartOfDay.MORNING
                    }
                    matched.contains("afternoon") -> {
                        recurrenceHintTime = LocalTime.of(14, 0)
                        recurrencePartOfDay = PartOfDay.AFTERNOON
                    }
                    matched.contains("evening") -> {
                        recurrenceHintTime = LocalTime.of(19, 0)
                        recurrencePartOfDay = PartOfDay.EVENING_OR_NIGHT
                    }
                    matched.contains("night") -> {
                        recurrenceHintTime = LocalTime.of(21, 0)
                        recurrencePartOfDay = PartOfDay.EVENING_OR_NIGHT
                    }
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

        // 4. Relative time (highest priority; preserve seconds and clamp huge offsets safely)
        var targetDateTime: ZonedDateTime? = null

        val compoundMatch = relativeCompoundRegex.find(working)
        val halfHourMatch = halfHourRegex.find(working)
        val singleRelMatch = relativeSingleRegex.find(working)

        when {
            compoundMatch != null -> {
                val hours = parseClampedLong(compoundMatch.groupValues[1], 0L, MAX_RELATIVE_HOURS)
                val rawMins = parseClampedLong(compoundMatch.groupValues[2], 0L, MAX_RELATIVE_MINUTES)
                val mins = if (hours == 0L && rawMins == 0L) 1L else rawMins
                targetDateTime = now.plusHours(hours).plusMinutes(mins).withNano(0)
                hints += "In ${hours}h ${mins}m"
                working = working.replaceRange(compoundMatch.range, " ")
            }
            halfHourMatch != null -> {
                targetDateTime = now.plusMinutes(30).withNano(0)
                hints += "In 30m"
                working = working.replaceRange(halfHourMatch.range, " ")
            }
            singleRelMatch != null -> {
                val rawDigits = singleRelMatch.groupValues[1]
                val unit = singleRelMatch.groupValues[2].lowercase()
                val clampedAmount: Long
                targetDateTime = when {
                    unit.startsWith("s") -> {
                        clampedAmount = parseClampedLong(rawDigits, 1L, MAX_RELATIVE_SECONDS)
                        now.plusSeconds(clampedAmount).withNano(0)
                    }
                    unit.startsWith("h") -> {
                        clampedAmount = parseClampedLong(rawDigits, 1L, MAX_RELATIVE_HOURS)
                        now.plusHours(clampedAmount).withNano(0)
                    }
                    else -> {
                        clampedAmount = parseClampedLong(rawDigits, 1L, MAX_RELATIVE_MINUTES)
                        now.plusMinutes(clampedAmount).withNano(0)
                    }
                }
                hints += "In $clampedAmount${unit.first()}"
                working = working.replaceRange(singleRelMatch.range, " ")
            }
        }

        // 5. Absolute date + time if no relative time matched
        var resolvedDateTime: ZonedDateTime = targetDateTime ?: run {
            var explicitDate: LocalDate? = null
            var dateSource = DateSource.NONE
            var defaultPartTime: LocalTime? = recurrenceHintTime
            var partOfDayHint: PartOfDay? = recurrencePartOfDay

            val tomorrowMatch = tomorrowPhraseRegex.find(working)
            val thisPartMatch = thisPartRegex.find(working)
            val weekdayMatch = nextDayRegex.find(working)

            when {
                tomorrowMatch != null -> {
                    explicitDate = now.toLocalDate().plusDays(1)
                    dateSource = DateSource.TOMORROW
                    val part = tomorrowMatch.groupValues[1]
                    defaultPartTime = partOfDayTime(part) ?: defaultPartTime
                    partOfDayHint = parsePartOfDay(part) ?: partOfDayHint
                    working = working.replaceRange(tomorrowMatch.range, " ")
                }
                tonightRegex.containsMatchIn(working) -> {
                    explicitDate = now.toLocalDate()
                    dateSource = DateSource.TODAY_OR_TONIGHT
                    defaultPartTime = LocalTime.of(20, 0)
                    partOfDayHint = PartOfDay.EVENING_OR_NIGHT
                    working = working.replace(tonightRegex, " ")
                }
                thisPartMatch != null -> {
                    explicitDate = now.toLocalDate()
                    dateSource = DateSource.TODAY_OR_TONIGHT
                    val part = thisPartMatch.groupValues[1]
                    defaultPartTime = partOfDayTime(part) ?: defaultPartTime
                    partOfDayHint = parsePartOfDay(part) ?: partOfDayHint
                    working = working.replaceRange(thisPartMatch.range, " ")
                }
                todayRegex.containsMatchIn(working) -> {
                    explicitDate = now.toLocalDate()
                    dateSource = DateSource.TODAY_OR_TONIGHT
                    working = working.replace(todayRegex, " ")
                }
                weekdayMatch != null -> {
                    val isNext = weekdayMatch.groupValues[1].isNotBlank()
                    val dow = parseDayOfWeek(weekdayMatch.groupValues[2])
                    if (dow != null) {
                        explicitDate = if (isNext) {
                            now.toLocalDate().with(TemporalAdjusters.next(dow))
                        } else {
                            now.toLocalDate().with(TemporalAdjusters.nextOrSame(dow))
                        }
                        dateSource = DateSource.WEEKDAY
                        working = working.replaceRange(weekdayMatch.range, " ")
                    }
                }
            }

            val inThePartMatch = inThePartRegex.find(working)
            if (inThePartMatch != null) {
                val part = inThePartMatch.groupValues[1]
                defaultPartTime = partOfDayTime(part) ?: defaultPartTime
                partOfDayHint = parsePartOfDay(part) ?: partOfDayHint
                working = working.replaceRange(inThePartMatch.range, " ")
            }

            var explicitTime: LocalTime? = null
            when {
                noonRegex.containsMatchIn(working) -> {
                    explicitTime = LocalTime.of(12, 0)
                    working = working.replace(noonRegex, " ")
                }
                midnightRegex.containsMatchIn(working) -> {
                    explicitTime = LocalTime.of(0, 0)
                    working = working.replace(midnightRegex, " ")
                }
                else -> {
                    // Try every clock match so an invalid earlier token like "15pm" doesn't block a valid later time.
                    for (match in clockTimeRegex.findAll(working)) {
                        val extracted = extractClockTime(match, partOfDayHint)
                        if (extracted != null) {
                            explicitTime = extracted
                            working = working.replaceRange(match.range, " ")
                            break
                        }
                    }
                    if (explicitTime == null) {
                        for (match in bare24HourRegex.findAll(working)) {
                            val rawHourStr = match.groupValues[1]
                            val h = rawHourStr.toIntOrNull()
                            val m = match.groupValues[2].toIntOrNull()
                            if (h != null && m != null && h in 0..23 && m in 0..59) {
                                val adjustedHour = applyPartOfDay(
                                    hour = h,
                                    partOfDay = partOfDayHint,
                                    isZeroPadded24h = rawHourStr.length == 2 && rawHourStr.startsWith("0")
                                )
                                explicitTime = LocalTime.of(adjustedHour, m)
                                working = working.replaceRange(match.range, " ")
                                break
                            }
                        }
                    }
                }
            }

            when {
                explicitDate != null && explicitTime != null -> {
                    val candidate = resolveLocalDateTime(explicitDate, explicitTime, now)
                    if (!candidate.isAfter(now)) {
                        if (dateSource == DateSource.WEEKDAY || repeatRule == RepeatRule.WEEKLY) {
                            resolveLocalDateTime(explicitDate.plusWeeks(1), explicitTime, now)
                        } else {
                            resolveLocalDateTime(explicitDate.plusDays(1), explicitTime, now)
                        }
                    } else {
                        candidate
                    }
                }
                explicitDate != null -> {
                    val chosenTime = defaultPartTime ?: LocalTime.of(9, 0)
                    val candidate = resolveLocalDateTime(explicitDate, chosenTime, now)
                    if (!candidate.isAfter(now)) {
                        if (dateSource == DateSource.WEEKDAY || repeatRule == RepeatRule.WEEKLY) {
                            resolveLocalDateTime(explicitDate.plusWeeks(1), chosenTime, now)
                        } else if (explicitDate == now.toLocalDate()) {
                            val topOfNextHour = now.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                            if (topOfNextHour.isAfter(now)) {
                                topOfNextHour
                            } else {
                                now.plusHours(2).withMinute(0).withSecond(0).withNano(0)
                            }
                        } else {
                            resolveLocalDateTime(explicitDate.plusDays(1), chosenTime, now)
                        }
                    } else {
                        candidate
                    }
                }
                recurrenceTargetDays.isNotEmpty() -> {
                    val chosenTime = explicitTime ?: defaultPartTime ?: LocalTime.of(9, 0)
                    recurrenceTargetDays
                        .map { dow ->
                            val baseDate = now.toLocalDate().with(TemporalAdjusters.nextOrSame(dow))
                            val first = resolveLocalDateTime(baseDate, chosenTime, now)
                            if (first.isAfter(now)) {
                                first
                            } else {
                                resolveLocalDateTime(baseDate.plusWeeks(1), chosenTime, now)
                            }
                        }
                        .minBy { it.toInstant() }
                }
                explicitTime != null -> {
                    val todayCandidate = resolveLocalDateTime(now.toLocalDate(), explicitTime, now)
                    if (todayCandidate.isAfter(now)) {
                        todayCandidate
                    } else {
                        resolveLocalDateTime(now.toLocalDate().plusDays(1), explicitTime, now)
                    }
                }
                defaultPartTime != null -> {
                    val todayCandidate = resolveLocalDateTime(now.toLocalDate(), defaultPartTime, now)
                    if (todayCandidate.isAfter(now)) {
                        todayCandidate
                    } else {
                        resolveLocalDateTime(now.toLocalDate().plusDays(1), defaultPartTime, now)
                    }
                }
                repeatRule == RepeatRule.HOURLY_2 -> {
                    now.plusHours(2).withNano(0)
                }
                repeatRule == RepeatRule.CUSTOM_INTERVAL && repeatIntervalUnit == RepeatIntervalUnit.MINUTES -> {
                    now.plusMinutes(repeatIntervalValue.toLong()).withNano(0)
                }
                repeatRule == RepeatRule.CUSTOM_INTERVAL && repeatIntervalUnit == RepeatIntervalUnit.HOURS -> {
                    now.plusHours(repeatIntervalValue.toLong()).withNano(0)
                }
                else -> nextDefaultTime(now)
            }
        }

        // Apply WEEKDAYS / CUSTOM_DAYS day-alignment consistently to relative results too.
        if (repeatRule == RepeatRule.WEEKDAYS) {
            while (resolvedDateTime.dayOfWeek == DayOfWeek.SATURDAY ||
                resolvedDateTime.dayOfWeek == DayOfWeek.SUNDAY
            ) {
                resolvedDateTime = resolvedDateTime.plusDays(1)
            }
        } else if (repeatRule == RepeatRule.CUSTOM_DAYS && customDays.isNotEmpty() && targetDateTime != null) {
            while (resolvedDateTime.dayOfWeek.value !in customDays) {
                resolvedDateTime = resolvedDateTime.plusDays(1)
            }
        }

        val cleanedTitle = cleanTitle(working).ifBlank { input }
        return ParsedReminder(
            title = cleanedTitle,
            triggerAtMillis = resolvedDateTime.toInstant().toEpochMilli(),
            urgency = urgency,
            proofType = proofType,
            requiredSteps = requiredSteps,
            repeatRule = repeatRule,
            detectedHints = hints,
            customDays = customDays,
            repeatIntervalValue = repeatIntervalValue,
            repeatIntervalUnit = repeatIntervalUnit
        )
    }

    private fun resolveLocalDateTime(
        date: LocalDate,
        time: LocalTime,
        now: ZonedDateTime
    ): ZonedDateTime {
        val earlier = ZonedDateTime.of(date, time, now.zone)
        if (earlier.isAfter(now)) return earlier
        val later = earlier.withLaterOffsetAtOverlap()
        return if (later.isAfter(now)) later else earlier
    }

    private fun findTrailingPhotoProofRange(trimmedText: String): IntRange? {
        val match = trailingPhotoRegex.find(trimmedText) ?: return null
        val prefix = trimmedText.substring(0, match.range.first).trimEnd()
        if (prefix.isEmpty()) return match.range
        val prevWord = prefix.substringAfterLast(' ')
            .trim(',', ';', ':', '-', '–', '—', '.', '!', '?')
            .lowercase()
        if (prevWord in nonProofPhotoPrecedingWords) {
            return null
        }
        return match.range
    }

    private fun parseClampedLong(digits: String, min: Long, max: Long): Long {
        val parsed = digits.toLongOrNull() ?: return max
        return parsed.coerceIn(min, max)
    }

    private fun parseIntervalNumber(rawToken: String): Int? {
        val normalized = rawToken.trim().lowercase().replace(Regex("""[-\s]+"""), "")
        if (normalized.all { it.isDigit() }) {
            return parseClampedLong(
                normalized,
                RepeatIntervalDefaults.MIN_VALUE.toLong(),
                RepeatIntervalDefaults.MAX_VALUE.toLong()
            ).toInt()
        }
        return when (normalized) {
            "one" -> 1
            "two", "other" -> 2
            "three" -> 3
            "four" -> 4
            "five" -> 5
            "six" -> 6
            "seven" -> 7
            "eight" -> 8
            "nine" -> 9
            "ten" -> 10
            "eleven" -> 11
            "twelve" -> 12
            "fifteen" -> 15
            "twenty" -> 20
            "thirty" -> 30
            "fortyfive" -> 45
            "sixty" -> 60
            else -> null
        }
    }

    private fun parseIntervalUnit(rawUnit: String): RepeatIntervalUnit? = when (rawUnit.trim().lowercase()) {
        "m", "min", "mins", "minute", "minutes" -> RepeatIntervalUnit.MINUTES
        "h", "hr", "hrs", "hour", "hours" -> RepeatIntervalUnit.HOURS
        "d", "day", "days" -> RepeatIntervalUnit.DAYS
        "w", "wk", "wks", "week", "weeks" -> RepeatIntervalUnit.WEEKS
        else -> null
    }

    private fun extractClockTime(match: MatchResult, partOfDay: PartOfDay?): LocalTime? {
        val g1 = match.groupValues[1]
        val g2 = match.groupValues[2]
        val g3 = match.groupValues[3]
        val g4 = match.groupValues[4]
        val g5 = match.groupValues[5]
        val g6 = match.groupValues[6]

        return when {
            g1.isNotEmpty() && g3.isNotEmpty() -> {
                val rawHour = g1.toIntOrNull() ?: return null
                val minute = if (g2.isEmpty()) 0 else (g2.toIntOrNull() ?: return null)
                if (rawHour !in 1..12 || minute !in 0..59) return null
                val isPm = g3.startsWith("p", ignoreCase = true)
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
                val adjustedHour = applyPartOfDay(
                    hour = h,
                    partOfDay = partOfDay,
                    isZeroPadded24h = g4.length == 2 && g4.startsWith("0")
                )
                LocalTime.of(adjustedHour, m)
            }
            g6.isNotEmpty() -> {
                val h = g6.toIntOrNull() ?: return null
                if (h !in 0..23) return null
                val adjustedHour = applyPartOfDay(
                    hour = h,
                    partOfDay = partOfDay,
                    isZeroPadded24h = false
                )
                LocalTime.of(adjustedHour, 0)
            }
            else -> null
        }
    }

    private fun applyPartOfDay(hour: Int, partOfDay: PartOfDay?, isZeroPadded24h: Boolean): Int {
        if (isZeroPadded24h) return hour
        return when (partOfDay) {
            PartOfDay.AFTERNOON -> if (hour in 1..11) hour + 12 else hour
            PartOfDay.EVENING_OR_NIGHT -> when {
                hour in 1..11 -> hour + 12
                hour == 12 -> 0
                else -> hour
            }
            PartOfDay.MORNING -> if (hour == 12) 0 else hour
            null -> hour
        }
    }

    private fun parsePartOfDay(part: String): PartOfDay? = when (part.lowercase()) {
        "morning" -> PartOfDay.MORNING
        "afternoon" -> PartOfDay.AFTERNOON
        "evening", "night" -> PartOfDay.EVENING_OR_NIGHT
        else -> null
    }

    private fun partOfDayTime(part: String): LocalTime? = when (part.lowercase()) {
        "morning" -> LocalTime.of(8, 0)
        "afternoon" -> LocalTime.of(14, 0)
        "evening" -> LocalTime.of(19, 0)
        "night" -> LocalTime.of(21, 0)
        else -> null
    }

    private fun parseDayOfWeek(word: String): DayOfWeek? = when (word.lowercase().trimEnd('.')) {
        "monday", "mon" -> DayOfWeek.MONDAY
        "tuesday", "tues", "tue" -> DayOfWeek.TUESDAY
        "wednesday", "weds", "wed" -> DayOfWeek.WEDNESDAY
        "thursday", "thurs", "thur", "thu" -> DayOfWeek.THURSDAY
        "friday", "fri" -> DayOfWeek.FRIDAY
        "saturday", "sat" -> DayOfWeek.SATURDAY
        "sunday", "sun" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun shortDayLabel(dow: DayOfWeek): String = when (dow) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
    }

    private fun nextDefaultTime(now: ZonedDateTime): ZonedDateTime {
        val base = now.plusMinutes(20)
        val remainder = base.minute % 30
        val addMinutes = if (remainder == 0) 30L else (30 - remainder).toLong()
        return base.plusMinutes(addMinutes).withSecond(0).withNano(0)
    }

    private fun cleanTitle(raw: String): String {
        var s = raw
            .replace(Regex("""[,;]+"""), " ")
            .replace(Regex("""\s+[-–—]+(?=\s|$)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimStart(':', '-', '–', '—', '.', ',', ';')
            .trimEnd(':', '-', '–', '—', ',', ';')
            .trim()
        // Trim only genuinely dangling boilerplate/connectors (preserving phrasal-verb endings on/in/up/out/by).
        s = s.replace(Regex("""^(?:remind\s+me\s+to|to\s+remember|at|with|and)\s+""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""\s+(?:at|with|and|every|proof)$""", RegexOption.IGNORE_CASE), "")
        s = s.trim()
        if (s.isNotEmpty() && s[0].isLowerCase()) {
            s = s[0].uppercaseChar() + s.substring(1)
        }
        return s
    }
}
