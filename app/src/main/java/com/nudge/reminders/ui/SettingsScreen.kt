package com.nudge.reminders.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nudge.reminders.model.AlarmSoundMode
import com.nudge.reminders.model.NudgeSettings
import com.nudge.reminders.model.Reminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SNOOZE_PRESET_MINUTES = listOf(5, 10, 15, 30)
private val FOLLOW_UP_PRESET_MINUTES = listOf(10, 15, 30)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: NudgeSettings,
    reminders: List<Reminder>,
    statusNotice: StatusNotice?,
    photoHistoryRevision: Int = 0,
    onLoadPhotoHistoryStats: () -> Pair<Int, Long>,
    onClearPhotoHistory: () -> Unit,
    onClearStatusNotice: (Long) -> Unit,
    onUpdateSettings: ((NudgeSettings) -> NudgeSettings) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var editingQuietStart by remember { mutableStateOf(false) }
    var editingQuietEnd by remember { mutableStateOf(false) }
    var showPhotoLogDialog by remember { mutableStateOf(false) }
    var showClearPhotosConfirm by remember { mutableStateOf(false) }
    var photoStats by remember { mutableStateOf(0 to 0L) }

    LaunchedEffect(reminders, photoHistoryRevision) {
        photoStats = withContext(Dispatchers.IO) {
            onLoadPhotoHistoryStats()
        }
    }

    val (photoCount, photoBytes) = photoStats
    val photoReminders = remember(reminders) {
        reminders
            .filter { it.isCompleted && !it.proofPhotoPath.isNullOrBlank() }
            .sortedByDescending { it.completedAtMillis ?: it.triggerAtMillis }
    }

    LaunchedEffect(statusNotice?.id) {
        val notice = statusNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = notice.message,
            duration = SnackbarDuration.Short
        )
        onClearStatusNotice(notice.id)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Quiet Hours
            SettingsCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Quiet Hours",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = settings.quietHoursEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(quietHoursEnabled = enabled) }
                        }
                    )
                }

                Text(
                    text = "Calm follow-ups wait quietly until morning. Urgent alarms still come through.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuietTimeTile(
                        label = "Starts",
                        timeText = formatClockTime(settings.quietStartHour, settings.quietStartMinute),
                        enabled = settings.quietHoursEnabled,
                        onClick = { editingQuietStart = true },
                        modifier = Modifier.weight(1f)
                    )
                    QuietTimeTile(
                        label = "Ends",
                        timeText = formatClockTime(settings.quietEndHour, settings.quietEndMinute),
                        enabled = settings.quietHoursEnabled,
                        onClick = { editingQuietEnd = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 2. Snooze & Follow-ups
            SettingsCard {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Snooze,
                    title = "Snooze & follow-ups"
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Default snooze",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SNOOZE_PRESET_MINUTES.forEach { mins ->
                            FilterChip(
                                selected = settings.defaultSnoozeMinutes == mins,
                                onClick = {
                                    onUpdateSettings { it.copy(defaultSnoozeMinutes = mins) }
                                },
                                label = { Text("${mins}m") }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Calm follow-up delay",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FOLLOW_UP_PRESET_MINUTES.forEach { mins ->
                            FilterChip(
                                selected = settings.calmFollowUpMinutes == mins,
                                onClick = {
                                    onUpdateSettings { it.copy(calmFollowUpMinutes = mins) }
                                },
                                label = { Text("${mins}m") }
                            )
                        }
                    }
                }
            }

            // 3. Alert Sound
            SettingsCard {
                SettingsSectionHeader(
                    icon = Icons.Rounded.VolumeUp,
                    title = "Alert sound"
                )
                Text(
                    text = "Choose how urgent and escalated alerts sound.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AlarmSoundMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.alarmSoundMode == mode,
                            onClick = {
                                onUpdateSettings { it.copy(alarmSoundMode = mode) }
                            },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            // 4. Private Proof Photos
            SettingsCard {
                SettingsSectionHeader(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Private proof photos"
                )
                Text(
                    text = "$photoCount saved · ${formatSize(photoBytes)} (private, hidden from gallery)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showPhotoLogDialog = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("View photo log")
                    }
                    OutlinedButton(
                        onClick = { showClearPhotosConfirm = true },
                        enabled = photoCount > 0 || photoReminders.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = if (photoCount > 0 || photoReminders.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Clear photo history",
                            color = if (photoCount > 0 || photoReminders.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        )
                    }
                }
            }

            // 5. Backup & Restore
            SettingsCard {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Backup,
                    title = "Backup & restore"
                )
                Text(
                    text = "Save a local copy of your reminders or bring them back from a JSON backup file.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Upload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Export backup",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onImportBackup,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Import backup",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 6. About & Privacy
            SettingsCard {
                SettingsSectionHeader(
                    icon = Icons.Rounded.Lock,
                    title = "About & privacy"
                )
                Text(
                    text = "Nudge is 100% offline — your reminders, notes, and proof photos stay private on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Nudge v1.0",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                    TextButton(
                        onClick = onReplayOnboarding,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Replay welcome guide")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPhotoLogDialog) {
        ProofPhotoLogDialog(
            photoReminders = photoReminders,
            onDismiss = { showPhotoLogDialog = false }
        )
    }

    if (showClearPhotosConfirm) {
        AlertDialog(
            onDismissRequest = { showClearPhotosConfirm = false },
            title = { Text("Clear photo history?") },
            text = {
                Text(
                    if (photoCount > 0) {
                        "Permanently delete $photoCount private proof ${if (photoCount == 1) "photo" else "photos"} stored inside Nudge. Your completed reminders will remain in your Done list."
                    } else {
                        "Remove saved proof photo references from your completed reminders."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearPhotosConfirm = false
                        onClearPhotoHistory()
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPhotosConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (editingQuietStart) {
        ClockTimePickerDialog(
            initialHour = settings.quietStartHour,
            initialMinute = settings.quietStartMinute,
            title = "Quiet hours start",
            onConfirm = { hour, minute ->
                onUpdateSettings {
                    it.copy(quietStartHour = hour, quietStartMinute = minute)
                }
                editingQuietStart = false
            },
            onDismiss = { editingQuietStart = false }
        )
    }

    if (editingQuietEnd) {
        ClockTimePickerDialog(
            initialHour = settings.quietEndHour,
            initialMinute = settings.quietEndMinute,
            title = "Quiet hours end",
            onConfirm = { hour, minute ->
                onUpdateSettings {
                    it.copy(quietEndHour = hour, quietEndMinute = minute)
                }
                editingQuietEnd = false
            },
            onDismiss = { editingQuietEnd = false }
        )
    }
}

@Composable
private fun SettingsCard(
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    title: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun QuietTimeTile(
    label: String,
    timeText: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentAlpha = if (enabled) 1f else 0.55f
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.65f else 0.35f),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
            )
            Text(
                text = timeText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
            )
        }
    }
}

@Composable
private fun ProofPhotoLogDialog(
    photoReminders: List<Reminder>,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .heightIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Private proof photo log",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Stored only inside Nudge, hidden from your gallery",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close photo log"
                        )
                    }
                }

                if (photoReminders.isEmpty()) {
                    Text(
                        text = "No saved proof photos yet. Completed photo-proof reminders will show up here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp, horizontal = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(photoReminders, key = { it.id }) { reminder ->
                            val photoPath = reminder.proofPhotoPath ?: return@items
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
                                    SavedProofPhotoPreview(
                                        photoFilePath = photoPath,
                                        contentDescription = "Proof photo for ${reminder.title}",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp)
                                    )
                                    Text(
                                        text = reminder.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Completed ${formatCompletionTimestamp(reminder.completedAtMillis ?: reminder.triggerAtMillis)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> "${(safe + 512L) / 1024L} KB"
        else -> String.format(Locale.getDefault(), "%.1f MB", safe / (1024.0 * 1024.0))
    }
}

private fun formatCompletionTimestamp(millis: Long): String {
    val dt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    return dt.format(DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a"))
}
