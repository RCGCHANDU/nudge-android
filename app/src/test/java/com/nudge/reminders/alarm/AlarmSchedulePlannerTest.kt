package com.nudge.reminders.alarm

import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.UrgencyLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmSchedulePlannerTest {

    private val now = 1_700_000_000_000L

    @Test
    fun rescheduleAllCapsAt400PrimaryAlarmsFor511FutureRemindersAndSchedulesRefill() {
        // Create 511 future reminders in reverse chronological order to verify ascending sort.
        val reminders = (511 downTo 1).map { i ->
            Reminder(
                id = "rem-%03d".format(i),
                title = "Reminder $i",
                triggerAtMillis = now + i * 60_000L
            )
        }

        val plan = AlarmSchedulePlanner.planRescheduleAll(
            reminders = reminders,
            nowMillis = now,
            calmFollowUpMinutes = 15
        )

        assertEquals(AlarmSchedulePlanner.MAX_SCHEDULED_PRIMARY_ALARMS, plan.toSchedule.size)
        assertEquals(0, plan.toCancelFully.size)
        assertEquals(111, plan.toCancelAlarmsOnly.size)

        // Earliest 400 reminders (rem-001..rem-400) are scheduled in ascending order.
        assertEquals("rem-001", plan.toSchedule.first().reminderId)
        assertEquals("rem-400", plan.toSchedule.last().reminderId)
        assertTrue(plan.toSchedule.all { !it.isFollowUp })

        // Remaining 111 reminders (rem-401..rem-511) are deferred and cancelled.
        assertTrue("rem-401" in plan.toCancelAlarmsOnly)
        assertTrue("rem-511" in plan.toCancelAlarmsOnly)
        assertFalse("rem-400" in plan.toCancelAlarmsOnly)

        // Refill alarm is scheduled before the first deferred reminder (rem-401 at +401m).
        val firstDeferredTrigger = now + 401 * 60_000L
        val refill = plan.refillTriggerAtMillis
        assertNotNull(refill)
        assertTrue(refill!! >= now + 1_000L)
        assertTrue(refill <= firstDeferredTrigger)
        assertEquals(firstDeferredTrigger - AlarmSchedulePlanner.REFILL_LEAD_TIME_MS, refill)
    }

    @Test
    fun rescheduleAllAtExactCapHasNoDeferredAndNoRefillAlarm() {
        val reminders = (1..AlarmSchedulePlanner.MAX_SCHEDULED_PRIMARY_ALARMS).map { i ->
            Reminder(
                id = "r-$i",
                title = "Reminder $i",
                triggerAtMillis = now + i * 60_000L
            )
        }

        val plan = AlarmSchedulePlanner.planRescheduleAll(
            reminders = reminders,
            nowMillis = now,
            calmFollowUpMinutes = 15
        )

        assertEquals(AlarmSchedulePlanner.MAX_SCHEDULED_PRIMARY_ALARMS, plan.toSchedule.size)
        assertTrue(plan.toCancelFully.isEmpty())
        assertTrue(plan.toCancelAlarmsOnly.isEmpty())
        assertNull(plan.refillTriggerAtMillis)
    }

    @Test
    fun rescheduleAllPrioritizesEligibleOverdueStaggersThemAndCancelsCompletedAndStale() {
        val completed = Reminder(
            id = "done",
            title = "Done",
            triggerAtMillis = now + 10_000L,
            isCompleted = true
        )
        val staleCalm = Reminder(
            id = "stale-calm",
            title = "Old calm",
            triggerAtMillis = now - AlarmSchedulePlanner.STALE_OVERDUE_WINDOW_MS - 60_000L,
            urgency = UrgencyLevel.CALM
        )
        val staleUrgent = Reminder(
            id = "stale-urgent",
            title = "Old urgent",
            triggerAtMillis = now - AlarmSchedulePlanner.STALE_OVERDUE_WINDOW_MS - 60_000L,
            urgency = UrgencyLevel.URGENT
        )
        val recentOverdueFollowUp = Reminder(
            id = "overdue-followup",
            title = "Active follow-up",
            triggerAtMillis = now - 10 * 60_000L,
            escalationEnabled = true,
            escalationStage = EscalationEngine.STAGE_FOLLOW_UP,
            followUpCount = 1
        )
        val exhaustedOverdueFollowUp = Reminder(
            id = "exhausted-followup",
            title = "Exhausted follow-up",
            triggerAtMillis = now - 5 * 60_000L,
            escalationEnabled = true,
            escalationStage = EscalationEngine.STAGE_URGENT_ALERT,
            followUpCount = EscalationEngine.MAX_STAGE_2_FOLLOW_UPS + 1
        )
        val futureEarly = Reminder(
            id = "future-1",
            title = "Future 1",
            triggerAtMillis = now + 60_000L
        )
        val futureLate = Reminder(
            id = "future-2",
            title = "Future 2",
            triggerAtMillis = now + 120_000L
        )

        val plan = AlarmSchedulePlanner.planRescheduleAll(
            reminders = listOf(
                completed,
                staleCalm,
                staleUrgent,
                recentOverdueFollowUp,
                exhaustedOverdueFollowUp,
                futureEarly,
                futureLate
            ),
            nowMillis = now,
            calmFollowUpMinutes = 15,
            maxPrimaryAlarms = 3
        )

        assertEquals(listOf("done"), plan.toCancelFully)
        assertTrue("stale-calm" in plan.toCancelAlarmsOnly)
        assertTrue("exhausted-followup" in plan.toCancelAlarmsOnly)
        // With cap=3, eligible order is: stale-urgent, overdue-followup, future-1; future-2 is deferred.
        assertTrue("future-2" in plan.toCancelAlarmsOnly)

        assertEquals(3, plan.toSchedule.size)
        assertEquals("stale-urgent", plan.toSchedule[0].reminderId)
        assertFalse(plan.toSchedule[0].isFollowUp)
        assertEquals(now + AlarmSchedulePlanner.INITIAL_OVERDUE_DELAY_MS, plan.toSchedule[0].triggerAtMillis)

        assertEquals("overdue-followup", plan.toSchedule[1].reminderId)
        assertTrue(plan.toSchedule[1].isFollowUp)
        assertEquals(
            now + AlarmSchedulePlanner.INITIAL_OVERDUE_DELAY_MS + AlarmSchedulePlanner.OVERDUE_STAGGER_STEP_MS,
            plan.toSchedule[1].triggerAtMillis
        )

        assertEquals("future-1", plan.toSchedule[2].reminderId)
        assertFalse(plan.toSchedule[2].isFollowUp)
        assertEquals(now + 60_000L, plan.toSchedule[2].triggerAtMillis)

        assertNotNull(plan.refillTriggerAtMillis)
    }

    @Test
    fun planFutureWindowExcludesOverdueAndPromotesDeferredOnFireOrDelete() {
        val overdueAlreadyFired = Reminder(
            id = "overdue-0",
            title = "Already fired",
            triggerAtMillis = now - 60_000L
        )
        val futureReminders = (1..405).map { i ->
            Reminder(
                id = "f-%03d".format(i),
                title = "Future $i",
                triggerAtMillis = now + i * 60_000L
            )
        }
        val all = listOf(overdueAlreadyFired) + futureReminders

        // Initial future window skips overdue-0 and picks f-001..f-400.
        val initial = AlarmSchedulePlanner.planFutureWindow(reminders = all, nowMillis = now)
        assertEquals(400, initial.window.size)
        assertEquals("f-001", initial.window.first().reminderId)
        assertEquals("f-400", initial.window.last().reminderId)
        assertEquals(listOf("f-401", "f-402", "f-403", "f-404", "f-405"), initial.deferredIds)
        assertNotNull(initial.refillTriggerAtMillis)

        // When f-001 fires or is deleted (excluded), f-401 is promoted into the window.
        val afterFire = AlarmSchedulePlanner.planFutureWindow(
            reminders = all,
            nowMillis = now,
            excludeReminderId = "f-001"
        )
        assertEquals(400, afterFire.window.size)
        assertEquals("f-002", afterFire.window.first().reminderId)
        assertEquals("f-401", afterFire.window.last().reminderId)
        assertEquals(listOf("f-402", "f-403", "f-404", "f-405"), afterFire.deferredIds)
    }

    @Test
    fun planFutureWindowEvictsOldBoundaryWhenEarlierReminderAddedAndClearsRefillWhenShrunkToCap() {
        val base = (1..401).map { i ->
            Reminder(
                id = "r-%03d".format(i),
                title = "Reminder $i",
                triggerAtMillis = now + (i + 10) * 60_000L
            )
        }

        // Adding a new earliest reminder pushes r-400 to deferredIds.first().
        val urgentNew = Reminder(
            id = "r-new",
            title = "Urgent new",
            triggerAtMillis = now + 30_000L
        )
        val withNew = AlarmSchedulePlanner.planFutureWindow(
            reminders = base,
            nowMillis = now,
            includeReminder = urgentNew
        )
        assertEquals("r-new", withNew.window.first().reminderId)
        assertEquals("r-399", withNew.window.last().reminderId)
        assertEquals(listOf("r-400", "r-401"), withNew.deferredIds)
        assertNotNull(withNew.refillTriggerAtMillis)

        // Removing r-001 from the 401-item list drops total to 400, promoting r-401 and clearing refill.
        val shrunk = AlarmSchedulePlanner.planFutureWindow(
            reminders = base,
            nowMillis = now,
            excludeReminderId = "r-001"
        )
        assertEquals(400, shrunk.window.size)
        assertEquals("r-401", shrunk.window.last().reminderId)
        assertTrue(shrunk.deferredIds.isEmpty())
        assertNull(shrunk.refillTriggerAtMillis)
    }

    @Test
    fun refillTriggerHandlesClusteredSimultaneousAlarmsSafely() {
        val clusterTime = now + 10 * 60_000L
        val reminders = (1..400).map { i ->
            Reminder(
                id = "c-%03d".format(i),
                title = "Cluster $i",
                triggerAtMillis = clusterTime
            )
        } + Reminder(
            id = "c-401",
            title = "Just after cluster",
            triggerAtMillis = clusterTime + 30_000L
        )

        val plan = AlarmSchedulePlanner.planFutureWindow(reminders = reminders, nowMillis = now)
        val refill = plan.refillTriggerAtMillis
        assertNotNull(refill)
        // Fires 1 second after the cluster (after slots free up) and before c-401 (+30s).
        assertEquals(clusterTime + 1_000L, refill)
    }
}
