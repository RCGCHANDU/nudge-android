package com.nudge.reminders.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import java.io.File

@Composable
fun ProofChallengeCard(
    reminder: Reminder,
    photoFilePath: String?,
    stepCount: Int,
    usingStepFallback: Boolean,
    nfcSupported: Boolean,
    nfcEnabled: Boolean,
    nfcMismatchMessage: String?,
    onTakePhotoClick: () -> Unit,
    onConfirmPhotoClick: () -> Unit,
    onOverrideDismiss: (reason: String) -> Unit,
    onCancel: (() -> Unit)? = null
) {
    var showOverride by remember { mutableStateOf(false) }
    var overrideReason by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (reminder.proofType) {
                ProofType.PHOTO -> PhotoProofSection(
                    photoFilePath = photoFilePath,
                    onTakePhotoClick = onTakePhotoClick,
                    onConfirmPhotoClick = onConfirmPhotoClick
                )
                ProofType.STEPS -> StepProofSection(
                    stepCount = stepCount,
                    targetSteps = reminder.requiredSteps,
                    usingFallback = usingStepFallback
                )
                ProofType.NFC -> NfcProofSection(
                    pairedTagId = reminder.nfcTagId,
                    nfcSupported = nfcSupported,
                    nfcEnabled = nfcEnabled,
                    mismatchMessage = nfcMismatchMessage
                )
                ProofType.NONE -> Unit
            }

            if (showOverride) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Write a quick reason (at least 8 characters) to dismiss without proof:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = overrideReason,
                        onValueChange = { overrideReason = it },
                        placeholder = { Text("e.g. Already out of the house") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showOverride = false }) {
                            Text("Back")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onOverrideDismiss(overrideReason.trim()) },
                            enabled = overrideReason.trim().length >= 8
                        ) {
                            Text("Dismiss")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (onCancel != null) Arrangement.SpaceBetween else Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onCancel != null) {
                        TextButton(onClick = onCancel) {
                            Text("Later")
                        }
                    }
                    TextButton(onClick = { showOverride = true }) {
                        Text(
                            text = "Can't prove right now?",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoProofSection(
    photoFilePath: String?,
    onTakePhotoClick: () -> Unit,
    onConfirmPhotoClick: () -> Unit
) {
    val bitmap = remember(photoFilePath) {
        photoFilePath?.let { path ->
            val file = File(path)
            if (file.exists() && file.length() > 0L) {
                BitmapFactory.decodeFile(path)
            } else {
                null
            }
        }
    }

    Icon(
        imageVector = Icons.Rounded.CameraAlt,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp)
    )
    Text(
        text = "Snap a quick photo",
        style = MaterialTheme.typography.titleLarge
    )
    Text(
        text = "Take a photo showing you finished this task. It stays private on your phone.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Proof photo preview",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(16.dp))
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onTakePhotoClick,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Retake")
            }
            Button(
                onClick = onConfirmPhotoClick,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("All done")
            }
        }
    } else {
        Button(
            onClick = onTakePhotoClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open camera")
        }
    }
}

@Composable
private fun StepProofSection(
    stepCount: Int,
    targetSteps: Int,
    usingFallback: Boolean
) {
    val safeTarget = targetSteps.coerceAtLeast(1)
    val progress = (stepCount.toFloat() / safeTarget.toFloat()).coerceIn(0f, 1f)

    Icon(
        imageVector = Icons.Rounded.DirectionsWalk,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp)
    )
    Text(
        text = "Walk $safeTarget steps",
        style = MaterialTheme.typography.titleLarge
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(128.dp)
    ) {
        CircularProgressIndicator(
            progress = { 1f },
            modifier = Modifier.size(128.dp),
            strokeWidth = 10.dp,
            color = MaterialTheme.colorScheme.surfaceVariant
        )
        CircularProgressIndicator(
            progress = { progress },
            modifier = Modifier.size(128.dp),
            strokeWidth = 10.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$stepCount",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "of $safeTarget",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Text(
        text = if (usingFallback) {
            "Walk naturally with your phone — using motion sensing."
        } else {
            "Walk naturally with your phone to complete automatically."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun NfcProofSection(
    pairedTagId: String?,
    nfcSupported: Boolean,
    nfcEnabled: Boolean,
    mismatchMessage: String?
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(84.dp)
            .clip(RoundedCornerShape(42.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
    ) {
        Icon(
            imageVector = Icons.Rounded.Nfc,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(40.dp)
        )
    }
    Text(
        text = if (pairedTagId != null) "Tap your paired tag" else "Tap any NFC tag",
        style = MaterialTheme.typography.titleLarge
    )
    Text(
        text = when {
            !nfcSupported -> "This phone doesn't have NFC — use the override below to dismiss."
            !nfcEnabled -> "Turn on NFC in your Pixel settings, then tap your tag to the back of the phone."
            pairedTagId != null -> "Waiting for tag ending in ${pairedTagId.takeLast(8)}…"
            else -> "Hold an NFC tag or sticker against the back of your Pixel."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    if (!mismatchMessage.isNullOrBlank()) {
        Text(
            text = mismatchMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun MicroStepsBlock(
    steps: List<MicroStep>,
    onSuggestSteps: () -> Unit,
    onToggleStep: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (steps.isEmpty()) {
            OutlinedButton(
                onClick = onSuggestSteps,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Break into tiny 2-minute steps")
            }
        } else {
            steps.forEach { step ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = step.done,
                        onCheckedChange = { onToggleStep(step.id) }
                    )
                    Text(
                        text = step.text,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (step.done) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (step.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (step.done) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
