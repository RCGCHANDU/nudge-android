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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: NudgeViewModel,
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    nfcSupported: Boolean,
    nfcEnabled: Boolean,
    photoFilePath: String?,
    stepCount: Int,
    usingStepFallback: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onStartVoiceInput: () -> Unit,
    onTestReminderNow: (Reminder) -> Unit,
    onTakeProofPhoto: (Reminder) -> Unit,
    onConfirmProofPhoto: (Reminder) -> Unit,
    onOverrideProof: (Reminder, String) -> Unit
) {
    val reminders by viewModel.reminders.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()
    val inputText by viewModel.inputText.collectAsState()
    val parsedPreview by viewModel.parsedPreview.collectAsState()
    val detailReminderId by viewModel.detailReminderId.collectAsState()
    val proofReminderId by viewModel.proofReminderId.collectAsState()
    val pairingReminderId by viewModel.pairingReminderId.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val zoneId = ZoneId.systemDefault()
    val today = LocalDate.now(zoneId)
    val todayList = reminders.filter { r ->
        !r.isCompleted && !Instant.ofEpochMilli(r.triggerAtMillis).atZone(zoneId).toLocalDate().isAfter(today)
    }
    val upcomingList = reminders.filter { r ->
        !r.isCompleted && Instant.ofEpochMilli(r.triggerAtMillis).atZone(zoneId).toLocalDate().isAfter(today)
    }
    val doneList = reminders.filter { it.isCompleted }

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
                parsedPreview = parsedPreview,
                onTextChange = viewModel::onInputChanged,
                onCycleUrgency = viewModel::cycleDraftUrgency,
                onCycleProof = viewModel::cycleDraftProof,
                onCycleRepeat = viewModel::cycleDraftRepeat,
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

            // Calm header
            Text(
                text = "Nudge",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = when {
                    todayList.isEmpty() -> "Nothing pressing right now. Stay calm."
                    todayList.size == 1 -> "1 gentle thing for today"
                    else -> "${todayList.size} things for today"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Subtle permission helper banner only when needed
            if (!notificationsAllowed || !exactAlarmsAllowed) {
                Spacer(Modifier.height(14.dp))
                PermissionBanner(
                    notificationsAllowed = notificationsAllowed,
                    exactAlarmsAllowed = exactAlarmsAllowed,
                    onRequestNotifications = onRequestNotifications,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings
                )
            }

            Spacer(Modifier.height(16.dp))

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

            Spacer(Modifier.height(12.dp))

            if (displayed.isEmpty()) {
                EmptyState(
                    tab = selectedTab,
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
                            onCheckTapped = { viewModel.onCheckTapped(reminder) },
                            onCardTapped = { viewModel.openDetail(reminder.id) }
                        )
                    }
                }
            }
        }
    }

    // Reminder Detail / Micro-Steps / NFC Pairing sheet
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
                isPairingNfc = pairingReminderId == detailReminder.id,
                nfcSupported = nfcSupported,
                onTestNow = {
                    viewModel.closeDetail()
                    onTestReminderNow(detailReminder)
                },
                onSnooze = {
                    viewModel.snoozeReminder(detailReminder.id, 10L)
                    viewModel.closeDetail()
                },
                onUpdateUrgency = { viewModel.updateUrgency(detailReminder.id, it) },
                onUpdateProof = { viewModel.updateProofType(detailReminder.id, it) },
                onToggleEscalation = { viewModel.toggleEscalation(detailReminder.id) },
                onStartNfcPairing = { viewModel.startNfcPairing(detailReminder.id) },
                onCancelNfcPairing = viewModel::cancelNfcPairing,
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
    if (proofReminder != null) {
        Dialog(onDismissRequest = viewModel::closeProofDialog) {
            ProofChallengeCard(
                reminder = proofReminder,
                photoFilePath = photoFilePath,
                stepCount = stepCount,
                usingStepFallback = usingStepFallback,
                nfcSupported = nfcSupported,
                nfcEnabled = nfcEnabled,
                nfcMismatchMessage = null,
                onTakePhotoClick = { onTakeProofPhoto(proofReminder) },
                onConfirmPhotoClick = { onConfirmProofPhoto(proofReminder) },
                onOverrideDismiss = { reason -> onOverrideProof(proofReminder, reason) },
                onCancel = viewModel::closeProofDialog
            )
        }
    }
}

@Composable
private fun PermissionBanner(
    notificationsAllowed: Boolean,
    exactAlarmsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit
) {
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
                imageVector = Icons.Rounded.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (!notificationsAllowed) {
                        "Allow notifications so nudges can reach you"
                    } else {
                        "Allow exact alarms for on-time alerts"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            TextButton(
                onClick = if (!notificationsAllowed) onRequestNotifications else onOpenExactAlarmSettings
            ) {
                Text("Allow")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
    reminder: Reminder,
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
                .padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Check circle
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            reminder.isCompleted -> MaterialTheme.colorScheme.primary
                            reminder.urgency == UrgencyLevel.URGENT -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        }
                    )
                    .clickable(onClick = onCheckTapped)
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

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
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

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniTag(
                        icon = Icons.Rounded.Schedule,
                        text = formatTriggerTime(reminder.triggerAtMillis),
                        isAlert = !reminder.isCompleted && reminder.triggerAtMillis < System.currentTimeMillis()
                    )
                    if (reminder.repeatRule != RepeatRule.NONE) {
                        MiniTag(icon = Icons.Rounded.Repeat, text = reminder.repeatRule.label)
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
                    .padding(top = 4.dp)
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
    isWarning: Boolean = false
) {
    val bg = when {
        isAlert -> MaterialTheme.colorScheme.errorContainer
        isWarning -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        isAlert -> MaterialTheme.colorScheme.onErrorContainer
        isWarning -> MaterialTheme.colorScheme.onSecondaryContainer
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
    onPickExample: (String) -> Unit
) {
    val examples = listOf(
        "Take vitamin D every morning at 8am photo",
        "Stretch in 20 mins walk 15 steps",
        "Pay electricity bill tomorrow 6pm urgent"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = when (tab) {
                ReminderTab.TODAY -> "All clear for today"
                ReminderTab.UPCOMING -> "No upcoming reminders yet"
                ReminderTab.DONE -> "Completed nudges appear here"
            },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Type or speak naturally below. Tap any example to try it:",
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
    parsedPreview: com.nudge.reminders.model.ParsedReminder?,
    onTextChange: (String) -> Unit,
    onCycleUrgency: () -> Unit,
    onCycleProof: () -> Unit,
    onCycleRepeat: () -> Unit,
    onVoiceClick: () -> Unit,
    onAddClick: () -> Unit
) {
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
            if (parsedPreview != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MiniTag(
                        icon = Icons.Rounded.Schedule,
                        text = formatTriggerTime(parsedPreview.triggerAtMillis)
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
                        label = {
                            val label = if (parsedPreview.proofType == ProofType.STEPS) {
                                "${parsedPreview.requiredSteps} steps"
                            } else {
                                parsedPreview.proofType.label
                            }
                            Text(label)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = proofIcon(parsedPreview.proofType),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    AssistChip(
                        onClick = onCycleRepeat,
                        label = { Text(parsedPreview.repeatRule.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Repeat,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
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
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f),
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
    isPairingNfc: Boolean,
    nfcSupported: Boolean,
    onTestNow: () -> Unit,
    onSnooze: () -> Unit,
    onUpdateUrgency: (UrgencyLevel) -> Unit,
    onUpdateProof: (ProofType) -> Unit,
    onToggleEscalation: () -> Unit,
    onStartNfcPairing: () -> Unit,
    onCancelNfcPairing: () -> Unit,
    onSuggestSteps: () -> Unit,
    onAddStep: (String) -> Unit,
    onToggleStep: (String) -> Unit,
    onDeleteStep: (String) -> Unit,
    onDeleteReminder: () -> Unit
) {
    var newStepText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = reminder.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = formatTriggerTime(reminder.triggerAtMillis) +
                if (reminder.repeatRule != RepeatRule.NONE) " · ${reminder.repeatRule.label}" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(onClick = onTestNow, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Test now")
            }
            OutlinedButton(onClick = onSnooze, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Snooze 10m")
            }
        }

        HorizontalDivider()

        // Style & Proof
        Text(text = "Alert style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UrgencyLevel.entries.forEach { level ->
                FilterChip(
                    selected = reminder.urgency == level,
                    onClick = { onUpdateUrgency(level) },
                    label = { Text(level.label) }
                )
            }
        }

        Text(text = "Proof to dismiss", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            text = "Tap an NFC tag to the back of your Pixel…",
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
                    enabled = nfcSupported,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Nfc, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (reminder.nfcTagId != null) {
                            "Paired (${reminder.nfcTagId.takeLast(8)}) · Tap to replace"
                        } else {
                            "Pair a specific NFC tag"
                        }
                    )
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
}

private fun proofIcon(type: ProofType): ImageVector = when (type) {
    ProofType.PHOTO -> Icons.Rounded.CameraAlt
    ProofType.STEPS -> Icons.Rounded.DirectionsWalk
    ProofType.NFC -> Icons.Rounded.Nfc
    ProofType.NONE -> Icons.Rounded.Warning
}

private fun formatTriggerTime(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val dt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
    val today = LocalDate.now(zone)
    val timeText = dt.format(DateTimeFormatter.ofPattern("h:mm a"))
    return when (dt.toLocalDate()) {
        today -> "Today · $timeText"
        today.plusDays(1) -> "Tomorrow · $timeText"
        today.minusDays(1) -> "Yesterday · $timeText"
        else -> dt.format(DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a"))
    }
}
