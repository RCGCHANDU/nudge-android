package com.nudge.reminders.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.domain.NaturalLanguageParser
import com.nudge.reminders.domain.StepBreakdownHelper
import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.ParsedReminder
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

enum class ReminderTab(val label: String) {
    TODAY("Today"),
    UPCOMING("Upcoming"),
    DONE("Done")
}

data class DraftOverrides(
    val urgency: UrgencyLevel? = null,
    val proofType: ProofType? = null,
    val repeatRule: RepeatRule? = null,
    val requiredSteps: Int? = null
)

class NudgeViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ReminderRepository.getInstance(application)
    val reminders: StateFlow<List<Reminder>> = repo.reminders

    private val _selectedTab = MutableStateFlow(ReminderTab.TODAY)
    val selectedTab: StateFlow<ReminderTab> = _selectedTab.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _parsedPreview = MutableStateFlow<ParsedReminder?>(null)
    val parsedPreview: StateFlow<ParsedReminder?> = _parsedPreview.asStateFlow()

    private val _overrides = MutableStateFlow(DraftOverrides())
    val overrides: StateFlow<DraftOverrides> = _overrides.asStateFlow()

    private val _detailReminderId = MutableStateFlow<String?>(null)
    val detailReminderId: StateFlow<String?> = _detailReminderId.asStateFlow()

    private val _proofReminderId = MutableStateFlow<String?>(null)
    val proofReminderId: StateFlow<String?> = _proofReminderId.asStateFlow()

    private val _pairingReminderId = MutableStateFlow<String?>(null)
    val pairingReminderId: StateFlow<String?> = _pairingReminderId.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun selectTab(tab: ReminderTab) {
        _selectedTab.value = tab
    }

    fun onInputChanged(text: String) {
        _inputText.value = text
        if (text.isBlank()) {
            _overrides.value = DraftOverrides()
            _parsedPreview.value = null
        } else {
            _parsedPreview.value = applyOverrides(NaturalLanguageParser.parse(text), _overrides.value)
        }
    }

    fun cycleDraftUrgency() {
        val current = effectiveDraftUrgency()
        val next = if (current == UrgencyLevel.CALM) UrgencyLevel.URGENT else UrgencyLevel.CALM
        updateOverrides(_overrides.value.copy(urgency = next))
    }

    fun cycleDraftProof() {
        val values = ProofType.entries
        val current = effectiveDraftProof()
        val next = values[(values.indexOf(current) + 1) % values.size]
        updateOverrides(_overrides.value.copy(proofType = next))
    }

    fun cycleDraftRepeat() {
        val values = RepeatRule.entries
        val current = effectiveDraftRepeat()
        val next = values[(values.indexOf(current) + 1) % values.size]
        updateOverrides(_overrides.value.copy(repeatRule = next))
    }

    fun addDraftReminder() {
        val raw = _inputText.value.trim()
        if (raw.isEmpty()) return

        val parsed = applyOverrides(NaturalLanguageParser.parse(raw), _overrides.value)
        val triggerZdt = Instant.ofEpochMilli(parsed.triggerAtMillis).atZone(ZoneId.systemDefault())
        val reminder = Reminder(
            id = UUID.randomUUID().toString(),
            title = parsed.title.ifBlank { raw },
            triggerAtMillis = parsed.triggerAtMillis,
            urgency = parsed.urgency,
            proofType = parsed.proofType,
            requiredSteps = parsed.requiredSteps,
            repeatRule = parsed.repeatRule,
            escalationEnabled = true,
            anchorHour = triggerZdt.hour,
            anchorMinute = triggerZdt.minute
        )
        repo.upsert(reminder)
        AlarmScheduler.schedule(getApplication(), reminder)

        _inputText.value = ""
        _parsedPreview.value = null
        _overrides.value = DraftOverrides()
        _statusMessage.value = "Scheduled \"${reminder.title}\""
    }

    fun fillExample(example: String) {
        _overrides.value = DraftOverrides()
        onInputChanged(example)
    }

    fun openDetail(reminderId: String) {
        if (_pairingReminderId.value != null && _pairingReminderId.value != reminderId) {
            _pairingReminderId.value = null
        }
        _detailReminderId.value = reminderId
    }

    fun closeDetail() {
        _pairingReminderId.value = null
        _detailReminderId.value = null
    }

    fun restoreProofReminder(reminderId: String?) {
        if (reminderId.isNullOrBlank()) return
        val reminder = repo.getById(reminderId)
        if (reminder != null && !reminder.isCompleted) {
            _proofReminderId.value = reminderId
        }
    }

    fun onCheckTapped(reminder: Reminder) {
        if (reminder.isCompleted) {
            val reopened = repo.reopen(reminder.id) ?: return
            AlarmScheduler.schedule(getApplication(), reopened)
            _statusMessage.value = "Reopened \"${reopened.title}\""
            return
        }
        if (reminder.proofType != ProofType.NONE) {
            _proofReminderId.value = reminder.id
        } else {
            completeReminder(reminder.id, proofNote = null)
        }
    }

    fun closeProofDialog() {
        _proofReminderId.value = null
    }

    fun completeReminder(reminderId: String, proofNote: String?) {
        val existing = repo.getById(reminderId)
        if (existing == null || existing.isCompleted) {
            if (_proofReminderId.value == reminderId) {
                _proofReminderId.value = null
            }
            return
        }
        val nextOccurrence = repo.markCompleted(reminderId, proofNote)
        AlarmScheduler.cancel(getApplication(), reminderId)
        if (nextOccurrence != null) {
            AlarmScheduler.schedule(getApplication(), nextOccurrence)
            _statusMessage.value = "Done — next one scheduled"
        } else {
            _statusMessage.value = "Done"
        }
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
    }

    fun snoozeReminder(reminderId: String, minutes: Long = 10L) {
        val updated = repo.recordSnooze(reminderId, minutes)
        if (updated != null) {
            AlarmScheduler.cancel(getApplication(), reminderId)
            AlarmScheduler.schedule(getApplication(), updated)
            _statusMessage.value = if (updated.snoozeCount >= 2 && updated.microSteps.isEmpty()) {
                "Snoozed ${minutes}m — tap it to break into tiny steps"
            } else {
                "Snoozed ${minutes}m"
            }
        }
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
    }

    fun deleteReminder(reminderId: String) {
        AlarmScheduler.cancel(getApplication(), reminderId)
        repo.delete(reminderId)
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
        if (_pairingReminderId.value == reminderId) {
            _pairingReminderId.value = null
        }
        closeDetail()
        _statusMessage.value = "Deleted"
    }

    fun generateStarterSteps(reminderId: String) {
        repo.update(reminderId) { current ->
            if (current.microSteps.isNotEmpty()) {
                current
            } else {
                current.copy(microSteps = StepBreakdownHelper.suggestSteps(current.title))
            }
        }
    }

    fun addCustomStep(reminderId: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        repo.update(reminderId) { current ->
            current.copy(
                microSteps = current.microSteps + MicroStep(id = UUID.randomUUID().toString(), text = cleaned)
            )
        }
    }

    fun toggleStep(reminderId: String, stepId: String) {
        repo.update(reminderId) { current ->
            current.copy(
                microSteps = current.microSteps.map {
                    if (it.id == stepId) it.copy(done = !it.done) else it
                }
            )
        }
    }

    fun deleteStep(reminderId: String, stepId: String) {
        repo.update(reminderId) { current ->
            current.copy(microSteps = current.microSteps.filterNot { it.id == stepId })
        }
    }

    fun updateProofType(reminderId: String, proofType: ProofType) {
        if (proofType != ProofType.NFC && _pairingReminderId.value == reminderId) {
            _pairingReminderId.value = null
        }
        repo.update(reminderId) { current ->
            current.copy(proofType = proofType)
        }
    }

    fun unpairNfcTag(reminderId: String) {
        if (_pairingReminderId.value == reminderId) {
            _pairingReminderId.value = null
        }
        repo.update(reminderId) { current ->
            current.copy(nfcTagId = null)
        }
        _statusMessage.value = "Unpaired NFC tag — any tag will work now"
    }

    fun updateUrgency(reminderId: String, urgency: UrgencyLevel) {
        var previousUrgency: UrgencyLevel? = null
        val updated = repo.update(reminderId) { current ->
            previousUrgency = current.urgency
            when {
                current.urgency == urgency -> current
                urgency == UrgencyLevel.CALM -> current.copy(
                    urgency = UrgencyLevel.CALM,
                    escalationStage = 0,
                    followUpCount = 0
                )
                else -> current.copy(
                    urgency = UrgencyLevel.URGENT,
                    followUpCount = 0
                )
            }
        } ?: return

        if (previousUrgency == urgency) return

        if (urgency == UrgencyLevel.CALM) {
            AlarmScheduler.cancelFollowUp(getApplication(), reminderId)
        } else if (!updated.isCompleted) {
            AlarmScheduler.cancelFollowUp(getApplication(), reminderId)
            if (updated.triggerAtMillis > System.currentTimeMillis()) {
                AlarmScheduler.schedule(getApplication(), updated)
            } else if (updated.escalationEnabled) {
                AlarmScheduler.scheduleFollowUp(getApplication(), updated, 5L)
            }
        }
    }

    fun toggleEscalation(reminderId: String) {
        val updated = repo.update(reminderId) { current ->
            val nextEnabled = !current.escalationEnabled
            current.copy(
                escalationEnabled = nextEnabled,
                escalationStage = if (!nextEnabled) 0 else current.escalationStage,
                followUpCount = if (!nextEnabled) 0 else current.followUpCount
            )
        } ?: return

        if (!updated.escalationEnabled) {
            AlarmScheduler.cancelFollowUp(getApplication(), reminderId)
        }
    }

    fun startNfcPairing(reminderId: String) {
        _pairingReminderId.value = reminderId
        _statusMessage.value = "Hold an NFC tag to the back of your Pixel"
    }

    fun cancelNfcPairing() {
        _pairingReminderId.value = null
    }

    fun onNfcTagScanned(tagHexId: String): Boolean {
        val pairingId = _pairingReminderId.value
        if (pairingId != null) {
            repo.pairNfcTag(pairingId, tagHexId)
            _pairingReminderId.value = null
            _statusMessage.value = "Paired NFC tag ${tagHexId.takeLast(8)}"
            return true
        }
        return false
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private fun updateOverrides(next: DraftOverrides) {
        _overrides.value = next
        val raw = _inputText.value
        if (raw.isNotBlank()) {
            _parsedPreview.value = applyOverrides(NaturalLanguageParser.parse(raw), next)
        }
    }

    private fun effectiveDraftUrgency(): UrgencyLevel =
        _overrides.value.urgency ?: _parsedPreview.value?.urgency ?: UrgencyLevel.CALM

    private fun effectiveDraftProof(): ProofType =
        _overrides.value.proofType ?: _parsedPreview.value?.proofType ?: ProofType.NONE

    private fun effectiveDraftRepeat(): RepeatRule =
        _overrides.value.repeatRule ?: _parsedPreview.value?.repeatRule ?: RepeatRule.NONE

    private fun applyOverrides(base: ParsedReminder, overrides: DraftOverrides): ParsedReminder {
        val effectiveRepeat = overrides.repeatRule ?: base.repeatRule
        var adjustedTrigger = base.triggerAtMillis

        if (effectiveRepeat == RepeatRule.WEEKDAYS) {
            val zone = ZoneId.systemDefault()
            var dt = Instant.ofEpochMilli(adjustedTrigger).atZone(zone)
            while (dt.dayOfWeek == DayOfWeek.SATURDAY || dt.dayOfWeek == DayOfWeek.SUNDAY) {
                dt = dt.plusDays(1)
            }
            adjustedTrigger = dt.toInstant().toEpochMilli()
        } else if (overrides.repeatRule == RepeatRule.HOURLY_2 && base.repeatRule != RepeatRule.HOURLY_2) {
            val now = System.currentTimeMillis()
            if (adjustedTrigger <= now) {
                adjustedTrigger = now + 2 * 60 * 60_000L
            }
        }

        return base.copy(
            triggerAtMillis = adjustedTrigger,
            urgency = overrides.urgency ?: base.urgency,
            proofType = overrides.proofType ?: base.proofType,
            repeatRule = effectiveRepeat,
            requiredSteps = overrides.requiredSteps ?: base.requiredSteps
        )
    }
}
