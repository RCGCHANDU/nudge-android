package com.nudge.reminders.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.RepeatIntervalDefaults
import com.nudge.reminders.model.RepeatIntervalUnit
import com.nudge.reminders.model.RepeatRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickDateTimePickerDialog(
    initialMillis: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val zoneId = remember { ZoneId.systemDefault() }
    val initialDt = remember(initialMillis, zoneId) {
        Instant.ofEpochMilli(initialMillis).atZone(zoneId)
    }

    var selectedDate by remember(initialMillis) { mutableStateOf(initialDt.toLocalDate()) }
    var selectedHour by remember(initialMillis) { mutableIntStateOf(initialDt.hour) }
    var selectedMinute by remember(initialMillis) { mutableIntStateOf(initialDt.minute) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val selectedDateTime = remember(selectedDate, selectedHour, selectedMinute, zoneId) {
        ZonedDateTime.of(selectedDate, LocalTime.of(selectedHour, selectedMinute), zoneId)
    }
    val isInPast = selectedDateTime.toInstant().toEpochMilli() <= System.currentTimeMillis()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Pick date & time",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "Quick presets",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AssistChip(
                        onClick = {
                            val target = ZonedDateTime.now(zoneId)
                                .plusMinutes(15)
                                .withSecond(0)
                                .withNano(0)
                            onConfirm(target.toInstant().toEpochMilli())
                        },
                        label = { Text("+15m") }
                    )
                    AssistChip(
                        onClick = {
                            val target = ZonedDateTime.now(zoneId)
                                .plusHours(1)
                                .withSecond(0)
                                .withNano(0)
                            onConfirm(target.toInstant().toEpochMilli())
                        },
                        label = { Text("+1h") }
                    )
                    AssistChip(
                        onClick = {
                            val now = ZonedDateTime.now(zoneId)
                            val tonight = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(20, 0), zoneId)
                            val target = if (tonight.isAfter(now)) tonight else tonight.plusDays(1)
                            onConfirm(target.toInstant().toEpochMilli())
                        },
                        label = { Text("Tonight 8pm") }
                    )
                    AssistChip(
                        onClick = {
                            val targetMillis = EscalationEngine.tomorrowMorningMillis(
                                now = ZonedDateTime.now(zoneId),
                                hour = 9,
                                minute = 0
                            )
                            onConfirm(targetMillis)
                        },
                        label = { Text("Tomorrow 9am") }
                    )
                }

                Text(
                    text = "Custom date & time",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                PickerRow(
                    icon = Icons.Rounded.CalendarToday,
                    label = "Date",
                    value = formatPickerDate(selectedDate, zoneId),
                    onClick = { showDatePicker = true }
                )

                PickerRow(
                    icon = Icons.Rounded.Schedule,
                    label = "Time",
                    value = formatClockTime(selectedHour, selectedMinute),
                    onClick = { showTimePicker = true }
                )

                if (isInPast) {
                    Text(
                        text = "This time has passed — choose a future time or save to trigger right away.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onConfirm(selectedDateTime.toInstant().toEpochMilli())
                        }
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val initialUtcMillis = remember(selectedDate) {
            selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMillis ->
                            selectedDate = Instant.ofEpochMilli(utcMillis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        ClockTimePickerDialog(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            title = "Select time",
            onConfirm = { hour, minute ->
                selectedHour = hour
                selectedMinute = minute
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClockTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    title: String,
    onConfirm: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour.coerceIn(0, 23),
        initialMinute = initialMinute.coerceIn(0, 59),
        is24Hour = is24Hour
    )
    var useKeyboardInput by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )

                if (useKeyboardInput) {
                    TimeInput(state = timePickerState)
                } else {
                    TimePicker(state = timePickerState)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
                        Icon(
                            imageVector = if (useKeyboardInput) {
                                Icons.Rounded.AccessTime
                            } else {
                                Icons.Rounded.Keyboard
                            },
                            contentDescription = if (useKeyboardInput) {
                                "Switch to clock dial"
                            } else {
                                "Switch to text input"
                            }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onConfirm(timePickerState.hour, timePickerState.minute) }
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun formatPickerDate(date: LocalDate, zoneId: ZoneId): String {
    val today = LocalDate.now(zoneId)
    val shortDate = date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy"))
    return when (date) {
        today -> "Today · ${date.format(DateTimeFormatter.ofPattern("MMM d"))}"
        today.plusDays(1) -> "Tomorrow · ${date.format(DateTimeFormatter.ofPattern("MMM d"))}"
        else -> shortDate
    }
}

internal fun formatClockTime(hour: Int, minute: Int): String {
    return LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        .format(DateTimeFormatter.ofPattern("h:mm a"))
}

internal fun formatRepeatLabel(
    rule: RepeatRule,
    customDays: Set<Int>,
    repeatIntervalValue: Int = RepeatIntervalDefaults.DEFAULT_VALUE,
    repeatIntervalUnit: RepeatIntervalUnit = RepeatIntervalDefaults.DEFAULT_UNIT
): String = when (rule) {
    RepeatRule.CUSTOM_DAYS -> {
        val valid = customDays.filter { it in 1..7 }.sorted()
        if (valid.isEmpty()) rule.label else valid.joinToString(", ") { isoDayShortName(it) }
    }
    RepeatRule.CUSTOM_INTERVAL -> RepeatIntervalDefaults.formatCompact(repeatIntervalValue, repeatIntervalUnit)
    else -> rule.label
}

internal fun isoDayShortName(isoDay: Int): String = when (isoDay) {
    1 -> "Mon"
    2 -> "Tue"
    3 -> "Wed"
    4 -> "Thu"
    5 -> "Fri"
    6 -> "Sat"
    7 -> "Sun"
    else -> ""
}

internal fun isoDaySingleLetter(isoDay: Int): String = when (isoDay) {
    1 -> "M"
    2 -> "T"
    3 -> "W"
    4 -> "T"
    5 -> "F"
    6 -> "S"
    7 -> "S"
    else -> ""
}

internal fun isoDayFullName(isoDay: Int): String = when (isoDay) {
    1 -> "Monday"
    2 -> "Tuesday"
    3 -> "Wednesday"
    4 -> "Thursday"
    5 -> "Friday"
    6 -> "Saturday"
    7 -> "Sunday"
    else -> ""
}
