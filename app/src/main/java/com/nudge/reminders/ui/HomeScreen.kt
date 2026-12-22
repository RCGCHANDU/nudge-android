package com.nudge.reminders.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.NoteProofDefaults
import com.nudge.reminders.model.ParsedReminder
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val STEP_COUNT_PRESETS = listOf(10, 15, 25, 50)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: NudgeViewModel,
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    fullScreenIntentAllowed: Boolean = true,
    nfcSupported: Boolean,
    nfcEnabled: Boolean,
    nfcMismatchMessage: String? = null,
    photoFilePath: String?,
    stepCount: Int,
    usingStepFallback: Boolean,
    resumeTick: Int = 0,
    focusQuickCaptureTick: Int = 0,
    onOpenSettings: () -> Unit = {},
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit = {},
    onStartVoiceInput: () -> Unit,
    onTestReminderNow: (Reminder) -> Unit,
    onTakeProofPhoto: (Reminder) -> Unit,
    onConfirmProofPhoto: (Reminder) -> Unit,
    onConfirmProofNote: (Reminder, String) -> Unit = { _, _ -> },
    onOverrideProof: (Reminder, String) -> Unit,
    onCloseProofDialog: () -> Unit = viewModel::closeProofDialog
) {
    val reminders by viewModel.reminders.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()
    val searchActive by viewModel.searchActive.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val inputText by viewModel.inputText.collectAsState()
    val pendingSharedNote by viewModel.pendingSharedNote.collectAsState()
    val parsedPreview by viewModel.parsedPreview.collectAsState()
    val detailReminderId by viewModel.detailReminderId.collectAsState()
    val proofReminderId by viewModel.proofReminderId.collectAsState()
    val pairingReminderId by viewModel.pairingReminderId.collectAsState()
    val statusNotice by viewModel.statusNotice.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDraftDateTimePicker by remember { mutableStateOf(false) }
    var showClearDoneConfirm by remember { mutableStateOf(false) }
    var confirmEarlyCompleteId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(resumeTick) {
        nowMillis = System.currentTimeMillis()
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(statusNotice?.id) {
        val notice = statusNotice ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = notice.message,
            actionLabel = if (notice.undoAction != null) "Undo" else null,
            duration = if (notice.undoAction != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && notice.undoAction != null) {
            viewModel.performUndo(notice.undoAction)
        }
        viewModel.clearStatusNotice(notice.id)
    }

    val zoneId = ZoneId.systemDefault()
    val allTodayList = reminders.filter { r ->
        !r.isCompleted && !EscalationEngine.shouldConfirmEarlyCompletion(r, nowMillis, zoneId)
    }
    val allUpcomingList = reminders.filter { r ->
        EscalationEngine.shouldConfirmEarlyCompletion(r, nowMillis, zoneId)
    }
    val allDoneList = reminders.filter { it.isCompleted }
    val sevenDaysAgoMillis = nowMillis - 7L * 24L * 60L * 60L * 1000L
    val doneThisWeek = allDoneList.count { (it.completedAtMillis ?: 0L) >= sevenDaysAgoMillis }

    val trimmedQuery = searchQuery.trim()
    val todayList = allTodayList.filterByQuery(trimmedQuery)
    val upcomingList = allUpcomingList.filterByQuery(trimmedQuery)
    val doneList = allDoneList.filterByQuery(trimmedQuery)

    val displayed = when (selectedTab) {
        ReminderTab.TODAY -> todayList
        ReminderTab.UPCOMING -> upcomingList
        ReminderTab.DONE -> doneList
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            QuickCaptureBar(
                text = inputText,
                pendingSharedNote = pendingSharedNote,
                parsedPreview = parsedPreview,
                nowMillis = nowMillis,
                focusQuickCaptureTick = focusQuickCaptureTick,
                onTextChange = viewModel::onInputChanged,
                onClearPendingSharedNote = viewModel::clearPendingSharedNote,
                onPickTimeClick = { showDraftDateTimePicker = true },
                onCycleUrgency = viewModel::cycleDraftUrgency,
                onCycleProof = viewModel::cycleDraftProof,
                onCycleSteps = viewModel::cycleDraftSteps,
                onCycleRepeat = viewModel::cycleDraftRepeat,
                onToggleDraftCustomDay = viewModel::toggleDraftCustomDay,
                onSetDraftCustomInterval = viewModel::setDraftCustomInterval,
                onVoiceClick = onStartVoiceInput,
                onAddClick = viewModel::addDraftReminder
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(16.dp))

            // Calm header with quiet Search & Settings actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nudge",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = when {
                            allTodayList.isEmpty() -> "Nothing pressing right now. Stay calm."
                            allTodayList.size == 1 -> "1 gentle thing for today"
                            else -> "${allTodayList.size} things for today"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = viewModel::toggleSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = if (searchActive) "Close search" else "Search reminders",
                        tint = if (searchActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (searchActive) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    placeholder = { Text("Search reminders & notes…") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (searchQuery.isNotEmpty()) {
                                    viewModel.onSearchQueryChanged("")
                                } else {
                                    viewModel.closeSearch()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Subtle permission helper banner only when needed
            if (!notificationsAllowed || !exactAlarmsAllowed || !fullScreenIntentAllowed) {
                Spacer(Modifier.height(14.dp))
                PermissionBanner(
                    notificationsAllowed = notificationsAllowed,
                    exactAlarmsAllowed = exactAlarmsAllowed,
                    fullScreenIntentAllowed = fullScreenIntentAllowed,
                    onRequestNotifications = onRequestNotifications,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onOpenFullScreenIntentSettings = onOpenFullScreenIntentSettings
                )
            }

            Spacer(Modifier.height(14.dp))

            // Filter row
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReminderTab.entries.forEach { tab ->
                    val count = when (tab) {
                        ReminderTab.TODAY -> todayList.size
                        ReminderTab.UPCOMING -> upcomingList.size
                        ReminderTab.DONE -> doneList.size
                    }
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        label = { Text(if (count > 0) "${tab.label} · $count" else tab.label) }
                    )
                }
            }

            if (selectedTab == ReminderTab.DONE && doneList.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (doneThisWeek > 0) {
                            "$doneThisWeek completed this week"
                        } else {
                            "0 completed this week · ${allDoneList.size} total"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { showClearDoneConfirm = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Clear done",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
            }

            if (displayed.isEmpty()) {
                EmptyState(
                    tab = selectedTab,
                    searchQuery = trimmedQuery,
                    onClearSearch = { viewModel.onSearchQueryChanged("") },
                    onPickExample = viewModel::fillExample
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(displayed, key = { it.id }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            nowMillis = nowMillis,
                            onCheckTapped = {
                                if (EscalationEngine.shouldConfirmEarlyCompletion(reminder, nowMillis, zoneId)) {
                                    confirmEarlyCompleteId = reminder.id
                                } else {
                                    viewModel.onCheckTapped(reminder)
                                }
                            },
                            onCardTapped = { viewModel.openDetail(reminder.id) }
                        )
                    }
                }
            }
        }
    }

    val currentDraftPreview = parsedPreview
    if (showDraftDateTimePicker && currentDraftPreview != null) {
        QuickDateTimePickerDialog(
            initialMillis = currentDraftPreview.triggerAtMillis,
            onConfirm = { millis ->
                viewModel.setDraftTriggerTime(millis)
                showDraftDateTimePicker = false
            },
            onDismiss = { showDraftDateTimePicker = false }
        )
    }

    if (showClearDoneConfirm) {
        val clearCount = allDoneList.size
        AlertDialog(
            onDismissRequest = { showClearDoneConfirm = false },
            title = { Text("Clear completed reminders?") },
            text = {
                Text(
                    "Remove $clearCount completed ${if (clearCount == 1) "reminder" else "reminders"} from your Done list. You can undo right after."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDoneConfirm = false
                        viewModel.clearDone()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDoneConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val confirmEarlyReminder = confirmEarlyCompleteId?.let { id ->
        reminders.firstOrNull { it.id == id && !it.isCompleted }
    }
    LaunchedEffect(confirmEarlyCompleteId, confirmEarlyReminder) {
        if (confirmEarlyCompleteId != null && confirmEarlyReminder == null) {
            confirmEarlyCompleteId = null
        }
    }
    if (confirmEarlyReminder != null) {
        AlertDialog(
            onDismissRequest = { confirmEarlyCompleteId = null },
            title = { Text("Mark “${confirmEarlyReminder.title}” as done early?") },
            text = {
                val scheduledLabel = formatTriggerTime(confirmEarlyReminder.triggerAtMillis, nowMillis)
                Text(
                    when {
                        confirmEarlyReminder.proofType != ProofType.NONE ->
                            "Scheduled for $scheduledLabel. You'll still complete your ${confirmEarlyReminder.proofType.label.lowercase()} proof to finish it."
                        confirmEarlyReminder.repeatRule != RepeatRule.NONE ->
                            "Scheduled for $scheduledLabel. Marking it done early will schedule the next occurrence."
                        else ->
                            "Scheduled for $scheduledLabel. Marking it done early will cancel its upcoming alarm."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEarlyCompleteId = null
                        viewModel.onCheckTapped(confirmEarlyReminder)
                    }
                ) {
                    Text("Mark done")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEarlyCompleteId = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Reminder Detail / Edit / Repeat / Micro-Steps / NFC Pairing sheet
    val detailReminder = detailReminderId?.let { id -> reminders.firstOrNull { it.id == id } }
    if (detailReminder != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeDetail,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ReminderDetailSheet(
                reminder = detailReminder,
                nowMillis = nowMillis,
                isPairingNfc = pairingReminderId == detailReminder.id,
                nfcSupported = nfcSupported,
                nfcEnabled = nfcEnabled,
                onTestNow = {
                    viewModel.closeDetail()
                    onTestReminderNow(detailReminder)
                },
                onSnoozeMinutes = { mins ->
                    viewModel.snoozeReminder(detailReminder.id, mins)
                    viewModel.closeDetail()
                },
                onSnoozeTomorrow = {
                    viewModel.snoozeUntilTomorrow(detailReminder.id)
                    viewModel.closeDetail()
                },
                onUpdateTitle = { viewModel.updateTitle(detailReminder.id, it) },
                onUpdateNote = { viewModel.updateNote(detailReminder.id, it) },
                onUpdateTriggerTime = { viewModel.updateTriggerTime(detailReminder.id, it) },
                onUpdateRepeatRule = { viewModel.updateRepeatRule(detailReminder.id, it) },
                onToggleCustomDay = { viewModel.toggleCustomDay(detailReminder.id, it) },
                onUpdateCustomInterval = { value, unit ->
                    viewModel.updateCustomInterval(detailReminder.id, value, unit)
                },
                onUpdateUrgency = { viewModel.updateUrgency(detailReminder.id, it) },
                onUpdateProof = { viewModel.updateProofType(detailReminder.id, it) },
                onUpdateProofNotePrompt = { viewModel.updateProofNotePrompt(detailReminder.id, it) },
                onUpdateRequiredSteps = { viewModel.updateRequiredSteps(detailReminder.id, it) },
                onToggleEscalation = { viewModel.toggleEscalation(detailReminder.id) },
                onStartNfcPairing = { viewModel.startNfcPairing(detailReminder.id) },
                onCancelNfcPairing = viewModel::cancelNfcPairing,
                onUnpairNfcTag = { viewModel.unpairNfcTag(detailReminder.id) },
                onSuggestSteps = { viewModel.generateStarterSteps(detailReminder.id) },
                onAddStep = { viewModel.addCustomStep(detailReminder.id, it) },
                onToggleStep = { viewModel.toggleStep(detailReminder.id, it) },
                onDeleteStep = { viewModel.deleteStep(detailReminder.id, it) },
                onDeleteReminder = { viewModel.deleteReminder(detailReminder.id) }
            )
        }
    }

    // Proof dialog when completing a proof-required reminder from Home
    val proofReminder = proofReminderId?.let { id -> reminders.firstOrNull { it.id == id } }
    LaunchedEffect(proofReminder?.id, proofReminder?.isCompleted) {
        if (proofReminder?.isCompleted == true) {
            onCloseProofDialog()
        }
    }
    if (proofReminder != null && !proofReminder.isCompleted) {
        Dialog(onDismissRequest = onCloseProofDialog) {
            ProofChallengeCard(
                reminder = proofReminder,
                photoFilePath = photoFilePath,
                stepCount = stepCount,
                usingStepFallback = usingStepFallback,
                nfcSupported = nfcSupported,
                nfcEnabled = nfcEnabled,
                nfcMismatchMessage = nfcMismatchMessage,
                onTakePhotoClick = { onTakeProofPhoto(proofReminder) },
                onConfirmPhotoClick = { onConfirmProofPhoto(proofReminder) },
                onConfirmNoteClick = { note -> onConfirmProofNote(proofReminder, note) },
                onOverrideDismiss = { reason -> onOverrideProof(proofReminder, reason) },
                onCancel = onCloseProofDialog,
                scrollable = true
            )
        }
    }
}

@Composable
private fun PermissionBanner(
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    fullScreenIntentAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit
) {
    val (message, onAllowClick) = when {
        !notificationsAllowed ->
            "Allow notifications so nudges can reach you" to onRequestNotifications
        !exactAlarmsAllowed ->
            "Allow exact alarms for on-time alerts" to onOpenExactAlarmSettings
        else ->
            "Allow full-screen alerts so urgent nudges appear on your lock screen" to onOpenFullScreenIntentSettings
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (!fullScreenIntentAllowed && notificationsAllowed && exactAlarmsAllowed) {
                    Icons.Rounded.NotificationsActive
                } else {
                    Icons.Rounded.Notifications
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            TextButton(onClick = onAllowClick) {
                Text("Allow")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
    reminder: Reminder,
    nowMillis: Long,
    onCheckTapped: () -> Unit,
    onCardTapped: () -> Unit
) {
    val suggestBreakdown = EscalationEngine.shouldSuggestBreakdown(reminder)
    val completedSteps = reminder.microSteps.count { it.done }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardTapped)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, top = 12.dp, end = 16.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            // 48.dp touch target wrapping the 28.dp visual check circle
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onCheckTapped)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                reminder.isCompleted -> MaterialTheme.colorScheme.primary
                                reminder.urgency == UrgencyLevel.URGENT -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            }
                        )
                ) {
                    if (reminder.isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Completed",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    } else if (reminder.proofType != ProofType.NONE) {
                        Icon(
                            imageVector = proofIcon(reminder.proofType),
                            contentDescription = "Proof required",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(6.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = reminder.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (reminder.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (reminder.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (reminder.note.isNotBlank()) {
                    Text(
                        text = reminder.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniTag(
                        icon = Icons.Rounded.Schedule,
                        text = formatTriggerTime(reminder.triggerAtMillis, nowMillis),
                        isAlert = !reminder.isCompleted && reminder.triggerAtMillis < nowMillis
                    )
                    if (reminder.repeatRule != RepeatRule.NONE) {
                        MiniTag(
                            icon = Icons.Rounded.Repeat,
                            text = formatRepeatLabel(
                                rule = reminder.repeatRule,
                                customDays = reminder.customDays,
                                repeatIntervalValue = reminder.repeatIntervalValue,
                                repeatIntervalUnit = reminder.repeatIntervalUnit
                            )
                        )
                    }
                    if (reminder.repeatRule != RepeatRule.NONE && reminder.streakCount > 0) {
                        MiniTag(
                            icon = Icons.Rounded.LocalFireDepartment,
                            text = formatStreakLabel(reminder.streakCount, reminder.repeatRule),
                            isPositive = true
                        )
                    }
                    if (reminder.urgency == UrgencyLevel.URGENT && !reminder.isCompleted) {
                        MiniTag(
                            icon = Icons.Rounded.NotificationsActive,
                            text = "Urgent",
                            isAlert = true
                        )
                    }
                    if (reminder.proofType != ProofType.NONE) {
                        val proofLabel = when (reminder.proofType) {
                            ProofType.STEPS -> "${reminder.requiredSteps} steps"
                            ProofType.NFC -> if (reminder.nfcTagId != null) "NFC paired" else "NFC tag"
                            else -> reminder.proofType.label
                        }
                        MiniTag(icon = proofIcon(reminder.proofType), text = proofLabel)
                    }
                    if (reminder.microSteps.isNotEmpty()) {
                        MiniTag(
                            icon = Icons.Rounded.Checklist,
                            text = "$completedSteps/${reminder.microSteps.size} steps"
                        )
                    }
                    if (!reminder.isCompleted && reminder.snoozeCount > 0) {
                        MiniTag(
                            icon = Icons.Rounded.Snooze,
                            text = "Snoozed ${reminder.snoozeCount}×",
                            isWarning = reminder.snoozeCount >= 2
                        )
                    }
                }

                if (!reminder.isCompleted && suggestBreakdown) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Tap to break this into tiny 2-minute steps",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                if (reminder.isCompleted && !reminder.lastProofNote.isNullOrBlank()) {
                    Text(
                        text = reminder.lastProofNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Icon(
                imageVector = Icons.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(20.dp)
            )
        }
    }
}

@Composable
private fun MiniTag(
    icon: ImageVector,
    text: String,
    isAlert: Boolean = false,
    isWarning: Boolean = false,
    isPositive: Boolean = false
) {
    val bg = when {
        isAlert -> MaterialTheme.colorScheme.errorContainer
        isWarning -> MaterialTheme.colorScheme.secondaryContainer
        isPositive -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        isAlert -> MaterialTheme.colorScheme.onErrorContainer
        isWarning -> MaterialTheme.colorScheme.onSecondaryContainer
        isPositive -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}

@Composable
private fun EmptyState(
    tab: ReminderTab,
    searchQuery: String,
    onClearSearch: () -> Unit,
    onPickExample: (String) -> Unit
) {
    if (searchQuery.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "No matches in ${tab.label}",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Nothing matched “$searchQuery”. Try another tab or clear your search.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onClearSearch) {
                Text("Clear search")
            }
        }
        return
    }

    val examples = listOf(
        "Take vitamin D every morning at 8am photo",
        "Stretch in 20 mins walk 15 steps",
        "Pay electricity bill tomorrow 6pm urgent"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 36.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = when (tab) {
                ReminderTab.TODAY -> "All clear for today"
                ReminderTab.UPCOMING -> "No upcoming reminders yet"
                ReminderTab.DONE -> "No completed nudges yet"
            },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = if (tab == ReminderTab.DONE) {
                "Finished reminders and their proof notes will appear here."
            } else {
                "Type or speak naturally below. Tap any example to try it:"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (tab != ReminderTab.DONE) {
            examples.forEach { example ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickExample(example) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "“$example”",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCaptureBar(
    text: String,
    pendingSharedNote: String,
    parsedPreview: ParsedReminder?,
    nowMillis: Long,
    focusQuickCaptureTick: Int,
    onTextChange: (String) -> Unit,
    onClearPendingSharedNote: () -> Unit,
    onPickTimeClick: () -> Unit,
    onCycleUrgency: () -> Unit,
    onCycleProof: () -> Unit,
    onCycleSteps: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleDraftCustomDay: (Int) -> Unit,
    onSetDraftCustomInterval: (Int, RepeatIntervalUnit) -> Unit,
    onVoiceClick: () -> Unit,
    onAddClick: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(focusQuickCaptureTick) {
        if (focusQuickCaptureTick > 0) {
            delay(120L)
            runCatching {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pendingSharedNote.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Note attached: ${pendingSharedNote.replace('\n', ' ')}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onClearPendingSharedNote,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove attached note",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            if (parsedPreview != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = onPickTimeClick,
                        label = { Text(formatTriggerTime(parsedPreview.triggerAtMillis, nowMillis)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    AssistChip(
                        onClick = onCycleUrgency,
                        label = { Text(parsedPreview.urgency.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (parsedPreview.urgency == UrgencyLevel.URGENT) {
                                    Icons.Rounded.NotificationsActive
                                } else {
                                    Icons.Rounded.Notifications
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    AssistChip(
                        onClick = onCycleProof,
                        label = { Text(parsedPreview.proofType.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = proofIcon(parsedPreview.proofType),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    if (parsedPreview.proofType == ProofType.STEPS) {
                        AssistChip(
                            onClick = onCycleSteps,
                            label = { Text("${parsedPreview.requiredSteps} steps") }
                        )
                    }
                    AssistChip(
                        onClick = onCycleRepeat,
                        label = {
                            Text(
                                formatRepeatLabel(
                                    rule = parsedPreview.repeatRule,
                                    customDays = parsedPreview.customDays,
                                    repeatIntervalValue = parsedPreview.repeatIntervalValue,
                                    repeatIntervalUnit = parsedPreview.repeatIntervalUnit
                                )
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Repeat,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                if (parsedPreview.repeatRule == RepeatRule.CUSTOM_DAYS) {
                    CustomDaysSelectorRow(
                        selectedDays = parsedPreview.customDays,
                        onToggleDay = onToggleDraftCustomDay
                    )
                } else if (parsedPreview.repeatRule == RepeatRule.CUSTOM_INTERVAL) {
                    CustomIntervalEditorCard(
                        intervalValue = parsedPreview.repeatIntervalValue,
                        intervalUnit = parsedPreview.repeatIntervalUnit,
                        onIntervalChanged = onSetDraftCustomInterval,
                        compact = true
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text("Remind me… e.g. tea in 15m") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (text.isNotBlank()) {
                                onAddClick()
                            }
                        }
                    ),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                    trailingIcon = {
                        IconButton(onClick = onVoiceClick) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Speak reminder",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (text.isNotBlank()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable(enabled = text.isNotBlank(), onClick = onAddClick)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Save reminder",
                        tint = if (text.isNotBlank()) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderDetailSheet(
    reminder: Reminder,
    nowMillis: Long,
    isPairingNfc: Boolean,
    nfcSupported: Boolean,
    nfcEnabled: Boolean,
    onTestNow: () -> Unit,
    onSnoozeMinutes: (Long) -> Unit,
    onSnoozeTomorrow: () -> Unit,
    onUpdateTitle: (String) -> Unit,
    onUpdateNote: (String) -> Unit,
    onUpdateTriggerTime: (Long) -> Unit,
    onUpdateRepeatRule: (RepeatRule) -> Unit,
    onToggleCustomDay: (Int) -> Unit,
    onUpdateCustomInterval: (Int, RepeatIntervalUnit) -> Unit,
    onUpdateUrgency: (UrgencyLevel) -> Unit,
    onUpdateProof: (ProofType) -> Unit,
    onUpdateProofNotePrompt: (String) -> Unit,
    onUpdateRequiredSteps: (Int) -> Unit,
    onToggleEscalation: () -> Unit,
    onStartNfcPairing: () -> Unit,
    onCancelNfcPairing: () -> Unit,
    onUnpairNfcTag: () -> Unit,
    onSuggestSteps: () -> Unit,
    onAddStep: (String) -> Unit,
    onToggleStep: (String) -> Unit,
    onDeleteStep: (String) -> Unit,
    onDeleteReminder: () -> Unit
) {
    var isEditingTitle by rememberSaveable(reminder.id) { mutableStateOf(false) }
    var titleDraft by rememberSaveable(reminder.id) { mutableStateOf(reminder.title) }
    var noteDraft by rememberSaveable(reminder.id) { mutableStateOf(reminder.note) }
    var lastSyncedNote by remember(reminder.id) { mutableStateOf(reminder.note) }
    var proofPromptDraft by rememberSaveable(reminder.id) { mutableStateOf(reminder.proofNotePrompt) }
    var lastSyncedProofPrompt by remember(reminder.id) { mutableStateOf(reminder.proofNotePrompt) }
    var newStepText by rememberSaveable(reminder.id) { mutableStateOf("") }
    var showDateTimePicker by remember(reminder.id) { mutableStateOf(false) }

    LaunchedEffect(reminder.title) {
        if (!isEditingTitle) {
            titleDraft = reminder.title
        }
    }

    LaunchedEffect(reminder.note) {
        if (noteDraft == lastSyncedNote) {
            noteDraft = reminder.note
        }
        lastSyncedNote = reminder.note
    }

    LaunchedEffect(reminder.proofNotePrompt) {
        if (proofPromptDraft == lastSyncedProofPrompt) {
            proofPromptDraft = reminder.proofNotePrompt
        }
        lastSyncedProofPrompt = reminder.proofNotePrompt
    }

    val latestNoteDraft by rememberUpdatedState(noteDraft)
    val latestSavedNote by rememberUpdatedState(reminder.note)
    val latestOnUpdateNote by rememberUpdatedState(onUpdateNote)
    val latestProofPromptDraft by rememberUpdatedState(proofPromptDraft)
    val latestSavedProofPrompt by rememberUpdatedState(reminder.proofNotePrompt)
    val latestOnUpdateProofPrompt by rememberUpdatedState(onUpdateProofNotePrompt)
    DisposableEffect(reminder.id) {
        onDispose {
            if (latestNoteDraft.trim() != latestSavedNote) {
                latestOnUpdateNote(latestNoteDraft)
            }
            if (latestProofPromptDraft.trim() != latestSavedProofPrompt) {
                latestOnUpdateProofPrompt(latestProofPromptDraft)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Editable Title
        if (isEditingTitle) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Reminder title") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (titleDraft.isNotBlank()) {
                                onUpdateTitle(titleDraft)
                                isEditingTitle = false
                            }
                        }
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            titleDraft = reminder.title
                            isEditingTitle = false
                        }
                    ) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            onUpdateTitle(titleDraft)
                            isEditingTitle = false
                        },
                        enabled = titleDraft.isNotBlank()
                    ) {
                        Text("Save")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        titleDraft = reminder.title
                        isEditingTitle = true
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = reminder.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Editable Date & Time row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { showDateTimePicker = true }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = formatTriggerTime(reminder.triggerAtMillis, nowMillis) +
                        if (reminder.repeatRule != RepeatRule.NONE) {
                            " · ${
                                formatRepeatLabel(
                                    rule = reminder.repeatRule,
                                    customDays = reminder.customDays,
                                    repeatIntervalValue = reminder.repeatIntervalValue,
                                    repeatIntervalUnit = reminder.repeatIntervalUnit
                                )
                            }"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Edit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Streak stat row for repeating reminders
        if (reminder.repeatRule != RepeatRule.NONE && (reminder.streakCount > 0 || reminder.bestStreak > 0)) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Streak: ${reminder.streakCount} · Best: ${reminder.bestStreak}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Saved proof log note for completed reminders
        val savedProofLog = reminder.lastProofNote
        if (reminder.isCompleted && !savedProofLog.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Proof log",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text(
                        text = savedProofLog,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // Saved private proof photo for completed reminders
        val savedProofPhotoPath = reminder.proofPhotoPath
        if (reminder.isCompleted && !savedProofPhotoPath.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Private proof photo (stays only in Nudge)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SavedProofPhotoPreview(
                        photoFilePath = savedProofPhotoPath,
                        contentDescription = "Saved proof photo for ${reminder.title}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                }
            }
        }

        // Editable Note
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                placeholder = { Text("Add a short note (optional)…") },
                minLines = 1,
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (noteDraft.trim() != reminder.note) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { onUpdateNote(noteDraft) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        Text("Save note")
                    }
                }
            }
        }

        // Test & Flexible Snooze for active reminders
        if (!reminder.isCompleted) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onTestNow, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test now")
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Snooze,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Snooze",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SnoozeOptionButton(
                            label = "10m",
                            onClick = { onSnoozeMinutes(10L) },
                            modifier = Modifier.weight(1f)
                        )
                        SnoozeOptionButton(
                            label = "30m",
                            onClick = { onSnoozeMinutes(30L) },
                            modifier = Modifier.weight(1f)
                        )
                        SnoozeOptionButton(
                            label = "1h",
                            onClick = { onSnoozeMinutes(60L) },
                            modifier = Modifier.weight(1f)
                        )
                        SnoozeOptionButton(
                            label = "Tomorrow",
                            onClick = onSnoozeTomorrow,
                            modifier = Modifier.weight(1.35f)
                        )
                    }
                }
            }
        }

        HorizontalDivider()

        // Repeat rule & Custom days / Custom interval
        Text(
            text = "Repeat",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            NudgeViewModel.ORDERED_REPEAT_RULES.forEach { rule ->
                val isSelected = reminder.repeatRule == rule ||
                    (rule == RepeatRule.CUSTOM_INTERVAL && reminder.repeatRule == RepeatRule.HOURLY_2)
                FilterChip(
                    selected = isSelected,
                    onClick = { onUpdateRepeatRule(rule) },
                    label = { Text(rule.label) }
                )
            }
        }

        if (reminder.repeatRule == RepeatRule.CUSTOM_DAYS) {
            CustomDaysSelectorRow(
                selectedDays = reminder.customDays,
                onToggleDay = onToggleCustomDay
            )
        } else if (reminder.repeatRule == RepeatRule.CUSTOM_INTERVAL ||
            reminder.repeatRule == RepeatRule.HOURLY_2
        ) {
            val effectiveValue = if (reminder.repeatRule == RepeatRule.HOURLY_2) {
                2
            } else {
                reminder.repeatIntervalValue
            }
            val effectiveUnit = if (reminder.repeatRule == RepeatRule.HOURLY_2) {
                RepeatIntervalUnit.HOURS
            } else {
                reminder.repeatIntervalUnit
            }
            CustomIntervalEditorCard(
                intervalValue = effectiveValue,
                intervalUnit = effectiveUnit,
                onIntervalChanged = onUpdateCustomInterval,
                compact = false
            )
        }

        // Style & Proof
        Text(
            text = "Alert style",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UrgencyLevel.entries.forEach { level ->
                FilterChip(
                    selected = reminder.urgency == level,
                    onClick = { onUpdateUrgency(level) },
                    label = { Text(level.label) }
                )
            }
        }

        Text(
            text = "Proof to dismiss",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ProofType.entries.forEach { type ->
                FilterChip(
                    selected = reminder.proofType == type,
                    onClick = { onUpdateProof(type) },
                    label = { Text(type.label) },
                    leadingIcon = {
                        Icon(
                            imageVector = proofIcon(type),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }

        // Step count editor when STEPS proof is selected
        if (reminder.proofType == ProofType.STEPS) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Step goal",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        STEP_COUNT_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = reminder.requiredSteps == preset,
                                onClick = { onUpdateRequiredSteps(preset) },
                                label = { Text("$preset") }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { onUpdateRequiredSteps((reminder.requiredSteps - 5).coerceAtLeast(5)) },
                            enabled = reminder.requiredSteps > 5
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease steps by 5"
                            )
                        }
                        Text(
                            text = "${reminder.requiredSteps} steps",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        IconButton(
                            onClick = { onUpdateRequiredSteps((reminder.requiredSteps + 5).coerceAtMost(500)) },
                            enabled = reminder.requiredSteps < 500
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increase steps by 5"
                            )
                        }
                    }
                }
            }
        }

        if (reminder.proofType == ProofType.NOTE) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Note prompt (optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = proofPromptDraft,
                        onValueChange = { raw ->
                            if (raw.length <= NoteProofDefaults.MAX_PROMPT_LENGTH) {
                                proofPromptDraft = raw
                            }
                        },
                        placeholder = { Text(NoteProofDefaults.DEFAULT_PROMPT) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = { onUpdateProofNotePrompt(proofPromptDraft) }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (proofPromptDraft.trim() != reminder.proofNotePrompt) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { onUpdateProofNotePrompt(proofPromptDraft) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                            ) {
                                Text("Save prompt")
                            }
                        }
                    }
                }
            }
        }

        if (reminder.proofType == ProofType.NFC) {
            if (isPairingNfc) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Nfc, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (nfcEnabled) {
                                "Tap an NFC tag to the back of your Pixel…"
                            } else {
                                "Turn on NFC in Settings, then tap an NFC tag to your Pixel…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancelNfcPairing) {
                            Text("Cancel")
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onStartNfcPairing,
                    enabled = nfcSupported && nfcEnabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Nfc, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            !nfcSupported -> "NFC isn't available on this device"
                            !nfcEnabled -> "Turn on NFC to pair a tag"
                            reminder.nfcTagId != null -> "Paired (${reminder.nfcTagId.takeLast(8)}) · Tap to replace"
                            else -> "Pair a specific NFC tag"
                        }
                    )
                }
            }

            if (reminder.nfcTagId != null) {
                TextButton(
                    onClick = onUnpairNfcTag,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Unpair tag")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Smart follow-ups", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Gently nudges again and gets firmer if missed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = reminder.escalationEnabled,
                onCheckedChange = { onToggleEscalation() }
            )
        }

        HorizontalDivider()

        // Tiny steps
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Tiny steps",
                style = MaterialTheme.typography.titleMedium
            )
            if (reminder.microSteps.isEmpty()) {
                TextButton(onClick = onSuggestSteps) {
                    Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Suggest 3 steps")
                }
            }
        }

        reminder.microSteps.forEach { step ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = step.done, onCheckedChange = { onToggleStep(step.id) })
                Text(
                    text = step.text,
                    style = MaterialTheme.typography.bodyMedium,
                    textDecoration = if (step.done) TextDecoration.LineThrough else TextDecoration.None,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { onDeleteStep(step.id) }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove step", modifier = Modifier.size(18.dp))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = newStepText,
                onValueChange = { newStepText = it },
                placeholder = { Text("Add a tiny step…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (newStepText.isNotBlank()) {
                            onAddStep(newStepText)
                            newStepText = ""
                        }
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    onAddStep(newStepText)
                    newStepText = ""
                },
                enabled = newStepText.isNotBlank()
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add step")
            }
        }

        TextButton(
            onClick = onDeleteReminder,
            modifier = Modifier.align(Alignment.End)
        ) {
            Icon(
                Icons.Rounded.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Delete reminder", color = MaterialTheme.colorScheme.error)
        }
    }

    if (showDateTimePicker) {
        QuickDateTimePickerDialog(
            initialMillis = reminder.triggerAtMillis,
            onConfirm = { millis ->
                onUpdateTriggerTime(millis)
                showDateTimePicker = false
            },
            onDismiss = { showDateTimePicker = false }
        )
    }
}

@Composable
private fun SnoozeOptionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomIntervalEditorCard(
    intervalValue: Int,
    intervalUnit: RepeatIntervalUnit,
    onIntervalChanged: (Int, RepeatIntervalUnit) -> Unit,
    compact: Boolean = false
) {
    val safeValue = intervalValue.coerceIn(
        RepeatIntervalDefaults.MIN_VALUE,
        RepeatIntervalDefaults.MAX_VALUE
    )
    var numberDraft by remember { mutableStateOf(safeValue.toString()) }
    LaunchedEffect(safeValue) {
        if (numberDraft.toIntOrNull() != safeValue) {
            numberDraft = safeValue.toString()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Repeat every",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = RepeatIntervalDefaults.formatFull(safeValue, intervalUnit),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                IconButton(
                    onClick = {
                        val next = (safeValue - 1).coerceAtLeast(RepeatIntervalDefaults.MIN_VALUE)
                        numberDraft = next.toString()
                        onIntervalChanged(next, intervalUnit)
                    },
                    enabled = safeValue > RepeatIntervalDefaults.MIN_VALUE
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease repeat interval"
                    )
                }

                Spacer(Modifier.width(8.dp))

                OutlinedTextField(
                    value = numberDraft,
                    onValueChange = { raw ->
                        val digitsOnly = raw.filter { it.isDigit() }.take(3)
                        numberDraft = digitsOnly
                        val parsed = digitsOnly.toIntOrNull()
                        if (parsed != null && parsed >= RepeatIntervalDefaults.MIN_VALUE) {
                            onIntervalChanged(
                                parsed.coerceIn(
                                    RepeatIntervalDefaults.MIN_VALUE,
                                    RepeatIntervalDefaults.MAX_VALUE
                                ),
                                intervalUnit
                            )
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val parsed = numberDraft.toIntOrNull()
                            val clamped = (parsed ?: safeValue).coerceIn(
                                RepeatIntervalDefaults.MIN_VALUE,
                                RepeatIntervalDefaults.MAX_VALUE
                            )
                            numberDraft = clamped.toString()
                            onIntervalChanged(clamped, intervalUnit)
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .width(88.dp)
                        .semantics { contentDescription = "Repeat interval number" }
                        .onFocusChanged { focusState ->
                            if (!focusState.isFocused) {
                                val parsed = numberDraft.toIntOrNull()
                                val clamped = (parsed ?: safeValue).coerceIn(
                                    RepeatIntervalDefaults.MIN_VALUE,
                                    RepeatIntervalDefaults.MAX_VALUE
                                )
                                numberDraft = clamped.toString()
                                if (clamped != safeValue) {
                                    onIntervalChanged(clamped, intervalUnit)
                                }
                            }
                        }
                )

                Spacer(Modifier.width(8.dp))

                IconButton(
                    onClick = {
                        val next = (safeValue + 1).coerceAtMost(RepeatIntervalDefaults.MAX_VALUE)
                        numberDraft = next.toString()
                        onIntervalChanged(next, intervalUnit)
                    },
                    enabled = safeValue < RepeatIntervalDefaults.MAX_VALUE
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase repeat interval"
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                RepeatIntervalUnit.entries.forEach { unit ->
                    FilterChip(
                        selected = intervalUnit == unit,
                        onClick = { onIntervalChanged(safeValue, unit) },
                        label = { Text(unit.chipLabel) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomDaysSelectorRow(
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        (1..7).forEach { isoDay ->
            val selected = isoDay in selectedDays
            val bg = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            val fg = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .semantics {
                        contentDescription = "${isoDayFullName(isoDay)} ${if (selected) "selected" else "not selected"}"
                    }
                    .clickable { onToggleDay(isoDay) }
            ) {
                Text(
                    text = isoDaySingleLetter(isoDay),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg
                )
            }
        }
    }
}

private fun List<Reminder>.filterByQuery(query: String): List<Reminder> {
    if (query.isEmpty()) return this
    return filter { r ->
        r.title.contains(query, ignoreCase = true) ||
            r.note.contains(query, ignoreCase = true)
    }
}

private fun proofIcon(type: ProofType): ImageVector = when (type) {
    ProofType.PHOTO -> Icons.Rounded.CameraAlt
    ProofType.STEPS -> Icons.Rounded.DirectionsWalk
    ProofType.NFC -> Icons.Rounded.Nfc
    ProofType.NOTE -> Icons.Rounded.EditNote
    ProofType.NONE -> Icons.Rounded.CheckCircleOutline
}

private fun formatStreakLabel(count: Int, repeatRule: RepeatRule): String = when (repeatRule) {
    RepeatRule.DAILY, RepeatRule.WEEKDAYS -> "$count-day streak"
    else -> "$count in a row"
}

private fun formatTriggerTime(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val dt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val timeText = dt.format(DateTimeFormatter.ofPattern("h:mm a"))
    return when (dt.toLocalDate()) {
        today -> "Today · $timeText"
        today.plusDays(1) -> "Tomorrow · $timeText"
        today.minusDays(1) -> "Yesterday · $timeText"
        else -> dt.format(DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a"))
    }
}
