package com.nudge.reminders

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.nudge.reminders.alarm.AlarmReceiver
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.alarm.NotificationChannels
import com.nudge.reminders.data.ProofPhotoStore
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.data.SettingsRepository
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.domain.StepBreakdownHelper
import com.nudge.reminders.model.AlarmSoundMode
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.proof.NfcHelper
import com.nudge.reminders.proof.StepTracker
import com.nudge.reminders.ui.MicroStepsBlock
import com.nudge.reminders.ui.ProofChallengeCard
import com.nudge.reminders.ui.theme.NudgeTheme
import com.nudge.reminders.widget.NudgeWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AlarmAlertActivity : ComponentActivity() {

    private lateinit var repo: ReminderRepository
    private lateinit var settingsRepo: SettingsRepository
    private var stepTracker: StepTracker? = null
    private val handler = Handler(Looper.getMainLooper())

    private var reminderState by mutableStateOf<Reminder?>(null)
    private var capturedPhotoPath by mutableStateOf<String?>(null)
    private var pendingPhotoPath: String? = null
    private var stepCount by mutableIntStateOf(0)
    private var baseStepCount: Int = 0
    private var usingStepFallback by mutableStateOf(false)
    private var nfcSupported by mutableStateOf(false)
    private var nfcEnabled by mutableStateOf(false)
    private var nfcMismatchMessage by mutableStateOf<String?>(null)
    private var isMuted by mutableStateOf(false)
    private var isTestMode by mutableStateOf(false)
    private var shouldRing by mutableStateOf(false)

    private var isAutoSilenced = false
    private var hasRequestedActivityRecognition = false
    private var awaitingActivityRecognitionResult = false
    private var isActivityResumed = false
    private var hasFinishedAction = false
    private var isSavingPhotoProof = false
    private var nfcReceiverRegistered = false

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var volumeStep = 0
    private var activeSoundMode: AlarmSoundMode = AlarmSoundMode.ALARM

    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, -1)
                nfcSupported = NfcHelper.isSupported(this@AlarmAlertActivity)
                nfcEnabled = NfcHelper.resolveAdapterEnabledState(
                    adapterState = state,
                    fallbackEnabled = NfcHelper.isEnabled(this@AlarmAlertActivity)
                )
                updateNfcForegroundDispatch()
            }
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchProofCamera()
        } else if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            Toast.makeText(this, "Enable Camera in Settings for photo proof", Toast.LENGTH_SHORT).show()
            openAppSettings()
        } else {
            Toast.makeText(this, "Camera permission is needed for photo proof", Toast.LENGTH_SHORT).show()
        }
    }

    private val activityRecognitionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        awaitingActivityRecognitionResult = false
        if (reminderState?.proofType == ProofType.STEPS && !isFinishing) {
            stepTracker?.stop()
            stepTracker?.start(preferDetector = granted)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val pending = pendingPhotoPath
        pendingPhotoPath = null
        if (saved && pending != null) {
            val previous = capturedPhotoPath
            if (previous != null && previous != pending) {
                deleteTempProofFile(previous)
            }
            capturedPhotoPath = pending
        } else if (pending != null) {
            deleteTempProofFile(pending)
        }
    }

    private val volumeRampRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer ?: return
            if (isMuted) return
            volumeStep += 1
            val fraction = when (activeSoundMode) {
                AlarmSoundMode.ALARM -> (volumeStep / 12f).coerceIn(0.08f, 0.90f)
                AlarmSoundMode.GENTLE -> {
                    val progress = ((volumeStep - 1).coerceIn(0, 11)) / 11f
                    (0.05f + progress * (0.45f - 0.05f)).coerceIn(0.05f, 0.45f)
                }
                AlarmSoundMode.VIBRATE_ONLY -> return
            }
            try {
                player.setVolume(fraction, fraction)
            } catch (_: Exception) {
                return
            }
            if (volumeStep < 12) {
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    private val autoSilenceRunnable = Runnable {
        isAutoSilenced = true
        isMuted = true
        stopAlarmMedia()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenFlags()
        NotificationChannels.ensureCreated(this)

        repo = ReminderRepository.getInstance(this)
        settingsRepo = SettingsRepository.getInstance(this)

        if (savedInstanceState != null) {
            pendingPhotoPath = savedInstanceState.getString(KEY_PENDING_PHOTO_PATH)
            capturedPhotoPath = savedInstanceState.getString(KEY_CAPTURED_PHOTO_PATH)
            baseStepCount = savedInstanceState.getInt(KEY_STEP_COUNT, 0)
            stepCount = baseStepCount
            isMuted = savedInstanceState.getBoolean(KEY_IS_MUTED, false)
            isTestMode = savedInstanceState.getBoolean(KEY_IS_TEST_MODE, false)
            shouldRing = savedInstanceState.getBoolean(KEY_SHOULD_RING, false)
            isAutoSilenced = savedInstanceState.getBoolean(KEY_IS_AUTO_SILENCED, false)
            hasRequestedActivityRecognition =
                savedInstanceState.getBoolean(KEY_REQUESTED_ACTIVITY_RECOGNITION, false)
            nfcMismatchMessage = savedInstanceState.getString(KEY_NFC_MISMATCH)
        } else {
            isTestMode = intent.getBooleanExtra(AlarmScheduler.EXTRA_TEST_MODE, false)
            shouldRing = intent.getBooleanExtra(AlarmScheduler.EXTRA_SHOULD_RING, isTestMode)
        }

        val reminderId = savedInstanceState?.getString(KEY_REMINDER_ID)
            ?: intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID)
        val loaded = reminderId?.let { repo.getById(it) }
        if (loaded == null || (loaded.isCompleted && !isTestMode)) {
            finish()
            return
        }
        reminderState = loaded
        nfcSupported = NfcHelper.isSupported(this)
        nfcEnabled = NfcHelper.isEnabled(this)

        if (!isTestMode && shouldRing) {
            silenceOverlappingNotificationIfNeeded(
                reminder = loaded,
                fromAudibleIntentExtra = savedInstanceState == null &&
                    intent.getBooleanExtra(AlarmScheduler.EXTRA_FROM_AUDIBLE_NOTIFICATION, false)
            )
        }

        stepTracker = StepTracker(this) { deltaCount, fallback ->
            val totalSteps = baseStepCount + deltaCount
            stepCount = totalSteps
            usingStepFallback = fallback
            val current = reminderState ?: return@StepTracker
            if (current.proofType == ProofType.STEPS && totalSteps >= current.requiredSteps) {
                completeAndFinish(current.id, "Walked $totalSteps steps")
            }
        }

        if (loaded.proofType == ProofType.NFC) {
            requestKeyguardDismissIfLocked()
        }

        setContent {
            NudgeTheme {
                val allReminders by repo.reminders.collectAsState()
                val settings by settingsRepo.settings.collectAsState()
                val activeSnapshot = reminderState
                val liveReminder = if (isTestMode) {
                    activeSnapshot
                } else {
                    activeSnapshot?.id?.let { id -> allReminders.firstOrNull { it.id == id } }
                }

                LaunchedEffect(liveReminder, isTestMode) {
                    if (!isTestMode && activeSnapshot != null) {
                        if (liveReminder == null || liveReminder.isCompleted) {
                            stopAlarmMedia()
                            stepTracker?.stop()
                            cleanupProofFiles()
                            finish()
                        } else {
                            reminderState = liveReminder
                        }
                    }
                }

                LaunchedEffect(liveReminder?.proofType) {
                    updateNfcForegroundDispatch()
                    if (liveReminder?.proofType != ProofType.STEPS) {
                        stepTracker?.stop()
                    }
                }

                val reminder = liveReminder ?: return@NudgeTheme

                BackHandler(enabled = reminder.proofType != ProofType.NONE && !isTestMode) {
                    Toast.makeText(
                        this@AlarmAlertActivity,
                        "Complete proof, use override, or snooze",
                        Toast.LENGTH_SHORT
                    ).show()
                }

                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (isTestMode) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "TEST PREVIEW — won't change your real reminder",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = if (reminder.escalationStage >= 2) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = when {
                                reminder.escalationStage >= 2 -> "URGENT REMINDER"
                                reminder.snoozeCount >= 2 -> "STILL WAITING"
                                else -> "NUDGE"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (reminder.escalationStage >= 2) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = reminder.title,
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center
                        )
                        if (reminder.note.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = reminder.note.trim(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                        if (reminder.streakCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "${reminder.streakCount} in a row",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        if (reminder.snoozeCount > 0) {
                            Text(
                                text = "Snoozed ${reminder.snoozeCount}× — starting small helps",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (shouldRing && !isMuted) {
                            val isVibrateOnly = settings.alarmSoundMode == AlarmSoundMode.VIBRATE_ONLY
                            TextButton(onClick = { muteAlarm() }) {
                                Icon(
                                    imageVector = if (isVibrateOnly) {
                                        Icons.Rounded.NotificationsOff
                                    } else {
                                        Icons.Rounded.VolumeOff
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isVibrateOnly) "Stop vibration" else "Mute sound while I finish")
                            }
                        }

                        if (reminder.proofType != ProofType.NONE) {
                            ProofChallengeCard(
                                reminder = reminder,
                                photoFilePath = capturedPhotoPath,
                                stepCount = stepCount,
                                usingStepFallback = usingStepFallback,
                                nfcSupported = nfcSupported,
                                nfcEnabled = nfcEnabled,
                                nfcMismatchMessage = nfcMismatchMessage,
                                onTakePhotoClick = ::requestCameraAndLaunch,
                                onConfirmPhotoClick = {
                                    confirmPhotoProofAndFinish(reminder.id)
                                },
                                onConfirmNoteClick = { note ->
                                    completeAndFinish(reminder.id, note)
                                },
                                onOverrideDismiss = { reason ->
                                    completeAndFinish(reminder.id, "Override: $reason")
                                }
                            )
                        } else {
                            Button(
                                onClick = { completeAndFinish(reminder.id, null) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Mark done")
                            }
                        }

                        MicroStepsBlock(
                            steps = reminder.microSteps,
                            onSuggestSteps = {
                                val steps = StepBreakdownHelper.suggestSteps(reminder.title)
                                if (isTestMode) {
                                    reminderState = reminder.copy(microSteps = steps)
                                } else {
                                    val updated = repo.update(reminder.id) { current ->
                                        current.copy(microSteps = steps)
                                    }
                                    if (updated != null) {
                                        reminderState = updated
                                    }
                                }
                            },
                            onToggleStep = { stepId ->
                                if (isTestMode) {
                                    reminderState = reminder.copy(
                                        microSteps = reminder.microSteps.map {
                                            if (it.id == stepId) it.copy(done = !it.done) else it
                                        }
                                    )
                                } else {
                                    val updated = repo.update(reminder.id) { current ->
                                        current.copy(
                                            microSteps = current.microSteps.map {
                                                if (it.id == stepId) it.copy(done = !it.done) else it
                                            }
                                        )
                                    }
                                    if (updated != null) {
                                        reminderState = updated
                                    }
                                }
                            }
                        )

                        FlexibleSnoozeSection(
                            defaultSnoozeMinutes = settings.defaultSnoozeMinutes,
                            onSnoozeMinutes = { minutes -> snoozeAndFinish(reminder.id, minutes) },
                            onSnoozeTomorrow = { snoozeUntilTomorrowAndFinish(reminder.id) }
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        reminderState?.id?.let { outState.putString(KEY_REMINDER_ID, it) }
        outState.putString(KEY_PENDING_PHOTO_PATH, pendingPhotoPath)
        outState.putString(KEY_CAPTURED_PHOTO_PATH, capturedPhotoPath)
        outState.putInt(KEY_STEP_COUNT, stepCount)
        outState.putBoolean(KEY_IS_MUTED, isMuted)
        outState.putBoolean(KEY_IS_TEST_MODE, isTestMode)
        outState.putBoolean(KEY_SHOULD_RING, shouldRing)
        outState.putBoolean(KEY_IS_AUTO_SILENCED, isAutoSilenced)
        outState.putBoolean(KEY_REQUESTED_ACTIVITY_RECOGNITION, hasRequestedActivityRecognition)
        outState.putString(KEY_NFC_MISMATCH, nfcMismatchMessage)
    }

    override fun onStart() {
        super.onStart()
        nfcSupported = NfcHelper.isSupported(this)
        if (!nfcReceiverRegistered && nfcSupported) {
            // ACTION_ADAPTER_STATE_CHANGED is a protected broadcast emitted by com.android.nfc (AID_NFC),
            // so RECEIVER_EXPORTED is required on Android 14+ to receive live adapter state changes.
            ContextCompat.registerReceiver(
                this,
                nfcStateReceiver,
                IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            nfcReceiverRegistered = true
        }
        nfcEnabled = NfcHelper.isEnabled(this)
        if (reminderState?.proofType == ProofType.STEPS && !isFinishing) {
            startStepTrackingWithPermission()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            nfcSupported = NfcHelper.isSupported(this)
            nfcEnabled = NfcHelper.isEnabled(this)
            updateNfcForegroundDispatch()
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        nfcSupported = NfcHelper.isSupported(this)
        nfcEnabled = NfcHelper.isEnabled(this)
        updateNfcForegroundDispatch()

        if (shouldRing && !isMuted && !isAutoSilenced && !isFinishing && !isSavingPhotoProof) {
            startRampingAlarm()
        }
    }

    override fun onPause() {
        isActivityResumed = false
        NfcHelper.disableForegroundDispatch(this)
        // Pause sound softly when leaving briefly (e.g. camera or permission dialog);
        // onResume() restarts it cleanly if still unmuted.
        stopAlarmMedia()
        super.onPause()
    }

    override fun onStop() {
        if (nfcReceiverRegistered) {
            try {
                unregisterReceiver(nfcStateReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
            nfcReceiverRegistered = false
        }
        baseStepCount = stepCount
        stepTracker?.stop()
        super.onStop()
    }

    override fun onDestroy() {
        stopAlarmMedia()
        stepTracker?.stop()
        if (isFinishing) {
            cleanupProofFiles()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tagHex = NfcHelper.extractTagHexId(intent)
        if (tagHex != null) {
            handleNfcTag(tagHex)
            return
        }

        val newReminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID) ?: return
        val newTestMode = intent.getBooleanExtra(AlarmScheduler.EXTRA_TEST_MODE, false)
        val newShouldRing = intent.getBooleanExtra(AlarmScheduler.EXTRA_SHOULD_RING, newTestMode)
        val newFromAudible = intent.getBooleanExtra(AlarmScheduler.EXTRA_FROM_AUDIBLE_NOTIFICATION, false)
        val loaded = repo.getById(newReminderId) ?: return
        if (loaded.isCompleted && !newTestMode) return

        setIntent(intent)

        if (!newTestMode && newShouldRing) {
            silenceOverlappingNotificationIfNeeded(
                reminder = loaded,
                fromAudibleIntentExtra = newFromAudible
            )
        }

        val currentId = reminderState?.id
        if (currentId == loaded.id && isTestMode == newTestMode) {
            reminderState = loaded
            if (newShouldRing && !shouldRing) {
                shouldRing = true
                isMuted = false
                isAutoSilenced = false
                if (isActivityResumed && !isFinishing) {
                    startRampingAlarm()
                }
            }
            return
        }

        // Switching to a different active reminder (or switching test/real mode).
        stopAlarmMedia()
        stepTracker?.stop()
        cleanupProofFiles()

        reminderState = loaded
        isTestMode = newTestMode
        shouldRing = newShouldRing
        isMuted = false
        isAutoSilenced = false
        hasFinishedAction = false
        isSavingPhotoProof = false
        hasRequestedActivityRecognition = false
        awaitingActivityRecognitionResult = false
        baseStepCount = 0
        stepCount = 0
        usingStepFallback = false
        nfcMismatchMessage = null
        stepTracker?.reset()

        if (loaded.proofType == ProofType.STEPS) {
            startStepTrackingWithPermission()
        }
        if (loaded.proofType == ProofType.NFC) {
            requestKeyguardDismissIfLocked()
        }
        updateNfcForegroundDispatch()

        if (shouldRing) {
            if (isActivityResumed && !isFinishing) {
                startRampingAlarm()
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun silenceOverlappingNotificationIfNeeded(
        reminder: Reminder,
        fromAudibleIntentExtra: Boolean
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notificationId = NotificationChannels.notificationIdFor(reminder.id)
        val activeChannelId = runCatching {
            manager.activeNotifications.firstOrNull { it.id == notificationId }?.notification?.channelId
        }.getOrNull()
        val shouldSilence = activeChannelId == NotificationChannels.CHANNEL_URGENT_FALLBACK ||
            (activeChannelId == null && fromAudibleIntentExtra)
        if (shouldSilence) {
            AlarmReceiver.postSilentOngoingReplacement(
                context = this,
                reminder = reminder,
                settings = settingsRepo.current()
            )
        }
    }

    private fun handleNfcTag(tagHex: String) {
        val reminder = reminderState ?: return
        if (reminder.proofType == ProofType.NFC) {
            val expected = reminder.nfcTagId
            if (expected == null || expected.equals(tagHex, ignoreCase = true)) {
                nfcMismatchMessage = null
                completeAndFinish(reminder.id, "NFC tag verified (${tagHex.takeLast(8)})")
            } else {
                nfcMismatchMessage = "That tag doesn't match the paired tag (${expected.takeLast(8)})."
            }
        }
    }

    private fun updateNfcForegroundDispatch() {
        if (isActivityResumed && nfcEnabled && reminderState?.proofType == ProofType.NFC) {
            NfcHelper.enableForegroundDispatch(this)
        } else {
            NfcHelper.disableForegroundDispatch(this)
        }
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun startRampingAlarm() {
        stopAlarmMedia()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val soundMode = settingsRepo.current().alarmSoundMode
        activeSoundMode = soundMode

        if (soundMode != AlarmSoundMode.VIBRATE_ONLY) {
            var player: MediaPlayer? = null
            try {
                val uri = when (soundMode) {
                    AlarmSoundMode.ALARM ->
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    AlarmSoundMode.GENTLE ->
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    AlarmSoundMode.VIBRATE_ONLY -> null
                }
                if (uri != null) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    requestAlarmAudioFocus(attrs)
                    val initialVolume = if (soundMode == AlarmSoundMode.GENTLE) 0.05f else 0.08f
                    player = MediaPlayer().apply {
                        setAudioAttributes(attrs)
                        setDataSource(this@AlarmAlertActivity, uri)
                        isLooping = true
                        setVolume(initialVolume, initialVolume)
                        prepare()
                        start()
                    }
                    mediaPlayer = player
                    volumeStep = 1
                    handler.postDelayed(volumeRampRunnable, 1_000L)
                }
            } catch (_: Exception) {
                try {
                    player?.release()
                } catch (_: Exception) {
                    // Ignore release errors.
                }
                mediaPlayer = null
                abandonAlarmAudioFocus()
            }
        }

        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        try {
            val pattern = if (soundMode == AlarmSoundMode.GENTLE) {
                longArrayOf(0, 180, 300, 180, 1000)
            } else {
                longArrayOf(0, 350, 450, 350, 800)
            }
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val vibrationAttrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator?.vibrate(effect, vibrationAttrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator?.vibrate(effect, audioAttrs)
            }
        } catch (_: Exception) {
            // Ignore vibration failures.
        }

        handler.postDelayed(autoSilenceRunnable, AUTO_SILENCE_TIMEOUT_MS)
    }

    private fun requestAlarmAudioFocus(attrs: AudioAttributes) {
        val manager = audioManager
            ?: (getSystemService(Context.AUDIO_SERVICE) as? AudioManager).also { audioManager = it }
            ?: return
        abandonAlarmAudioFocus()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .build()
        audioFocusRequest = request
        try {
            manager.requestAudioFocus(request)
        } catch (_: Exception) {
            // Ignore focus request failures.
        }
    }

    private fun abandonAlarmAudioFocus() {
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        try {
            audioManager?.abandonAudioFocusRequest(request)
        } catch (_: Exception) {
            // Ignore abandon failures.
        }
    }

    private fun muteAlarm() {
        isMuted = true
        stopAlarmMedia()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopAlarmMedia() {
        handler.removeCallbacks(volumeRampRunnable)
        handler.removeCallbacks(autoSilenceRunnable)
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
            // Already stopped.
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
            // Ignore release errors.
        }
        mediaPlayer = null
        abandonAlarmAudioFocus()
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
            // Ignore cancel errors.
        }
    }

    private fun startStepTrackingWithPermission() {
        if (awaitingActivityRecognitionResult) return
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            stepTracker?.start(preferDetector = true)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasRequestedActivityRecognition) {
            hasRequestedActivityRecognition = true
            awaitingActivityRecognitionResult = true
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            stepTracker?.start(preferDetector = false)
        }
    }

    private fun requestKeyguardDismissIfLocked(onUnlocked: (() -> Unit)? = null) {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguardManager?.isKeyguardLocked == true) {
            if (onUnlocked != null) {
                keyguardManager.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() {
                            onUnlocked()
                        }

                        override fun onDismissError() {
                            onUnlocked()
                        }
                    }
                )
            } else {
                keyguardManager.requestDismissKeyguard(this, null)
            }
        } else {
            onUnlocked?.invoke()
        }
    }

    private fun requestCameraAndLaunch() {
        requestKeyguardDismissIfLocked {
            val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (hasCamera) {
                launchProofCamera()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    private fun launchProofCamera() {
        val reminder = reminderState ?: return
        val proofsDir = File(cacheDir, "proofs").apply { mkdirs() }
        val photoFile = File(proofsDir, "alert_proof_${reminder.id}_${System.currentTimeMillis()}.jpg")
        deleteTempProofFile(pendingPhotoPath)
        pendingPhotoPath = photoFile.absolutePath
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
            takePictureLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            deleteTempProofFile(pendingPhotoPath)
            pendingPhotoPath = null
            Toast.makeText(this, "No camera app available on this device", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            deleteTempProofFile(pendingPhotoPath)
            pendingPhotoPath = null
            Toast.makeText(this, "Couldn't open camera right now", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAppSettings() {
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(settingsIntent)
        } catch (_: ActivityNotFoundException) {
            // No settings activity available.
        }
    }

    private fun deleteTempProofFile(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val tempDir = File(cacheDir, "proofs").canonicalFile
            val file = File(path).canonicalFile
            val tempPrefix = tempDir.path + File.separator
            if (file.path.startsWith(tempPrefix) && file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup of temp proof photos only.
        }
    }

    private fun cleanupProofFiles() {
        deleteTempProofFile(capturedPhotoPath)
        deleteTempProofFile(pendingPhotoPath)
        capturedPhotoPath = null
        pendingPhotoPath = null
    }

    private fun confirmPhotoProofAndFinish(reminderId: String) {
        if (hasFinishedAction || isSavingPhotoProof) return
        if (isTestMode) {
            completeAndFinish(reminderId, "Photo proof verified", null)
            return
        }
        val sourcePath = capturedPhotoPath
        if (sourcePath.isNullOrBlank()) {
            completeAndFinish(reminderId, "Photo proof verified", null)
            return
        }
        isSavingPhotoProof = true
        stopAlarmMedia()
        lifecycleScope.launch(Dispatchers.IO) {
            val savedPath = runCatching {
                ProofPhotoStore.saveVerifiedPhoto(
                    context = this@AlarmAlertActivity,
                    reminderId = reminderId,
                    sourcePath = sourcePath
                )
            }.getOrNull()
            withContext(Dispatchers.Main) {
                isSavingPhotoProof = false
                if (reminderState?.id == reminderId) {
                    completeAndFinish(reminderId, "Photo proof verified", savedPath)
                } else {
                    val nextOccurrence = repo.markCompleted(
                        reminderId,
                        "Photo proof verified",
                        savedPath
                    )
                    AlarmScheduler.cancel(this@AlarmAlertActivity, reminderId)
                    if (nextOccurrence != null) {
                        AlarmScheduler.schedule(this@AlarmAlertActivity, nextOccurrence)
                    }
                    NudgeWidgetProvider.requestUpdate(this@AlarmAlertActivity)
                }
            }
        }
    }

    private fun completeAndFinish(
        reminderId: String,
        proofNote: String?,
        proofPhotoPath: String? = null
    ) {
        if (hasFinishedAction || isSavingPhotoProof) return
        hasFinishedAction = true
        stopAlarmMedia()
        stepTracker?.stop()
        cleanupProofFiles()

        if (isTestMode) {
            val msg = if (!proofNote.isNullOrBlank()) {
                "Test preview complete ($proofNote) — real reminder unchanged"
            } else {
                "Test preview complete — real reminder unchanged"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val nextOccurrence = repo.markCompleted(reminderId, proofNote, proofPhotoPath)
        AlarmScheduler.cancel(this, reminderId)
        if (nextOccurrence != null) {
            AlarmScheduler.schedule(this, nextOccurrence)
        }
        NudgeWidgetProvider.requestUpdate(this)
        finish()
    }

    private fun snoozeAndFinish(reminderId: String, minutes: Long) {
        if (hasFinishedAction || isSavingPhotoProof) return
        hasFinishedAction = true
        stopAlarmMedia()
        stepTracker?.stop()
        cleanupProofFiles()

        if (isTestMode) {
            val label = if (minutes == 60L) "1h" else "${minutes}m"
            Toast.makeText(
                this,
                "Test preview snoozed ($label) — real reminder unchanged",
                Toast.LENGTH_SHORT
            ).show()
            finish()
            return
        }

        AlarmScheduler.cancel(this, reminderId)
        val updated = repo.recordSnooze(reminderId, minutes)
        if (updated != null) {
            AlarmScheduler.schedule(this, updated)
        }
        NudgeWidgetProvider.requestUpdate(this)
        finish()
    }

    private fun snoozeUntilTomorrowAndFinish(reminderId: String) {
        if (hasFinishedAction || isSavingPhotoProof) return
        hasFinishedAction = true
        stopAlarmMedia()
        stepTracker?.stop()
        cleanupProofFiles()

        if (isTestMode) {
            Toast.makeText(
                this,
                "Test preview snoozed until tomorrow 9:00 AM — real reminder unchanged",
                Toast.LENGTH_SHORT
            ).show()
            finish()
            return
        }

        val targetMillis = EscalationEngine.tomorrowMorningMillis()
        AlarmScheduler.cancel(this, reminderId)
        val updated = repo.recordSnoozeUntil(reminderId, targetMillis)
        if (updated != null) {
            AlarmScheduler.schedule(this, updated)
        }
        NudgeWidgetProvider.requestUpdate(this)
        finish()
    }

    companion object {
        private const val AUTO_SILENCE_TIMEOUT_MS = 5L * 60L * 1000L
        private const val KEY_REMINDER_ID = "key_reminder_id"
        private const val KEY_PENDING_PHOTO_PATH = "key_pending_photo_path"
        private const val KEY_CAPTURED_PHOTO_PATH = "key_captured_photo_path"
        private const val KEY_STEP_COUNT = "key_step_count"
        private const val KEY_IS_MUTED = "key_is_muted"
        private const val KEY_IS_TEST_MODE = "key_is_test_mode"
        private const val KEY_SHOULD_RING = "key_should_ring"
        private const val KEY_IS_AUTO_SILENCED = "key_is_auto_silenced"
        private const val KEY_REQUESTED_ACTIVITY_RECOGNITION = "key_requested_activity_recognition"
        private const val KEY_NFC_MISMATCH = "key_nfc_mismatch"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlexibleSnoozeSection(
    defaultSnoozeMinutes: Int,
    onSnoozeMinutes: (Long) -> Unit,
    onSnoozeTomorrow: () -> Unit
) {
    val safeDefault = defaultSnoozeMinutes.coerceAtLeast(1)
    val quickPresets = listOf(
        10 to "10m",
        30 to "30m",
        60 to "1h"
    ).filter { (minutes, _) -> minutes != safeDefault }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = { onSnoozeMinutes(safeDefault.toLong()) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Rounded.Snooze,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Snooze ${safeDefault}m")
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            quickPresets.forEach { (minutes, label) ->
                AssistChip(
                    onClick = { onSnoozeMinutes(minutes.toLong()) },
                    label = { Text(label) }
                )
            }
            AssistChip(
                onClick = onSnoozeTomorrow,
                label = { Text("Tomorrow") }
            )
        }
    }
}
