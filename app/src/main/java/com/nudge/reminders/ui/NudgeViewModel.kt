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
        _parsedPreview.value = if (text.isBlank()) {
            null
        } else {
            applyOverrides(NaturalLanguageParser.parse(text), _overrides.value)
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
        val reminder = Reminder(
            id = UUID.randomUUID().toString(),
            title = parsed.title.ifBlank { raw },
            triggerAtMillis = parsed.triggerAtMillis,
            urgency = parsed.urgency,
            proofType = parsed.proofType,
            requiredSteps = parsed.requiredSteps,
            repeatRule = parsed.repeatRule,
            escalationEnabled = true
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
        _detailReminderId.value = reminderId
    }

    fun closeDetail() {
        if (_pairingReminderId.value == _detailReminderId.value) {
            _pairingReminderId.value = null
        }
        _detailReminderId.value = null
    }

    fun onCheckTapped(reminder: Reminder) {
        if (reminder.isCompleted) {
            val reopened = reminder.copy(
                isCompleted = false,
                completedAtMillis = null,
                triggerAtMillis = maxOf(reminder.triggerAtMillis, System.currentTimeMillis() + 30 * 60_000L),
                escalationStage = 0,
                snoozeCount = 0
            )
            repo.upsert(reopened)
            AlarmScheduler.schedule(getApplication(), reopened)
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
        AlarmScheduler.cancel(getApplication(), reminderId)
        val updated = repo.recordSnooze(reminderId, minutes)
        if (updated != null) {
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
        closeDetail()
        _statusMessage.value = "Deleted"
    }

    fun generateStarterSteps(reminderId: String) {
        val reminder = repo.getById(reminderId) ?: return
        val steps = StepBreakdownHelper.suggestSteps(reminder.title)
        repo.updateMicroSteps(reminderId, steps)
    }

    fun addCustomStep(reminderId: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val reminder = repo.getById(reminderId) ?: return
        val updated = reminder.microSteps + MicroStep(id = UUID.randomUUID().toString(), text = cleaned)
        repo.updateMicroSteps(reminderId, updated)
    }

    fun toggleStep(reminderId: String, stepId: String) {
        val reminder = repo.getById(reminderId) ?: return
        val updated = reminder.microSteps.map {
            if (it.id == stepId) it.copy(done = !it.done) else it
        }
        repo.updateMicroSteps(reminderId, updated)
    }

    fun deleteStep(reminderId: String, stepId: String) {
        val reminder = repo.getById(reminderId) ?: return
        repo.updateMicroSteps(reminderId, reminder.microSteps.filterNot { it.id == stepId })
    }

    fun updateProofType(reminderId: String, proofType: ProofType) {
        val reminder = repo.getById(reminderId) ?: return
        repo.upsert(reminder.copy(proofType = proofType))
    }

    fun updateUrgency(reminderId: String, urgency: UrgencyLevel) {
        val reminder = repo.getById(reminderId) ?: return
        repo.upsert(reminder.copy(urgency = urgency))
    }

    fun toggleEscalation(reminderId: String) {
        val reminder = repo.getById(reminderId) ?: return
        repo.upsert(reminder.copy(escalationEnabled = !reminder.escalationEnabled))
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
        return base.copy(
            urgency = overrides.urgency ?: base.urgency,
            proofType = overrides.proofType ?: base.proofType,
            repeatRule = overrides.repeatRule ?: base.repeatRule,
            requiredSteps = overrides.requiredSteps ?: base.requiredSteps
        )
    }
}
