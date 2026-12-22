package com.nudge.reminders.alarm

import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.UrgencyLevel

/**
 * Pure-Kotlin rolling-horizon alarm planner that keeps scheduled AlarmManager entries
 * well below Android's hard 500-alarm per-UID ceiling.
 */
object AlarmSchedulePlanner {

    /**
     * Reserve ~100 slots out of Android's 500-alarm per-UID limit for follow-ups,
     * snoozes, and the single rolling-window refill alarm.
     */
    const val MAX_SCHEDULED_PRIMARY_ALARMS = 400

    const val STALE_OVERDUE_WINDOW_MS = 24L * 60L * 60L * 1000L
    const val INITIAL_OVERDUE_DELAY_MS = 5_000L
    const val OVERDUE_STAGGER_STEP_MS = 15_000L
    const val REFILL_LEAD_TIME_MS = 5L * 60L * 1000L

    data class ScheduledAlarmEntry(
        val reminderId: String,
        val triggerAtMillis: Long,
        val isFollowUp: Boolean
    )

    data class ReschedulePlan(
        val toSchedule: List<ScheduledAlarmEntry>,
        val toCancelFully: List<String>,
        val toCancelAlarmsOnly: List<String>,
        val refillTriggerAtMillis: Long?
    )

    data class FutureWindowPlan(
        val window: List<ScheduledAlarmEntry>,
        val deferredIds: List<String>,
        val refillTriggerAtMillis: Long?
    )

    private data class Candidate(
        val reminder: Reminder,
        val isOverdue: Boolean,
        val isFollowUp: Boolean
    )

    /**
     * Plans a full reschedule (boot, package replace, exact-alarm permission toggle, backup import).
     * Eligible overdue + future uncompleted reminders are ordered by [Reminder.triggerAtMillis] ASC
     * and capped at [maxPrimaryAlarms]; anything beyond the window is cancelled and replenished later
     * when alarms fire/complete/delete or at [ReschedulePlan.refillTriggerAtMillis].
     */
    fun planRescheduleAll(
        reminders: List<Reminder>,
        nowMillis: Long,
        calmFollowUpMinutes: Int,
        maxPrimaryAlarms: Int = MAX_SCHEDULED_PRIMARY_ALARMS
    ): ReschedulePlan {
        val safeMax = maxPrimaryAlarms.coerceAtLeast(1)
        val toCancelFully = mutableListOf<String>()
        val toCancelAlarmsOnly = mutableListOf<String>()
        val candidates = mutableListOf<Candidate>()

        reminders.forEach { reminder ->
            if (reminder.isCompleted) {
                toCancelFully.add(reminder.id)
                return@forEach
            }

            if (reminder.triggerAtMillis >= nowMillis) {
                candidates.add(
                    Candidate(
                        reminder = reminder,
                        isOverdue = false,
                        isFollowUp = false
                    )
                )
            } else {
                val overdueMs = nowMillis - reminder.triggerAtMillis
                val isRecent = overdueMs <= STALE_OVERDUE_WINDOW_MS
                val isUrgent = reminder.urgency == UrgencyLevel.URGENT
                if (!isRecent && !isUrgent) {
                    toCancelAlarmsOnly.add(reminder.id)
                    return@forEach
                }

                val isFollowUp = reminder.followUpCount > 0
                if (isFollowUp) {
                    if (!reminder.escalationEnabled) {
                        toCancelAlarmsOnly.add(reminder.id)
                        return@forEach
                    }
                    val priorDelay = EscalationEngine.nextFollowUpDelayMinutes(
                        stage = reminder.escalationStage,
                        urgency = reminder.urgency,
                        followUpCount = (reminder.followUpCount - 1).coerceAtLeast(0),
                        calmFollowUpMinutes = calmFollowUpMinutes
                    )
                    if (priorDelay == null) {
                        toCancelAlarmsOnly.add(reminder.id)
                        return@forEach
                    }
                }

                candidates.add(
                    Candidate(
                        reminder = reminder,
                        isOverdue = true,
                        isFollowUp = isFollowUp
                    )
                )
            }
        }

        val sorted = candidates.sortedWith(
            compareBy<Candidate> { it.reminder.triggerAtMillis }
                .thenBy { it.reminder.id }
        )

        val selected = sorted.take(safeMax)
        val deferred = sorted.drop(safeMax)
        deferred.forEach { toCancelAlarmsOnly.add(it.reminder.id) }

        var overdueIndex = 0
        val toSchedule = selected.map { candidate ->
            val target = if (candidate.isOverdue) {
                val staggered = nowMillis + INITIAL_OVERDUE_DELAY_MS + overdueIndex * OVERDUE_STAGGER_STEP_MS
                overdueIndex += 1
                staggered
            } else {
                maxOf(candidate.reminder.triggerAtMillis, nowMillis + 1_000L)
            }
            ScheduledAlarmEntry(
                reminderId = candidate.reminder.id,
                triggerAtMillis = target,
                isFollowUp = candidate.isFollowUp
            )
        }

        val refillTrigger = computeRefillTriggerAtMillis(
            scheduled = toSchedule,
            firstDeferredOriginalTrigger = deferred.firstOrNull()?.reminder?.triggerAtMillis,
            nowMillis = nowMillis
        )

        return ReschedulePlan(
            toSchedule = toSchedule,
            toCancelFully = toCancelFully,
            toCancelAlarmsOnly = toCancelAlarmsOnly,
            refillTriggerAtMillis = refillTrigger
        )
    }

    /**
     * Plans the rolling window of active uncompleted *future* primary alarms during live operation
     * (when a reminder is added, updated, cancelled, completed, fired, or when the refill alarm fires).
     * Never re-schedules already-fired overdue reminders.
     */
    fun planFutureWindow(
        reminders: List<Reminder>,
        nowMillis: Long,
        maxPrimaryAlarms: Int = MAX_SCHEDULED_PRIMARY_ALARMS,
        excludeReminderId: String? = null,
        includeReminder: Reminder? = null
    ): FutureWindowPlan {
        val safeMax = maxPrimaryAlarms.coerceAtLeast(1)
        val byId = LinkedHashMap<String, Reminder>()
        reminders.forEach { r ->
            if (!r.isCompleted && r.id != excludeReminderId && r.triggerAtMillis >= nowMillis) {
                byId[r.id] = r
            }
        }
        if (includeReminder != null && !includeReminder.isCompleted && includeReminder.id != excludeReminderId) {
            byId[includeReminder.id] = includeReminder
        }

        val sorted = byId.values
            .map { r ->
                ScheduledAlarmEntry(
                    reminderId = r.id,
                    triggerAtMillis = maxOf(r.triggerAtMillis, nowMillis + 1_000L),
                    isFollowUp = false
                )
            }
            .sortedWith(
                compareBy<ScheduledAlarmEntry> { it.triggerAtMillis }
                    .thenBy { it.reminderId }
            )

        val window = sorted.take(safeMax)
        val deferred = sorted.drop(safeMax)

        val refillTrigger = computeRefillTriggerAtMillis(
            scheduled = window,
            firstDeferredOriginalTrigger = deferred.firstOrNull()?.triggerAtMillis,
            nowMillis = nowMillis
        )

        return FutureWindowPlan(
            window = window,
            deferredIds = deferred.map { it.reminderId },
            refillTriggerAtMillis = refillTrigger
        )
    }

    private fun computeRefillTriggerAtMillis(
        scheduled: List<ScheduledAlarmEntry>,
        firstDeferredOriginalTrigger: Long?,
        nowMillis: Long
    ): Long? {
        if (firstDeferredOriginalTrigger == null) return null
        val firstDeferredTrigger = maxOf(firstDeferredOriginalTrigger, nowMillis + 1_000L)
        val earliestScheduled = scheduled.minOfOrNull { it.triggerAtMillis } ?: firstDeferredTrigger
        val idealRefill = maxOf(earliestScheduled + 1_000L, firstDeferredTrigger - REFILL_LEAD_TIME_MS)
        return maxOf(nowMillis + 1_000L, minOf(firstDeferredTrigger, idealRefill))
    }
}
