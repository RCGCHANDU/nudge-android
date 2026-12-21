package com.nudge.reminders.domain

import com.nudge.reminders.model.MicroStep
import java.util.UUID

/**
 * Pure-Kotlin helper that turns overwhelming tasks into calm 2-minute starter steps.
 */
object StepBreakdownHelper {

    private val cleaningRegex = Regex(
        """\b(?:clean(?:ing|ed|s)?|tidy(?:ing)?|laundry|dish(?:es)?|(?:bed|bath|living\s+)?room|desk|kitchen|wash(?:ing)?|vacuum(?:ing)?|sweep(?:ing)?|mop(?:ping)?|declutter(?:ing)?|trash)\b""",
        RegexOption.IGNORE_CASE
    )
    private val billsRegex = Regex(
        """\b(?:bills?|pay(?:ing|ment)?|rent|tax(?:es)?|bank(?:ing)?|invoices?|electricity|money|utilit(?:y|ies)|insurance)\b""",
        RegexOption.IGNORE_CASE
    )
    private val communicationRegex = Regex(
        """\b(?:call(?:ing|s)?|e-?mails?|messages?|text(?:ing|s)?|repl(?:y|ying|ies)|mom|dad|parents?|doctor|dentist)\b""",
        RegexOption.IGNORE_CASE
    )
    private val fitnessRegex = Regex(
        """\b(?:vitamins?|meds?|medications?|medicines?|pills?|water(?!\s+(?:the\s+)?(?:plants?|garden|lawn|flowers?|grass|yard)\b)|stretch(?:ing)?|walk(?:ing|s)?|gym|work\s*outs?|exercis(?:e|ing|es)|run(?:ning)?|jog(?:ging)?|yoga)\b""",
        RegexOption.IGNORE_CASE
    )
    private val studyWorkRegex = Regex(
        """\b(?:stud(?:y|ying|ies)|read(?:ing)?|writ(?:e|ing)|reports?|cod(?:e|ing)|work(?:ing)?|projects?|homework|plan(?:ning|s)?|essay|slides?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val shoppingRegex = Regex(
        """\b(?:buy(?:ing)?|shop(?:ping)?|grocer(?:y|ies)|order(?:ing)?|errands?|pick\s*up|packages?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun suggestSteps(title: String): List<MicroStep> {
        val texts = when {
            cleaningRegex.containsMatchIn(title) -> listOf(
                "Pick up just 3 things that are out of place",
                "Put on a 2-minute timer and clear one small surface",
                "Finish that spot — stop or keep going if it feels easy"
            )
            billsRegex.containsMatchIn(title) -> listOf(
                "Open the app or find the bill number",
                "Check the amount due and pick your payment method",
                "Submit payment and save the receipt screenshot"
            )
            communicationRegex.containsMatchIn(title) -> listOf(
                "Open the contact or message thread",
                "Write one simple opening sentence (no perfection)",
                "Send it or press call before overthinking"
            )
            fitnessRegex.containsMatchIn(title) -> listOf(
                "Fill a glass of water or put on your shoes",
                "Start the first 60 seconds gently",
                "Mark it done and take one calm breath"
            )
            studyWorkRegex.containsMatchIn(title) -> listOf(
                "Open the doc/file and close distracting tabs",
                "Do the tiniest first chunk (1 paragraph or 5 minutes)",
                "Write down the very next step before stopping"
            )
            shoppingRegex.containsMatchIn(title) -> listOf(
                "Check what you already have at home",
                "List just the top 1–3 items needed",
                "Place the order or grab your bag and keys"
            )
            else -> listOf(
                "Take 30 seconds to gather what you need for \"$title\"",
                "Do the smallest possible first 2-minute piece",
                "Wrap up or note where you stopped"
            )
        }
        return texts.map { MicroStep(id = UUID.randomUUID().toString(), text = it, done = false) }
    }
}
