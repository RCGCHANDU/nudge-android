package com.nudge.reminders

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.alarm.NotificationChannels
import com.nudge.reminders.data.ReminderRepository
import com.nudge.reminders.domain.StepBreakdownHelper
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.proof.NfcHelper
import com.nudge.reminders.proof.StepTracker
import com.nudge.reminders.ui.MicroStepsBlock
import com.nudge.reminders.ui.ProofChallengeCard
import com.nudge.reminders.ui.theme.NudgeTheme
import java.io.File

class AlarmAlertActivity : ComponentActivity() {

    private lateinit var repo: ReminderRepository
    private lateinit var stepTracker: StepTracker
    private val handler = Handler(Looper.getMainLooper())

    private var reminderState by mutableStateOf<Reminder?>(null)
    private var capturedPhotoPath by mutableStateOf<String?>(null)
    private var pendingPhotoPath: String? = null
    private var stepCount by mutableIntStateOf(0)
    private var usingStepFallback by mutableStateOf(false)
    private var nfcMismatchMessage by mutableStateOf<String?>(null)
    private var isMuted by mutableStateOf(false)

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var volumeStep = 0

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchProofCamera()
        else Toast.makeText(this, "Camera permission is needed for photo proof", Toast.LENGTH_SHORT).show()
    }

    private val activityRecognitionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (reminderState?.proofType == ProofType.STEPS) {
            stepTracker.start(preferDetector = granted)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        if (saved && pendingPhotoPath != null) {
            capturedPhotoPath = pendingPhotoPath
        }
    }

    private val volumeRampRunnable = object : Runnable {
        override fun run() {
            val player = mediaPlayer ?: return
            if (isMuted) return
            volumeStep += 1
            val fraction = (volumeStep / 12f).coerceIn(0.08f, 0.90f)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenFlags()
        NotificationChannels.ensureCreated(this)

        repo = ReminderRepository.getInstance(this)
        val reminderId = intent.getStringExtra(AlarmScheduler.EXTRA_REMINDER_ID)
        val loaded = reminderId?.let { repo.getById(it) }
        if (loaded == null || loaded.isCompleted) {
            finish()
            return
        }
        reminderState = loaded

        stepTracker = StepTracker(this) { count, fallback ->
            stepCount = count
            usingStepFallback = fallback
            val current = reminderState ?: return@StepTracker
            if (current.proofType == ProofType.STEPS && count >= current.requiredSteps) {
                completeAndFinish(current.id, "Walked $count steps")
            }
        }

        if (loaded.proofType == ProofType.STEPS) {
            startStepTrackingWithPermission()
        }

        startRampingAlarm()

        setContent {
            NudgeTheme {
                val reminder = reminderState ?: return@NudgeTheme
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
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
                        if (reminder.snoozeCount > 0) {
                            Text(
                                text = "Snoozed ${reminder.snoozeCount}× — starting small helps",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (!isMuted) {
                            TextButton(onClick = { muteAlarm() }) {
                                Icon(Icons.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Mute sound while I finish")
                            }
                        }

                        if (reminder.proofType != ProofType.NONE) {
                            ProofChallengeCard(
                                reminder = reminder,
                                photoFilePath = capturedPhotoPath,
                                stepCount = stepCount,
                                usingStepFallback = usingStepFallback,
                                nfcSupported = NfcHelper.isSupported(this@AlarmAlertActivity),
                                nfcEnabled = NfcHelper.isEnabled(this@AlarmAlertActivity),
                                nfcMismatchMessage = nfcMismatchMessage,
                                onTakePhotoClick = ::requestCameraAndLaunch,
                                onConfirmPhotoClick = {
                                    completeAndFinish(reminder.id, "Photo proof verified")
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
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Mark done")
                            }
                        }

                        MicroStepsBlock(
                            steps = reminder.microSteps,
                            onSuggestSteps = {
                                val steps = StepBreakdownHelper.suggestSteps(reminder.title)
                                reminderState = repo.updateMicroSteps(reminder.id, steps)
                            },
                            onToggleStep = { stepId ->
                                val updated = reminder.microSteps.map {
                                    if (it.id == stepId) it.copy(done = !it.done) else it
                                }
                                reminderState = repo.updateMicroSteps(reminder.id, updated)
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            OutlinedButton(
                                onClick = { snoozeAndFinish(reminder.id, 10L) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Snooze 10 minutes")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        NfcHelper.enableForegroundDispatch(this)
    }

    override fun onPause() {
        NfcHelper.disableForegroundDispatch(this)
        // Pause sound softly when leaving briefly (for example, to take a proof photo).
        stopAlarmMedia()
        super.onPause()
    }

    override fun onDestroy() {
        stopAlarmMedia()
        stepTracker.stop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tagHex = NfcHelper.extractTagHexId(intent) ?: return
        val reminder = reminderState ?: return
        if (reminder.proofType == ProofType.NFC) {
            val expected = reminder.nfcTagId
            if (expected == null || expected.equals(tagHex, ignoreCase = true)) {
                completeAndFinish(reminder.id, "NFC tag verified (${tagHex.takeLast(8)})")
            } else {
                nfcMismatchMessage = "That tag doesn't match the paired tag (${expected.takeLast(8)})."
            }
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
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun startRampingAlarm() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@AlarmAlertActivity, uri)
                isLooping = true
                setVolume(0.08f, 0.08f)
                prepare()
                start()
            }
            volumeStep = 1
            handler.postDelayed(volumeRampRunnable, 1_000L)
        } catch (_: Exception) {
            // Gracefully stay silent if no alarm ringtone is available.
        }

        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        try {
            val pattern = longArrayOf(0, 350, 450, 350, 800)
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } catch (_: Exception) {
            // Ignore vibration failures.
        }
    }

    private fun muteAlarm() {
        isMuted = true
        stopAlarmMedia()
    }

    private fun stopAlarmMedia() {
        handler.removeCallbacks(volumeRampRunnable)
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
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
            // Ignore cancel errors.
        }
    }

    private fun startStepTrackingWithPermission() {
        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            stepTracker.start(preferDetector = true)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }

    private fun requestCameraAndLaunch() {
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            launchProofCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchProofCamera() {
        val reminder = reminderState ?: return
        val proofsDir = File(cacheDir, "proofs").apply { mkdirs() }
        val photoFile = File(proofsDir, "alert_proof_${reminder.id}_${System.currentTimeMillis()}.jpg")
        pendingPhotoPath = photoFile.absolutePath
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        takePictureLauncher.launch(uri)
    }

    private fun completeAndFinish(reminderId: String, proofNote: String?) {
        stopAlarmMedia()
        stepTracker.stop()
        val nextOccurrence = repo.markCompleted(reminderId, proofNote)
        AlarmScheduler.cancel(this, reminderId)
        if (nextOccurrence != null) {
            AlarmScheduler.schedule(this, nextOccurrence)
        }
        finish()
    }

    private fun snoozeAndFinish(reminderId: String, minutes: Long) {
        stopAlarmMedia()
        stepTracker.stop()
        AlarmScheduler.cancel(this, reminderId)
        val updated = repo.recordSnooze(reminderId, minutes)
        if (updated != null) {
            AlarmScheduler.schedule(this, updated)
        }
        finish()
    }
}
