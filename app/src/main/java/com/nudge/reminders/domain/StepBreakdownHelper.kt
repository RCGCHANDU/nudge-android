package com.nudge.reminders.domain

import com.nudge.reminders.model.MicroStep
import java.util.UUID

/**
 * Pure-Kotlin helper that turns overwhelming tasks into calm 2-minute starter steps.
 */
object StepBreakdownHelper {

    fun suggestSteps(title: String): List<MicroStep> {
        val lower = title.lowercase()
        val texts = when {
            containsAny(lower, "clean", "tidy", "laundry", "dishes", "room", "desk", "kitchen", "wash") -> listOf(
                "Pick up just 3 things that are out of place",
                "Put on a 2-minute timer and clear one small surface",
                "Finish that spot — stop or keep going if it feels easy"
            )
            containsAny(lower, "bill", "pay", "rent", "tax", "bank", "invoice", "electricity", "money") -> listOf(
                "Open the app or find the bill number",
                "Check the amount due and pick your payment method",
                "Submit payment and save the receipt screenshot"
            )
            containsAny(lower, "call", "email", "message", "text", "reply", "mom", "dad", "doctor", "dentist") -> listOf(
                "Open the contact or message thread",
                "Write one simple opening sentence (no perfection)",
                "Send it or press call before overthinking"
            )
            containsAny(lower, "study", "read", "write", "report", "code", "work", "project", "homework", "plan") -> listOf(
                "Open the doc/file and close distracting tabs",
                "Do the tiniest first chunk (1 paragraph or 5 minutes)",
                "Write down the very next step before stopping"
            )
            containsAny(lower, "vitamin", "med", "pill", "water", "stretch", "walk", "gym", "workout", "exercise", "run") -> listOf(
                "Fill a glass of water or put on your shoes",
                "Start the first 60 seconds gently",
                "Mark it done and take one calm breath"
            )
            containsAny(lower, "buy", "shop", "grocer", "order", "errand", "pickup", "package") -> listOf(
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

    private fun containsAny(text: String, vararg keywords: String): Boolean {
        return keywords.any { text.contains(it) }
    }
}
