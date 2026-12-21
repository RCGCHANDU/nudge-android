package com.nudge.reminders

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.alarm.NotificationChannels
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.proof.NfcHelper
import com.nudge.reminders.proof.StepTracker
import com.nudge.reminders.ui.HomeScreen
import com.nudge.reminders.ui.NudgeViewModel
import com.nudge.reminders.ui.theme.NudgeTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: NudgeViewModel by viewModels()

    private var notificationsAllowed by mutableStateOf(true)
    private var exactAlarmsAllowed by mutableStateOf(true)
    private var pendingPhotoFilePath by mutableStateOf<String?>(null)
    private var capturedPhotoFilePath by mutableStateOf<String?>(null)
    private var pendingPhotoReminder: Reminder? = null
    private var stepCount by mutableIntStateOf(0)
    private var usingStepFallback by mutableStateOf(false)
    private var activeStepReminderId: String? = null

    private lateinit var stepTracker: StepTracker

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = granted
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingPhotoReminder?.let { launchCameraFor(it) }
        } else {
            Toast.makeText(this, "Camera permission is needed for photo proof", Toast.LENGTH_SHORT).show()
        }
    }

    private val activityRecognitionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (activeStepReminderId != null) {
            stepTracker.start(preferDetector = granted)
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        if (saved && pendingPhotoFilePath != null) {
            capturedPhotoFilePath = pendingPhotoFilePath
        }
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.onInputChanged(spoken)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationChannels.ensureCreated(this)

        stepTracker = StepTracker(this) { count, fallback ->
            stepCount = count
            usingStepFallback = fallback
            val currentId = activeStepReminderId ?: return@StepTracker
            val reminder = viewModel.reminders.value.firstOrNull { it.id == currentId } ?: return@StepTracker
            if (count >= reminder.requiredSteps) {
                stepTracker.stop()
                activeStepReminderId = null
                viewModel.completeReminder(currentId, proofNote = "Walked $count steps")
            }
        }

        refreshPermissionStates()
        handleDeepLinkIntent(intent)

        setContent {
            NudgeTheme {
                val reminders by viewModel.reminders.collectAsState()
                val proofReminderId by viewModel.proofReminderId.collectAsState()
                val proofReminder = proofReminderId?.let { id -> reminders.firstOrNull { it.id == id } }

                LaunchedEffect(proofReminder?.id, proofReminder?.proofType) {
                    if (proofReminder?.proofType == ProofType.STEPS) {
                        stepCount = 0
                        activeStepReminderId = proofReminder.id
                        val hasActivityPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.ACTIVITY_RECOGNITION
                            ) == PackageManager.PERMISSION_GRANTED
                        if (hasActivityPerm) {
                            stepTracker.start(preferDetector = true)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                        }
                    } else {
                        stepTracker.stop()
                        activeStepReminderId = null
                        if (proofReminder?.proofType != ProofType.PHOTO) {
                            capturedPhotoFilePath = null
                        }
                    }
                }

                HomeScreen(
                    viewModel = viewModel,
                    notificationsAllowed = notificationsAllowed,
                    exactAlarmsAllowed = exactAlarmsAllowed,
                    nfcSupported = NfcHelper.isSupported(this),
                    nfcEnabled = NfcHelper.isEnabled(this),
                    photoFilePath = capturedPhotoFilePath,
                    stepCount = stepCount,
                    usingStepFallback = usingStepFallback,
                    onRequestNotifications = ::requestNotificationsPermission,
                    onOpenExactAlarmSettings = ::openExactAlarmSettings,
                    onStartVoiceInput = ::launchVoiceInput,
                    onTestReminderNow = { reminder ->
                        val testIntent = Intent(this, AlarmAlertActivity::class.java).apply {
                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                        }
                        startActivity(testIntent)
                    },
                    onTakeProofPhoto = ::requestCameraAndLaunch,
                    onConfirmProofPhoto = { reminder ->
                        capturedPhotoFilePath = null
                        viewModel.completeReminder(reminder.id, proofNote = "Photo proof verified")
                    },
                    onOverrideProof = { reminder, reason ->
                        capturedPhotoFilePath = null
                        viewModel.completeReminder(reminder.id, proofNote = "Override: $reason")
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
        NfcHelper.enableForegroundDispatch(this)
    }

    override fun onPause() {
        NfcHelper.disableForegroundDispatch(this)
        super.onPause()
    }

    override fun onDestroy() {
        stepTracker.stop()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tagHex = NfcHelper.extractTagHexId(intent)
        if (tagHex != null) {
            if (viewModel.onNfcTagScanned(tagHex)) {
                return
            }
            val activeProofId = viewModel.proofReminderId.value
            val activeProof = activeProofId?.let { id ->
                viewModel.reminders.value.firstOrNull { it.id == id }
            }
            if (activeProof?.proofType == ProofType.NFC) {
                val expected = activeProof.nfcTagId
                if (expected == null || expected.equals(tagHex, ignoreCase = true)) {
                    viewModel.completeReminder(activeProof.id, proofNote = "NFC tag verified (${tagHex.takeLast(8)})")
                } else {
                    Toast.makeText(this, "That's a different NFC tag — try your paired one", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val breakdownId = intent?.getStringExtra(EXTRA_OPEN_BREAKDOWN_ID)
        if (!breakdownId.isNullOrBlank()) {
            viewModel.openDetail(breakdownId)
        }
    }

    private fun refreshPermissionStates() {
        notificationsAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        exactAlarmsAllowed = AlarmScheduler.canScheduleExact(this)
    }

    private fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }
    }

    private fun launchVoiceInput() {
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your reminder naturally…")
        }
        try {
            voiceLauncher.launch(speechIntent)
        } catch (_: Exception) {
            Toast.makeText(this, "Voice input isn't available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestCameraAndLaunch(reminder: Reminder) {
        pendingPhotoReminder = reminder
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            launchCameraFor(reminder)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCameraFor(reminder: Reminder) {
        val proofsDir = File(cacheDir, "proofs").apply { mkdirs() }
        val photoFile = File(proofsDir, "proof_${reminder.id}_${System.currentTimeMillis()}.jpg")
        pendingPhotoFilePath = photoFile.absolutePath
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        takePictureLauncher.launch(uri)
    }

    companion object {
        const val EXTRA_OPEN_BREAKDOWN_ID = "extra_open_breakdown_id"
    }
}
