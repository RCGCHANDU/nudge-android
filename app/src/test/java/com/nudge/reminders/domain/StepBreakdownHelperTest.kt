package com.nudge.reminders.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun classifiesWorkoutAsFitnessBeforeWorkStudy() {
        val workoutSteps = StepBreakdownHelper.suggestSteps("Morning workout")
        assertEquals(3, workoutSteps.size)
        assertTrue(workoutSteps.any { it.text.contains("shoes", ignoreCase = true) || it.text.contains("60 seconds", ignoreCase = true) })
        assertFalse(workoutSteps.any { it.text.contains("tabs", ignoreCase = true) })

        val workOutSteps = StepBreakdownHelper.suggestSteps("Work out for 20 minutes")
        assertTrue(workOutSteps.any { it.text.contains("60 seconds", ignoreCase = true) })

        val workReportSteps = StepBreakdownHelper.suggestSteps("Finish work report")
        assertTrue(workReportSteps.any { it.text.contains("doc/file", ignoreCase = true) })
    }

    @Test
    fun avoidsSubstringMisclassifications() {
        // "parents" must NOT match "rent" (Bills)
        val parentsSteps = StepBreakdownHelper.suggestSteps("Call parents")
        assertTrue(parentsSteps.any { it.text.contains("contact", ignoreCase = true) || it.text.contains("call", ignoreCase = true) })
        assertFalse(parentsSteps.any { it.text.contains("bill", ignoreCase = true) })

        // "bread" must NOT match "read" (Study/Work)
        val breadSteps = StepBreakdownHelper.suggestSteps("Buy bread")
        assertTrue(breadSteps.any { it.text.contains("order", ignoreCase = true) || it.text.contains("items", ignoreCase = true) })
        assertFalse(breadSteps.any { it.text.contains("doc/file", ignoreCase = true) })

        // "plants" must NOT match "plan" (Study/Work), and "Water plants" must NOT match drinking water
        val plantSteps = StepBreakdownHelper.suggestSteps("Water plants")
        assertTrue(plantSteps.first().text.contains("Water plants"))
        assertFalse(plantSteps.any { it.text.contains("doc/file", ignoreCase = true) })
        assertFalse(plantSteps.any { it.text.contains("glass of water", ignoreCase = true) })

        // "mushrooms" must NOT match "room" (Cleaning)
        val mushroomSteps = StepBreakdownHelper.suggestSteps("Buy mushrooms")
        assertTrue(mushroomSteps.any { it.text.contains("order", ignoreCase = true) || it.text.contains("items", ignoreCase = true) })
        assertFalse(mushroomSteps.any { it.text.contains("surface", ignoreCase = true) })
    }

    @Test
    fun classifiesCleaningAndDrinkingWaterCorrectly() {
        val cleanSteps = StepBreakdownHelper.suggestSteps("Clean kitchen")
        assertTrue(cleanSteps.any { it.text.contains("surface", ignoreCase = true) })

        val waterSteps = StepBreakdownHelper.suggestSteps("Drink water")
        assertTrue(waterSteps.any { it.text.contains("glass of water", ignoreCase = true) })
    }
}
