package com.nudge.reminders.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.data.ProofPhotoStore
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.domain.NaturalLanguageParser
import com.nudge.reminders.domain.StepBreakdownHelper
import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.NoteProofDefaults
import com.nudge.reminders.model.NudgeSettings
import com.nudge.reminders.model.ParsedReminder
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import com.nudge.reminders.widget.NudgeWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val triggerAtMillis: Long? = null,
    val urgency: UrgencyLevel? = null,
    val proofType: ProofType? = null,
    val repeatRule: RepeatRule? = null,
    val customDays: Set<Int>? = null,
    val repeatIntervalValue: Int? = null,
    val repeatIntervalUnit: RepeatIntervalUnit? = null,
    val requiredSteps: Int? = null
)

sealed interface UndoAction {
    data class RestoreDeleted(val reminder: Reminder) : UndoAction
    data class UndoComplete(
        val completedId: String,
        val spawnedNextId: String?,
        val previousSnapshot: Reminder,
        val savedProofPhotoPath: String? = null
    ) : UndoAction
    data class RestoreCleared(val items: List<Reminder>) : UndoAction
}

data class StatusNotice(
    val id: Long,
    val message: String,
    val undoAction: UndoAction? = null
)

class NudgeViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ReminderRepository.getInstance(application)
    private val settingsRepo = SettingsRepository.getInstance(application)

    val reminders: StateFlow<List<Reminder>> = repo.reminders
    val settings: StateFlow<NudgeSettings> = settingsRepo.settings

    private val _selectedTab = MutableStateFlow(ReminderTab.TODAY)
    val selectedTab: StateFlow<ReminderTab> = _selectedTab.asStateFlow()

    private val _searchActive = MutableStateFlow(false)
    val searchActive: StateFlow<Boolean> = _searchActive.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _pendingSharedNote = MutableStateFlow("")
    val pendingSharedNote: StateFlow<String> = _pendingSharedNote.asStateFlow()

    private val _photoHistoryRevision = MutableStateFlow(0)
    val photoHistoryRevision: StateFlow<Int> = _photoHistoryRevision.asStateFlow()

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

    private var nextNoticeId = 1L
    private val _statusNotice = MutableStateFlow<StatusNotice?>(null)
    val statusNotice: StateFlow<StatusNotice?> = _statusNotice.asStateFlow()

    init {
        viewModelScope.launch {
            val referencedPaths = repo.getAll()
                .mapNotNull { it.proofPhotoPath?.takeIf { path -> path.isNotBlank() } }
                .toSet()
            val pruned = withContext(Dispatchers.IO) {
                ProofPhotoStore.pruneUnreferenced(getApplication(), referencedPaths)
            }
            if (pruned > 0) {
                _photoHistoryRevision.value += 1
            }
        }
    }

    fun selectTab(tab: ReminderTab) {
        _selectedTab.value = tab
    }

    fun toggleSearch() {
        val next = !_searchActive.value
        _searchActive.value = next
        if (!next) {
            _searchQuery.value = ""
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun closeSearch() {
        _searchActive.value = false
        _searchQuery.value = ""
    }

    fun updateSettings(transform: (NudgeSettings) -> NudgeSettings) {
        settingsRepo.update(transform)
    }

    fun completeOnboarding() {
        settingsRepo.update { current ->
            if (current.hasCompletedOnboarding) current else current.copy(hasCompletedOnboarding = true)
        }
    }

    fun resetOnboarding() {
        settingsRepo.update { current ->
            if (!current.hasCompletedOnboarding) current else current.copy(hasCompletedOnboarding = false)
        }
    }

    fun proofPhotoHistoryStats(): Pair<Int, Long> = ProofPhotoStore.historyStats(getApplication())

    fun clearProofPhotoHistory() {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                ProofPhotoStore.clearAll(getApplication())
            }
            repo.clearAllProofPhotoRefs()
            _photoHistoryRevision.value += 1
            refreshWidgets()
            emitStatus(
                if (deleted > 0) {
                    "Cleared $deleted private proof ${if (deleted == 1) "photo" else "photos"}"
                } else {
                    "Proof photo history cleared"
                }
            )
        }
    }

    fun clearPendingSharedNote() {
        _pendingSharedNote.value = ""
    }

    fun prefillSharedText(subject: String?, text: String) {
        val cleanSubject = subject
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            ?.takeIf { it.isNotBlank() }
        val cleanText = text.trim()
        if (cleanSubject == null && cleanText.isEmpty()) return

        val lines = cleanText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val (conciseInput, sharedNote) = when {
            cleanSubject != null && cleanText.isNotEmpty() && !cleanText.equals(cleanSubject, ignoreCase = true) -> {
                val remainder = if (lines.firstOrNull()?.equals(cleanSubject, ignoreCase = true) == true) {
                    lines.drop(1).joinToString("\n")
                } else {
                    cleanText
                }
                cleanSubject.take(MAX_SHARED_INPUT_LENGTH) to remainder.take(MAX_SHARED_NOTE_LENGTH)
            }
            cleanText.isNotEmpty() -> {
                if (lines.size <= 1 && cleanText.length <= MAX_SHARED_INPUT_LENGTH) {
                    cleanText to ""
                } else {
                    val firstLine = lines.firstOrNull().orEmpty()
                    if (firstLine.length <= MAX_SHARED_INPUT_LENGTH) {
                        val remaining = lines.drop(1).joinToString("\n")
                        firstLine to remaining.take(MAX_SHARED_NOTE_LENGTH)
                    } else {
                        truncateConciseTitle(firstLine, MAX_SHARED_INPUT_LENGTH) to
                            cleanText.take(MAX_SHARED_NOTE_LENGTH)
                    }
                }
            }
            else -> {
                (cleanSubject ?: "").take(MAX_SHARED_INPUT_LENGTH) to ""
            }
        }

        _overrides.value = DraftOverrides()
        onInputChanged(conciseInput)
        _pendingSharedNote.value = sharedNote
    }

    fun onInputChanged(text: String) {
        _inputText.value = text
        if (text.isBlank()) {
            _overrides.value = DraftOverrides()
            _parsedPreview.value = null
            _pendingSharedNote.value = ""
        } else {
            _parsedPreview.value = applyOverrides(NaturalLanguageParser.parse(text), _overrides.value)
        }
    }

    fun setDraftTriggerTime(triggerAtMillis: Long) {
        updateOverrides(_overrides.value.copy(triggerAtMillis = triggerAtMillis))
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

    fun cycleDraftSteps() {
        val presets = DRAFT_STEP_PRESETS
        val current = effectiveDraftSteps()
        val nextIdx = presets.indexOfFirst { it > current }.let { idx ->
            if (idx >= 0) idx else 0
        }
        updateOverrides(
            _overrides.value.copy(
                proofType = ProofType.STEPS,
                requiredSteps = presets[nextIdx]
            )
        )
    }

    fun cycleDraftRepeat() {
        val current = effectiveDraftRepeat()
        val normalized = if (current == RepeatRule.HOURLY_2) RepeatRule.CUSTOM_INTERVAL else current
        val idx = ORDERED_REPEAT_RULES.indexOf(normalized).coerceAtLeast(0)
        val next = ORDERED_REPEAT_RULES[(idx + 1) % ORDERED_REPEAT_RULES.size]
        val nextCustomDays = if (next == RepeatRule.CUSTOM_DAYS) {
            val existing = _overrides.value.customDays
                ?: _parsedPreview.value?.customDays.orEmpty()
            existing.filter { it in 1..7 }.toSet().ifEmpty {
                val triggerMillis = _parsedPreview.value?.triggerAtMillis ?: System.currentTimeMillis()
                val dow = Instant.ofEpochMilli(triggerMillis).atZone(ZoneId.systemDefault()).dayOfWeek.value
                setOf(dow)
            }
        } else {
            _overrides.value.customDays
        }
        val nextIntervalValue = if (next == RepeatRule.CUSTOM_INTERVAL) {
            (_overrides.value.repeatIntervalValue
                ?: _parsedPreview.value?.repeatIntervalValue
                ?: RepeatIntervalDefaults.DEFAULT_VALUE)
                .coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
        } else {
            _overrides.value.repeatIntervalValue
        }
        val nextIntervalUnit = if (next == RepeatRule.CUSTOM_INTERVAL) {
            _overrides.value.repeatIntervalUnit
                ?: _parsedPreview.value?.repeatIntervalUnit
                ?: RepeatIntervalDefaults.DEFAULT_UNIT
        } else {
            _overrides.value.repeatIntervalUnit
        }
        updateOverrides(
            _overrides.value.copy(
                repeatRule = next,
                customDays = nextCustomDays,
                repeatIntervalValue = nextIntervalValue,
                repeatIntervalUnit = nextIntervalUnit
            )
        )
    }

    fun setDraftCustomInterval(value: Int, unit: RepeatIntervalUnit) {
        val clamped = value.coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
        updateOverrides(
            _overrides.value.copy(
                repeatRule = RepeatRule.CUSTOM_INTERVAL,
                repeatIntervalValue = clamped,
                repeatIntervalUnit = unit
            )
        )
    }

    fun toggleDraftCustomDay(isoDay: Int) {
        if (isoDay !in 1..7) return
        val currentDays = (_overrides.value.customDays ?: _parsedPreview.value?.customDays.orEmpty())
            .filter { it in 1..7 }
            .toSet()
        val nextDays = if (isoDay in currentDays) {
            if (currentDays.size > 1) currentDays - isoDay else currentDays
        } else {
            currentDays + isoDay
        }
        updateOverrides(
            _overrides.value.copy(
                repeatRule = RepeatRule.CUSTOM_DAYS,
                customDays = nextDays
            )
        )
    }

    fun addDraftReminder() {
        val raw = _inputText.value.trim()
        if (raw.isEmpty()) return

        val parsed = applyOverrides(NaturalLanguageParser.parse(raw), _overrides.value)
        val triggerZdt = Instant.ofEpochMilli(parsed.triggerAtMillis).atZone(ZoneId.systemDefault())
        val finalCustomDays = if (parsed.repeatRule == RepeatRule.CUSTOM_DAYS) {
            parsed.customDays.filter { it in 1..7 }.toSet()
                .ifEmpty { setOf(triggerZdt.dayOfWeek.value) }
        } else {
            emptySet()
        }
        val reminder = Reminder(
            id = UUID.randomUUID().toString(),
            title = parsed.title.ifBlank { raw },
            note = _pendingSharedNote.value.trim(),
            triggerAtMillis = parsed.triggerAtMillis,
            urgency = parsed.urgency,
            proofType = parsed.proofType,
            requiredSteps = parsed.requiredSteps,
            repeatRule = parsed.repeatRule,
            customDays = finalCustomDays,
            repeatIntervalValue = parsed.repeatIntervalValue.coerceIn(
                RepeatIntervalDefaults.MIN_VALUE,
                RepeatIntervalDefaults.MAX_VALUE
            ),
            repeatIntervalUnit = parsed.repeatIntervalUnit,
            escalationEnabled = true,
            anchorHour = triggerZdt.hour,
            anchorMinute = triggerZdt.minute
        )
        repo.upsert(reminder)
        AlarmScheduler.schedule(getApplication(), reminder)
        refreshWidgets()

        _inputText.value = ""
        _pendingSharedNote.value = ""
        _parsedPreview.value = null
        _overrides.value = DraftOverrides()
        emitStatus("Scheduled \"${reminder.title}\"")
    }

    fun fillExample(example: String) {
        _overrides.value = DraftOverrides()
        _pendingSharedNote.value = ""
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
            val oldPhotoPath = reminder.proofPhotoPath
            val result = repo.reopen(reminder.id) ?: return
            if (result.removedSpawnedId != null) {
                AlarmScheduler.cancel(getApplication(), result.removedSpawnedId)
            }
            AlarmScheduler.schedule(getApplication(), result.reopened)
            if (!oldPhotoPath.isNullOrBlank()) {
                deleteUnreferencedProofPhotosAsync(listOf(oldPhotoPath))
            }
            refreshWidgets()
            emitStatus("Reopened \"${result.reopened.title}\"")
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

    fun completeReminder(
        reminderId: String,
        proofNote: String?,
        proofPhotoPath: String? = null
    ) {
        val existing = repo.getById(reminderId)
        if (existing == null || existing.isCompleted) {
            if (_proofReminderId.value == reminderId) {
                _proofReminderId.value = null
            }
            return
        }
        val nextOccurrence = repo.markCompleted(reminderId, proofNote, proofPhotoPath)
        AlarmScheduler.cancel(getApplication(), reminderId)
        if (nextOccurrence != null) {
            AlarmScheduler.schedule(getApplication(), nextOccurrence)
        }
        if (!proofPhotoPath.isNullOrBlank()) {
            _photoHistoryRevision.value += 1
        }
        refreshWidgets()
        emitStatus(
            message = if (nextOccurrence != null) "Done — next one scheduled" else "Done",
            undoAction = UndoAction.UndoComplete(
                completedId = reminderId,
                spawnedNextId = nextOccurrence?.id,
                previousSnapshot = existing,
                savedProofPhotoPath = proofPhotoPath
            )
        )
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
    }

    fun snoozeReminder(
        reminderId: String,
        minutes: Long = settingsRepo.current().defaultSnoozeMinutes.toLong()
    ) {
        val updated = repo.recordSnooze(reminderId, minutes)
        if (updated != null) {
            AlarmScheduler.cancel(getApplication(), reminderId)
            AlarmScheduler.schedule(getApplication(), updated)
            refreshWidgets()
            val durationText = if (minutes == 60L) "1h" else "${minutes}m"
            emitStatus(
                if (updated.snoozeCount >= 2 && updated.microSteps.isEmpty()) {
                    "Snoozed $durationText — tap it to break into tiny steps"
                } else {
                    "Snoozed $durationText"
                }
            )
        }
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
    }

    fun snoozeUntilTomorrow(reminderId: String) {
        val targetMillis = EscalationEngine.tomorrowMorningMillis()
        val updated = repo.recordSnoozeUntil(reminderId, targetMillis)
        if (updated != null) {
            AlarmScheduler.cancel(getApplication(), reminderId)
            AlarmScheduler.schedule(getApplication(), updated)
            refreshWidgets()
            emitStatus(
                if (updated.snoozeCount >= 2 && updated.microSteps.isEmpty()) {
                    "Snoozed until tomorrow 9:00 AM — tap to break into tiny steps"
                } else {
                    "Snoozed until tomorrow 9:00 AM"
                }
            )
        }
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
    }

    fun deleteReminder(reminderId: String) {
        val snapshot = repo.getById(reminderId)
        repo.delete(reminderId)
        AlarmScheduler.cancel(getApplication(), reminderId)
        refreshWidgets()
        if (_proofReminderId.value == reminderId) {
            _proofReminderId.value = null
        }
        if (_pairingReminderId.value == reminderId) {
            _pairingReminderId.value = null
        }
        closeDetail()
        emitStatus(
            message = "Deleted",
            undoAction = snapshot?.let { UndoAction.RestoreDeleted(it) }
        )
    }

    fun clearDone() {
        val cleared = repo.clearCompleted()
        if (cleared.isEmpty()) return
        refreshWidgets()
        val clearedIds = cleared.map { it.id }.toSet()
        if (_detailReminderId.value in clearedIds) {
            closeDetail()
        }
        val count = cleared.size
        emitStatus(
            message = "Cleared $count completed ${if (count == 1) "reminder" else "reminders"}",
            undoAction = UndoAction.RestoreCleared(cleared)
        )
    }

    fun performUndo(action: UndoAction) {
        val now = System.currentTimeMillis()
        when (action) {
            is UndoAction.RestoreDeleted -> {
                repo.restoreMany(listOf(action.reminder))
                if (!action.reminder.isCompleted && action.reminder.triggerAtMillis > now) {
                    AlarmScheduler.schedule(getApplication(), action.reminder)
                }
                refreshWidgets()
                emitStatus("Restored \"${action.reminder.title}\"")
            }
            is UndoAction.UndoComplete -> {
                if (action.spawnedNextId != null) {
                    repo.delete(action.spawnedNextId)
                    AlarmScheduler.cancel(getApplication(), action.spawnedNextId)
                }
                repo.upsert(action.previousSnapshot)
                if (!action.previousSnapshot.isCompleted && action.previousSnapshot.triggerAtMillis > now) {
                    AlarmScheduler.schedule(getApplication(), action.previousSnapshot)
                }
                if (!action.savedProofPhotoPath.isNullOrBlank()) {
                    viewModelScope.launch {
                        withContext(Dispatchers.IO) {
                            ProofPhotoStore.deletePhoto(action.savedProofPhotoPath)
                        }
                        _photoHistoryRevision.value += 1
                    }
                }
                refreshWidgets()
                emitStatus("Restored \"${action.previousSnapshot.title}\"")
            }
            is UndoAction.RestoreCleared -> {
                repo.restoreMany(action.items)
                action.items
                    .filter { !it.isCompleted && it.triggerAtMillis > now }
                    .forEach { AlarmScheduler.schedule(getApplication(), it) }
                refreshWidgets()
                val count = action.items.size
                emitStatus("Restored $count ${if (count == 1) "reminder" else "reminders"}")
            }
        }
    }

    fun updateTitle(reminderId: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        val updated = repo.update(reminderId) { current ->
            if (current.title == cleaned) current else current.copy(title = cleaned)
        }
        if (updated != null) {
            refreshWidgets()
        }
    }

    fun updateNote(reminderId: String, newNote: String) {
        val cleaned = newNote.trim()
        repo.update(reminderId) { current ->
            if (current.note == cleaned) current else current.copy(note = cleaned)
        }
    }

    fun updateTriggerTime(reminderId: String, triggerAtMillis: Long) {
        val zdt = Instant.ofEpochMilli(triggerAtMillis).atZone(ZoneId.systemDefault())
        val isFuture = triggerAtMillis > System.currentTimeMillis()
        val updated = repo.update(reminderId) { current ->
            current.copy(
                triggerAtMillis = triggerAtMillis,
                anchorHour = zdt.hour,
                anchorMinute = zdt.minute,
                escalationStage = if (isFuture) 0 else current.escalationStage,
                followUpCount = if (isFuture) 0 else current.followUpCount
            )
        } ?: return

        if (!updated.isCompleted) {
            AlarmScheduler.cancel(getApplication(), reminderId)
            AlarmScheduler.schedule(getApplication(), updated)
        }
        refreshWidgets()
        emitStatus("Time updated")
    }

    fun updateRepeatRule(reminderId: String, repeatRule: RepeatRule) {
        val updated = repo.update(reminderId) { current ->
            val nextCustomDays = if (repeatRule == RepeatRule.CUSTOM_DAYS) {
                current.customDays.filter { it in 1..7 }.toSet().ifEmpty {
                    val dow = Instant.ofEpochMilli(current.triggerAtMillis)
                        .atZone(ZoneId.systemDefault())
                        .dayOfWeek
                        .value
                    setOf(dow)
                }
            } else {
                current.customDays
            }
            val (nextIntervalValue, nextIntervalUnit) = when {
                repeatRule == RepeatRule.CUSTOM_INTERVAL && current.repeatRule == RepeatRule.HOURLY_2 ->
                    2 to RepeatIntervalUnit.HOURS
                repeatRule == RepeatRule.CUSTOM_INTERVAL ->
                    current.repeatIntervalValue.coerceIn(
                        RepeatIntervalDefaults.MIN_VALUE,
                        RepeatIntervalDefaults.MAX_VALUE
                    ) to current.repeatIntervalUnit
                else -> current.repeatIntervalValue to current.repeatIntervalUnit
            }
            current.copy(
                repeatRule = repeatRule,
                customDays = nextCustomDays,
                repeatIntervalValue = nextIntervalValue,
                repeatIntervalUnit = nextIntervalUnit
            )
        }
        if (updated != null) {
            refreshWidgets()
        }
    }

    fun updateCustomInterval(reminderId: String, value: Int, unit: RepeatIntervalUnit) {
        val clamped = value.coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
        val updated = repo.update(reminderId) { current ->
            if (current.repeatRule == RepeatRule.CUSTOM_INTERVAL &&
                current.repeatIntervalValue == clamped &&
                current.repeatIntervalUnit == unit
            ) {
                current
            } else {
                current.copy(
                    repeatRule = RepeatRule.CUSTOM_INTERVAL,
                    repeatIntervalValue = clamped,
                    repeatIntervalUnit = unit
                )
            }
        }
        if (updated != null) {
            refreshWidgets()
        }
    }

    fun toggleCustomDay(reminderId: String, isoDay: Int) {
        if (isoDay !in 1..7) return
        val updated = repo.update(reminderId) { current ->
            val validCurrent = current.customDays.filter { it in 1..7 }.toSet()
            val nextDays = if (isoDay in validCurrent) {
                if (validCurrent.size > 1) validCurrent - isoDay else validCurrent
            } else {
                validCurrent + isoDay
            }
            current.copy(repeatRule = RepeatRule.CUSTOM_DAYS, customDays = nextDays)
        }
        if (updated != null) {
            refreshWidgets()
        }
    }

    fun updateRequiredSteps(reminderId: String, steps: Int) {
        val clamped = steps.coerceIn(5, 500)
        repo.update(reminderId) { current ->
            if (current.requiredSteps == clamped) current else current.copy(requiredSteps = clamped)
        }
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

    fun updateProofNotePrompt(reminderId: String, prompt: String) {
        val cleaned = prompt.trim().take(NoteProofDefaults.MAX_PROMPT_LENGTH)
        repo.update(reminderId) { current ->
            if (current.proofNotePrompt == cleaned) current else current.copy(proofNotePrompt = cleaned)
        }
    }

    fun unpairNfcTag(reminderId: String) {
        if (_pairingReminderId.value == reminderId) {
            _pairingReminderId.value = null
        }
        repo.update(reminderId) { current ->
            current.copy(nfcTagId = null)
        }
        emitStatus("Unpaired NFC tag — any tag will work now")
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
        refreshWidgets()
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
        emitStatus("Hold an NFC tag to the back of your Pixel")
    }

    fun cancelNfcPairing() {
        _pairingReminderId.value = null
    }

    fun onNfcTagScanned(tagHexId: String): Boolean {
        val pairingId = _pairingReminderId.value
        if (pairingId != null) {
            repo.pairNfcTag(pairingId, tagHexId)
            _pairingReminderId.value = null
            emitStatus("Paired NFC tag ${tagHexId.takeLast(8)}")
            return true
        }
        return false
    }

    fun exportRemindersJson(): String = repo.exportJson()

    fun importRemindersJson(rawJson: String): Int {
        val count = repo.importJson(rawJson)
        if (count > 0) {
            AlarmScheduler.rescheduleAll(getApplication())
            refreshWidgets()
            emitStatus("Imported $count ${if (count == 1) "reminder" else "reminders"}")
        } else {
            emitStatus("Couldn't read that backup file")
        }
        return count
    }

    private fun refreshWidgets() {
        NudgeWidgetProvider.requestUpdate(getApplication())
    }

    private fun truncateConciseTitle(text: String, maxChars: Int): String {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.length <= maxChars) return normalized
        val slice = normalized.take(maxChars - 1)
        val lastSpace = slice.lastIndexOf(' ')
        val cut = if (lastSpace >= maxChars / 2) slice.substring(0, lastSpace) else slice
        return "${cut.trimEnd()}…"
    }

    fun showMessage(message: String) {
        emitStatus(message)
    }

    fun clearStatusNotice(noticeId: Long) {
        val current = _statusNotice.value
        if (current?.id == noticeId) {
            _statusNotice.value = null
            cleanupDiscardedNoticePhotos(current)
        }
    }

    fun clearCurrentStatusNotice() {
        val current = _statusNotice.value
        if (current != null) {
            _statusNotice.value = null
            cleanupDiscardedNoticePhotos(current)
        }
    }

    private fun emitStatus(message: String, undoAction: UndoAction? = null) {
        val previous = _statusNotice.value
        val id = nextNoticeId++
        _statusNotice.value = StatusNotice(
            id = id,
            message = message,
            undoAction = undoAction
        )
        if (previous != null) {
            cleanupDiscardedNoticePhotos(previous)
        }
    }

    private fun cleanupDiscardedNoticePhotos(notice: StatusNotice?) {
        val action = notice?.undoAction ?: return
        val candidatePaths = when (action) {
            is UndoAction.RestoreDeleted -> listOfNotNull(action.reminder.proofPhotoPath)
            is UndoAction.RestoreCleared -> action.items.mapNotNull { it.proofPhotoPath }
            is UndoAction.UndoComplete -> emptyList()
        }
        deleteUnreferencedProofPhotosAsync(candidatePaths)
    }

    private fun deleteUnreferencedProofPhotosAsync(candidatePaths: List<String>) {
        val nonBlankCandidates = candidatePaths.filter { it.isNotBlank() }.distinct()
        if (nonBlankCandidates.isEmpty()) return

        val currentlyReferenced = repo.getAll()
            .mapNotNull { it.proofPhotoPath?.takeIf { path -> path.isNotBlank() } }
            .toSet()
        val toDelete = nonBlankCandidates.filterNot { it in currentlyReferenced }
        if (toDelete.isEmpty()) return

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                toDelete.forEach { path ->
                    ProofPhotoStore.deletePhoto(path)
                }
            }
            _photoHistoryRevision.value += 1
        }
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

    private fun effectiveDraftSteps(): Int =
        _overrides.value.requiredSteps ?: _parsedPreview.value?.requiredSteps ?: 15

    private fun applyOverrides(base: ParsedReminder, overrides: DraftOverrides): ParsedReminder {
        val effectiveRepeat = overrides.repeatRule ?: base.repeatRule
        val effectiveCustomDays = when {
            effectiveRepeat != RepeatRule.CUSTOM_DAYS -> emptySet()
            overrides.customDays != null -> overrides.customDays.filter { it in 1..7 }.toSet()
            else -> base.customDays.filter { it in 1..7 }.toSet()
        }
        val effectiveIntervalValue = (overrides.repeatIntervalValue ?: base.repeatIntervalValue)
            .coerceIn(RepeatIntervalDefaults.MIN_VALUE, RepeatIntervalDefaults.MAX_VALUE)
        val effectiveIntervalUnit = overrides.repeatIntervalUnit ?: base.repeatIntervalUnit
        var adjustedTrigger = overrides.triggerAtMillis ?: base.triggerAtMillis

        if (overrides.triggerAtMillis == null) {
            val zone = ZoneId.systemDefault()
            when {
                effectiveRepeat == RepeatRule.WEEKDAYS -> {
                    var dt = Instant.ofEpochMilli(adjustedTrigger).atZone(zone)
                    while (dt.dayOfWeek == DayOfWeek.SATURDAY || dt.dayOfWeek == DayOfWeek.SUNDAY) {
                        dt = dt.plusDays(1)
                    }
                    adjustedTrigger = dt.toInstant().toEpochMilli()
                }
                effectiveRepeat == RepeatRule.CUSTOM_DAYS && effectiveCustomDays.isNotEmpty() -> {
                    var dt = Instant.ofEpochMilli(adjustedTrigger).atZone(zone)
                    var attempts = 0
                    while (dt.dayOfWeek.value !in effectiveCustomDays && attempts < 7) {
                        dt = dt.plusDays(1)
                        attempts++
                    }
                    adjustedTrigger = dt.toInstant().toEpochMilli()
                }
                overrides.repeatRule == RepeatRule.HOURLY_2 && base.repeatRule != RepeatRule.HOURLY_2 -> {
                    val now = System.currentTimeMillis()
                    if (adjustedTrigger <= now) {
                        adjustedTrigger = now + 2 * 60 * 60_000L
                    }
                }
                overrides.repeatRule == RepeatRule.CUSTOM_INTERVAL && base.repeatRule != RepeatRule.CUSTOM_INTERVAL -> {
                    val now = System.currentTimeMillis()
                    if (adjustedTrigger <= now) {
                        val baseZdt = Instant.ofEpochMilli(now).atZone(zone)
                        val bumped = when (effectiveIntervalUnit) {
                            RepeatIntervalUnit.MINUTES -> baseZdt.plusMinutes(effectiveIntervalValue.toLong())
                            RepeatIntervalUnit.HOURS -> baseZdt.plusHours(effectiveIntervalValue.toLong())
                            RepeatIntervalUnit.DAYS -> baseZdt.plusDays(effectiveIntervalValue.toLong())
                            RepeatIntervalUnit.WEEKS -> baseZdt.plusWeeks(effectiveIntervalValue.toLong())
                        }
                        adjustedTrigger = bumped.toInstant().toEpochMilli()
                    }
                }
            }
        }

        return base.copy(
            triggerAtMillis = adjustedTrigger,
            urgency = overrides.urgency ?: base.urgency,
            proofType = overrides.proofType ?: base.proofType,
            repeatRule = effectiveRepeat,
            customDays = effectiveCustomDays,
            repeatIntervalValue = effectiveIntervalValue,
            repeatIntervalUnit = effectiveIntervalUnit,
            requiredSteps = overrides.requiredSteps ?: base.requiredSteps
        )
    }

    companion object {
        private const val MAX_SHARED_INPUT_LENGTH = 100
        private const val MAX_SHARED_NOTE_LENGTH = 1000
        internal val DRAFT_STEP_PRESETS = listOf(10, 15, 25, 50)
        internal val ORDERED_REPEAT_RULES = listOf(
            RepeatRule.NONE,
            RepeatRule.DAILY,
            RepeatRule.WEEKDAYS,
            RepeatRule.WEEKLY,
            RepeatRule.MONTHLY,
            RepeatRule.CUSTOM_DAYS,
            RepeatRule.CUSTOM_INTERVAL
        )
    }
}
