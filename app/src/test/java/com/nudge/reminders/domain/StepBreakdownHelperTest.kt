package com.nudge.reminders.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepBreakdownHelperTest {

    @Test
    fun returnsThreeTailoredStepsForBills() {
        val steps = StepBreakdownHelper.suggestSteps("Pay electricity bill")
        assertEquals(3, steps.size)
        assertTrue(steps.all { it.text.isNotBlank() && !it.done })
        assertTrue(steps.any { it.text.contains("bill", ignoreCase = true) || it.text.contains("payment", ignoreCase = true) })
    }

    @Test
    fun returnsThreeFallbackStepsForGenericTask() {
        val steps = StepBreakdownHelper.suggestSteps("Sort old notebooks")
        assertEquals(3, steps.size)
        assertTrue(steps.first().text.contains("Sort old notebooks"))
    }
}
