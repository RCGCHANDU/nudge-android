package com.nudge.reminders.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.EditNote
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.NoteProofDefaults
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface PhotoLoadState {
    data object None : PhotoLoadState
    data object Loading : PhotoLoadState
    data class Ready(val bitmap: Bitmap) : PhotoLoadState
    data object Failed : PhotoLoadState
}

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
    onConfirmNoteClick: (note: String) -> Unit = {},
    onOverrideDismiss: (reason: String) -> Unit,
    onCancel: (() -> Unit)? = null,
    scrollable: Boolean = true
) {
    var showOverride by rememberSaveable(reminder.id) { mutableStateOf(false) }
    var overrideReason by rememberSaveable(reminder.id) { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val enableInternalScroll = scrollable && constraints.hasBoundedHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (enableInternalScroll) {
                            Modifier.verticalScroll(rememberScrollState())
                        } else {
                            Modifier
                        }
                    )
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
                    ProofType.NOTE -> NoteProofSection(
                        reminderId = reminder.id,
                        customPrompt = reminder.proofNotePrompt,
                        onConfirmNoteClick = onConfirmNoteClick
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
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    val trimmed = overrideReason.trim()
                                    if (trimmed.length >= 8) {
                                        onOverrideDismiss(trimmed)
                                    }
                                }
                            ),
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
}

@Composable
fun SavedProofPhotoPreview(
    photoFilePath: String,
    contentDescription: String = "Saved proof photo",
    modifier: Modifier = Modifier
) {
    val photoState by produceState<PhotoLoadState>(
        initialValue = if (photoFilePath.isBlank()) PhotoLoadState.Failed else PhotoLoadState.Loading,
        key1 = photoFilePath
    ) {
        if (photoFilePath.isBlank()) {
            value = PhotoLoadState.Failed
        } else {
            value = PhotoLoadState.Loading
            val decoded = withContext(Dispatchers.IO) {
                decodeSampledRotatedBitmap(photoFilePath, maxDimPx = 1024)
            }
            value = if (decoded != null) {
                PhotoLoadState.Ready(decoded)
            } else {
                PhotoLoadState.Failed
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = 120.dp, minHeight = 140.dp)
            .heightIn(max = 280.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        when (val state = photoState) {
            is PhotoLoadState.Loading -> {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
            is PhotoLoadState.Ready -> {
                Image(
                    bitmap = state.bitmap.asImageBitmap(),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            is PhotoLoadState.Failed, is PhotoLoadState.None -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "Photo unavailable",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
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
    val photoState by produceState<PhotoLoadState>(
        initialValue = if (photoFilePath.isNullOrBlank()) PhotoLoadState.None else PhotoLoadState.Loading,
        key1 = photoFilePath
    ) {
        if (photoFilePath.isNullOrBlank()) {
            value = PhotoLoadState.None
        } else {
            value = PhotoLoadState.Loading
            val decoded = withContext(Dispatchers.IO) {
                decodeSampledRotatedBitmap(photoFilePath, maxDimPx = 1024)
            }
            value = if (decoded != null) {
                PhotoLoadState.Ready(decoded)
            } else {
                PhotoLoadState.Failed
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

    when (val state = photoState) {
        is PhotoLoadState.Loading -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }
        }
        is PhotoLoadState.Ready -> {
            Image(
                bitmap = state.bitmap.asImageBitmap(),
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
        }
        is PhotoLoadState.Failed -> {
            Text(
                text = "Couldn't load photo preview — please try taking it again.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onTakePhotoClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Retake photo")
            }
        }
        is PhotoLoadState.None -> {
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
}

private fun decodeSampledRotatedBitmap(path: String, maxDimPx: Int): Bitmap? {
    val file = File(path)
    if (!file.exists() || file.length() <= 0L) return null

    return try {
        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(path, boundsOpts)
        val rawWidth = boundsOpts.outWidth
        val rawHeight = boundsOpts.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) return null

        var sampleSize = 1
        while ((rawWidth / sampleSize) > maxDimPx || (rawHeight / sampleSize) > maxDimPx) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, decodeOpts) ?: return null

        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return decoded
        }

        val transformed = Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height, matrix, true
        )
        if (transformed !== decoded) {
            decoded.recycle()
        }
        transformed
    } catch (_: OutOfMemoryError) {
        null
    } catch (_: Exception) {
        null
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
private fun NoteProofSection(
    reminderId: String,
    customPrompt: String,
    onConfirmNoteClick: (String) -> Unit
) {
    var noteText by rememberSaveable(reminderId) { mutableStateOf("") }
    val normalized = NoteProofDefaults.normalizeNote(noteText)
    val isReady = NoteProofDefaults.isValidNote(noteText)
    val prompt = NoteProofDefaults.effectivePrompt(customPrompt)

    Icon(
        imageVector = Icons.Rounded.EditNote,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(34.dp)
    )
    Text(
        text = "Write a short note",
        style = MaterialTheme.typography.titleLarge
    )
    Text(
        text = prompt,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    OutlinedTextField(
        value = noteText,
        onValueChange = { raw ->
            if (raw.length <= NoteProofDefaults.MAX_LENGTH) {
                noteText = raw
            }
        },
        placeholder = { Text(prompt) },
        minLines = 2,
        maxLines = 4,
        supportingText = {
            Text(
                if (isReady) {
                    "${normalized.length} characters — ready to log"
                } else {
                    "${normalized.length}/${NoteProofDefaults.MIN_LENGTH} characters minimum"
                }
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                if (isReady) {
                    onConfirmNoteClick(normalized)
                }
            }
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = { onConfirmNoteClick(normalized) },
        enabled = isReady,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Confirm & mark done")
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
