package com.nudge.reminders

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.nudge.reminders.alarm.AlarmScheduler
import com.nudge.reminders.alarm.NotificationChannels
import com.nudge.reminders.data.ProofPhotoStore
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.proof.NfcHelper
import com.nudge.reminders.proof.StepTracker
import com.nudge.reminders.ui.HomeScreen
import com.nudge.reminders.ui.NudgeViewModel
import com.nudge.reminders.ui.OnboardingScreen
import com.nudge.reminders.ui.ReminderTab
import com.nudge.reminders.ui.SettingsScreen
import com.nudge.reminders.ui.theme.NudgeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: NudgeViewModel by viewModels()

    private var notificationsAllowed by mutableStateOf(true)
    private var exactAlarmsAllowed by mutableStateOf(true)
    private var fullScreenIntentAllowed by mutableStateOf(true)
    private var previousExactAlarmsAllowed: Boolean? = null

    private var nfcSupported by mutableStateOf(false)
    private var nfcEnabled by mutableStateOf(false)
    private var nfcMismatchMessage by mutableStateOf<String?>(null)
    private var isResumedState = false
    private var isNfcReceiverRegistered = false

    private var pendingPhotoFilePath by mutableStateOf<String?>(null)
    private var capturedPhotoFilePath by mutableStateOf<String?>(null)
    private var pendingPhotoReminderId: String? = null
    private var stepCount by mutableIntStateOf(0)
    private var usingStepFallback by mutableStateOf(false)
    private var activeStepReminderId: String? = null
    private var resumeTick by mutableIntStateOf(0)
    private var showSettings by mutableStateOf(false)
    private var replayingOnboarding by mutableStateOf(false)
    private var focusQuickCaptureTick by mutableIntStateOf(0)
    private var pendingVoiceCaptureLaunch by mutableStateOf(false)
    private var savingProofPhoto by mutableStateOf(false)

    private lateinit var stepTracker: StepTracker

    private val nfcStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, -1)
                nfcSupported = NfcHelper.isSupported(this@MainActivity)
                nfcEnabled = NfcHelper.resolveAdapterEnabledState(
                    adapterState = state,
                    fallbackEnabled = NfcHelper.isEnabled(this@MainActivity)
                )
                updateNfcForegroundDispatch()
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = granted
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            markPermissionAsked(KEY_ASKED_NOTIFICATIONS)
            if (!ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)) {
                Toast.makeText(
                    this,
                    "Notifications are disabled — tap Allow to open Settings",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val reminder = pendingPhotoReminderId?.let { id ->
                viewModel.reminders.value.firstOrNull { it.id == id }
            }
            if (reminder != null) {
                launchCameraFor(reminder)
            }
        } else {
            val hadAskedBefore = hasAskedPermission(KEY_ASKED_CAMERA)
            markPermissionAsked(KEY_ASKED_CAMERA)
            if (hadAskedBefore &&
                !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA)
            ) {
                Toast.makeText(
                    this,
                    "Enable camera permission in App Settings for photo proof",
                    Toast.LENGTH_LONG
                ).show()
                openAppDetailsSettings()
            } else {
                Toast.makeText(this, "Camera permission is needed for photo proof", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val activityRecognitionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (activeStepReminderId != null) {
            stepTracker.stop()
            stepTracker.start(preferDetector = granted, initialCount = stepCount)
            if (!stepTracker.isRunning) {
                Toast.makeText(
                    this,
                    "Step sensor unavailable — use the override below if needed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val pending = pendingPhotoFilePath
        pendingPhotoFilePath = null
        if (saved && pending != null) {
            val previous = capturedPhotoFilePath
            capturedPhotoFilePath = pending
            if (previous != null && previous != pending) {
                deleteProofFile(previous)
            }
        } else if (pending != null) {
            deleteProofFile(pending)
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

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val json = viewModel.exportRemindersJson()
        lifecycleScope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val stream = runCatching { contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: contentResolver.openOutputStream(uri)
                stream?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                    writer.write(json)
                } != null
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (saved) {
                    viewModel.showMessage("Backup saved")
                } else {
                    viewModel.showMessage("Couldn't save backup file")
                }
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                contentResolver.openInputStream(uri)?.use { stream ->
                    readBoundedUtf8(stream, MAX_BACKUP_BYTES)
                }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (raw != null) {
                    viewModel.importRemindersJson(raw)
                } else {
                    viewModel.showMessage("Couldn't read that backup file")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationChannels.ensureCreated(this)

        if (savedInstanceState != null) {
            pendingPhotoFilePath = savedInstanceState.getString(KEY_PENDING_PHOTO_PATH)
            capturedPhotoFilePath = savedInstanceState.getString(KEY_CAPTURED_PHOTO_PATH)
            pendingPhotoReminderId = savedInstanceState.getString(KEY_PENDING_PHOTO_REMINDER_ID)
            stepCount = savedInstanceState.getInt(KEY_STEP_COUNT, 0)
            activeStepReminderId = savedInstanceState.getString(KEY_ACTIVE_STEP_REMINDER_ID)
            nfcMismatchMessage = savedInstanceState.getString(KEY_NFC_MISMATCH_MESSAGE)
            showSettings = savedInstanceState.getBoolean(KEY_SHOW_SETTINGS, false)
            replayingOnboarding = savedInstanceState.getBoolean(KEY_REPLAYING_ONBOARDING, false)
            viewModel.restoreProofReminder(savedInstanceState.getString(KEY_PROOF_REMINDER_ID))
        } else {
            lifecycleScope.launch(Dispatchers.IO) {
                pruneStaleProofFiles()
            }
        }

        stepTracker = StepTracker(this) { count, fallback ->
            stepCount = count
            usingStepFallback = fallback
            val currentId = activeStepReminderId ?: return@StepTracker
            val reminder = viewModel.reminders.value.firstOrNull { it.id == currentId } ?: return@StepTracker
            if (!reminder.isCompleted && count >= reminder.requiredSteps) {
                stepTracker.stop()
                activeStepReminderId = null
                stepCount = 0
                viewModel.completeReminder(currentId, proofNote = "Walked $count steps")
            }
        }

        refreshPermissionStates()
        refreshNfcStates()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            NudgeTheme {
                val reminders by viewModel.reminders.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val statusNotice by viewModel.statusNotice.collectAsState()
                val photoHistoryRevision by viewModel.photoHistoryRevision.collectAsState()
                val proofReminderId by viewModel.proofReminderId.collectAsState()
                val pairingReminderId by viewModel.pairingReminderId.collectAsState()
                val proofReminder = proofReminderId?.let { id -> reminders.firstOrNull { it.id == id } }

                LaunchedEffect(settings.hasCompletedOnboarding, reminders.isEmpty(), replayingOnboarding) {
                    if (!settings.hasCompletedOnboarding && reminders.isNotEmpty() && !replayingOnboarding) {
                        viewModel.completeOnboarding()
                    }
                }

                val showOnboarding = replayingOnboarding ||
                    (!settings.hasCompletedOnboarding && reminders.isEmpty())

                BackHandler(enabled = showSettings) {
                    showSettings = false
                }

                BackHandler(enabled = !showSettings && replayingOnboarding) {
                    replayingOnboarding = false
                    viewModel.completeOnboarding()
                }

                LaunchedEffect(pendingVoiceCaptureLaunch, showSettings, showOnboarding) {
                    if (pendingVoiceCaptureLaunch && !showSettings && !showOnboarding) {
                        pendingVoiceCaptureLaunch = false
                        launchVoiceInput()
                    }
                }

                LaunchedEffect(proofReminderId, proofReminder?.isCompleted) {
                    if (proofReminderId != null && (proofReminder == null || proofReminder.isCompleted)) {
                        closeHomeProofDialog()
                    }
                }

                LaunchedEffect(proofReminder?.id, proofReminder?.proofType) {
                    if (proofReminder != null && !proofReminder.isCompleted && proofReminder.proofType == ProofType.STEPS) {
                        val isSameReminder = activeStepReminderId == proofReminder.id
                        if (!isSameReminder) {
                            stepTracker.stop()
                            stepCount = 0
                            activeStepReminderId = proofReminder.id
                        }
                        startStepTrackingForActiveReminder(initialCount = stepCount)
                    } else {
                        stepTracker.stop()
                        stepCount = 0
                        activeStepReminderId = null
                        if (proofReminder?.proofType != ProofType.PHOTO && !savingProofPhoto) {
                            clearCapturedPhoto(deleteFile = true)
                        }
                    }
                    if (proofReminder?.proofType != ProofType.NFC) {
                        nfcMismatchMessage = null
                    }
                }

                LaunchedEffect(showOnboarding, showSettings, pairingReminderId, proofReminder?.id, proofReminder?.proofType, proofReminder?.isCompleted, nfcEnabled) {
                    updateNfcForegroundDispatch()
                }

                if (showOnboarding) {
                    OnboardingScreen(
                        notificationsAllowed = notificationsAllowed,
                        exactAlarmsAllowed = exactAlarmsAllowed,
                        fullScreenIntentAllowed = fullScreenIntentAllowed,
                        onRequestNotifications = ::requestNotificationsPermission,
                        onOpenExactAlarmSettings = ::openExactAlarmSettings,
                        onOpenFullScreenIntentSettings = ::openFullScreenIntentSettings,
                        onGetStarted = {
                            replayingOnboarding = false
                            viewModel.completeOnboarding()
                        }
                    )
                } else if (showSettings) {
                    SettingsScreen(
                        settings = settings,
                        reminders = reminders,
                        statusNotice = statusNotice,
                        photoHistoryRevision = photoHistoryRevision,
                        onLoadPhotoHistoryStats = viewModel::proofPhotoHistoryStats,
                        onClearPhotoHistory = viewModel::clearProofPhotoHistory,
                        onClearStatusNotice = viewModel::clearStatusNotice,
                        onUpdateSettings = viewModel::updateSettings,
                        onExportBackup = ::launchExportBackup,
                        onImportBackup = ::launchImportBackup,
                        onReplayOnboarding = {
                            showSettings = false
                            replayingOnboarding = true
                            viewModel.resetOnboarding()
                        },
                        onBack = { showSettings = false }
                    )
                } else {
                    HomeScreen(
                        viewModel = viewModel,
                        notificationsAllowed = notificationsAllowed,
                        exactAlarmsAllowed = exactAlarmsAllowed,
                        fullScreenIntentAllowed = fullScreenIntentAllowed,
                        nfcSupported = nfcSupported,
                        nfcEnabled = nfcEnabled,
                        nfcMismatchMessage = nfcMismatchMessage,
                        photoFilePath = capturedPhotoFilePath,
                        stepCount = stepCount,
                        usingStepFallback = usingStepFallback,
                        resumeTick = resumeTick,
                        focusQuickCaptureTick = focusQuickCaptureTick,
                        onOpenSettings = {
                            viewModel.clearCurrentStatusNotice()
                            showSettings = true
                        },
                        onRequestNotifications = ::requestNotificationsPermission,
                        onOpenExactAlarmSettings = ::openExactAlarmSettings,
                        onOpenFullScreenIntentSettings = ::openFullScreenIntentSettings,
                        onStartVoiceInput = ::launchVoiceInput,
                        onTestReminderNow = { reminder ->
                            val testIntent = Intent(this, AlarmAlertActivity::class.java).apply {
                                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                                putExtra(AlarmScheduler.EXTRA_TEST_MODE, true)
                                putExtra(AlarmScheduler.EXTRA_SHOULD_RING, true)
                            }
                            startActivity(testIntent)
                        },
                        onTakeProofPhoto = ::requestCameraAndLaunch,
                        onConfirmProofPhoto = { reminder ->
                            if (!savingProofPhoto) {
                                val sourcePath = capturedPhotoFilePath
                                if (sourcePath.isNullOrBlank()) {
                                    nfcMismatchMessage = null
                                    viewModel.completeReminder(
                                        reminderId = reminder.id,
                                        proofNote = "Photo proof verified",
                                        proofPhotoPath = null
                                    )
                                } else {
                                    savingProofPhoto = true
                                    nfcMismatchMessage = null
                                    lifecycleScope.launch(Dispatchers.IO) {
                                        val savedPath = ProofPhotoStore.saveVerifiedPhoto(
                                            applicationContext,
                                            reminder.id,
                                            sourcePath
                                        )
                                        deleteProofFile(sourcePath)
                                        withContext(Dispatchers.Main) {
                                            savingProofPhoto = false
                                            clearCapturedPhoto(deleteFile = false)
                                            viewModel.completeReminder(
                                                reminderId = reminder.id,
                                                proofNote = "Photo proof verified",
                                                proofPhotoPath = savedPath
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        onConfirmProofNote = { reminder, note ->
                            clearCapturedPhoto(deleteFile = !savingProofPhoto)
                            nfcMismatchMessage = null
                            viewModel.completeReminder(reminder.id, proofNote = note)
                        },
                        onOverrideProof = { reminder, reason ->
                            clearCapturedPhoto(deleteFile = !savingProofPhoto)
                            nfcMismatchMessage = null
                            viewModel.completeReminder(reminder.id, proofNote = "Override: $reason")
                        },
                        onCloseProofDialog = ::closeHomeProofDialog
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_PHOTO_PATH, pendingPhotoFilePath)
        outState.putString(KEY_CAPTURED_PHOTO_PATH, capturedPhotoFilePath)
        outState.putString(KEY_PENDING_PHOTO_REMINDER_ID, pendingPhotoReminderId)
        outState.putInt(KEY_STEP_COUNT, stepCount)
        outState.putString(KEY_ACTIVE_STEP_REMINDER_ID, activeStepReminderId)
        outState.putString(KEY_PROOF_REMINDER_ID, viewModel.proofReminderId.value)
        outState.putString(KEY_NFC_MISMATCH_MESSAGE, nfcMismatchMessage)
        outState.putBoolean(KEY_SHOW_SETTINGS, showSettings)
        outState.putBoolean(KEY_REPLAYING_ONBOARDING, replayingOnboarding)
    }

    override fun onStart() {
        super.onStart()
        if (!isNfcReceiverRegistered) {
            // ACTION_ADAPTER_STATE_CHANGED is a protected broadcast emitted by com.android.nfc (AID_NFC),
            // so RECEIVER_EXPORTED is required on Android 14+ to receive live adapter state changes.
            ContextCompat.registerReceiver(
                this,
                nfcStateReceiver,
                IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            isNfcReceiverRegistered = true
        }
        refreshNfcStates()
        val currentStepId = activeStepReminderId
        if (currentStepId != null && viewModel.proofReminderId.value == currentStepId) {
            val active = viewModel.reminders.value.firstOrNull { it.id == currentStepId }
            if (active != null && !active.isCompleted && active.proofType == ProofType.STEPS) {
                startStepTrackingForActiveReminder(
                    initialCount = stepCount,
                    requestPermissionIfMissing = false
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isResumedState = true
        resumeTick += 1
        refreshPermissionStates()
        refreshNfcStates()
        updateNfcForegroundDispatch()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            refreshNfcStates()
            updateNfcForegroundDispatch()
        }
    }

    override fun onPause() {
        isResumedState = false
        NfcHelper.disableForegroundDispatch(this)
        super.onPause()
    }

    override fun onStop() {
        stepTracker.stop()
        if (isNfcReceiverRegistered) {
            try {
                unregisterReceiver(nfcStateReceiver)
            } catch (_: IllegalArgumentException) {
                // Receiver was not registered.
            }
            isNfcReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        stepTracker.stop()
        if (isFinishing) {
            clearCapturedPhoto(deleteFile = !savingProofPhoto)
            pendingPhotoFilePath?.let { deleteProofFile(it) }
            pendingPhotoFilePath = null
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tagHex = NfcHelper.extractTagHexId(intent)
        if (tagHex != null) {
            if (viewModel.onNfcTagScanned(tagHex)) {
                updateNfcForegroundDispatch()
                return
            }
            val activeProofId = viewModel.proofReminderId.value
            val activeProof = activeProofId?.let { id ->
                viewModel.reminders.value.firstOrNull { it.id == id }
            }
            if (activeProof != null && !activeProof.isCompleted && activeProof.proofType == ProofType.NFC) {
                val expected = activeProof.nfcTagId
                if (expected == null || expected.equals(tagHex, ignoreCase = true)) {
                    nfcMismatchMessage = null
                    viewModel.completeReminder(activeProof.id, proofNote = "NFC tag verified (${tagHex.takeLast(8)})")
                } else {
                    nfcMismatchMessage = "That tag doesn't match the paired tag (${expected.takeLast(8)})."
                }
            }
            return
        }
        handleIncomingIntent(intent)
    }

    private fun closeHomeProofDialog() {
        stepTracker.stop()
        stepCount = 0
        activeStepReminderId = null
        clearCapturedPhoto(deleteFile = !savingProofPhoto)
        nfcMismatchMessage = null
        viewModel.closeProofDialog()
        updateNfcForegroundDispatch()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        // Share-to-Nudge (text/plain, supporting both String and Spanned/CharSequence extras)
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val sharedSubject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
            intent.action = null
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.removeExtra(Intent.EXTRA_SUBJECT)
            if (sharedText.isNotBlank() || !sharedSubject.isNullOrBlank()) {
                showSettings = false
                replayingOnboarding = false
                viewModel.completeOnboarding()
                closeHomeProofDialog()
                viewModel.closeDetail()
                viewModel.closeSearch()
                viewModel.selectTab(ReminderTab.TODAY)
                viewModel.prefillSharedText(sharedSubject, sharedText)
                focusQuickCaptureTick += 1
            }
            return
        }

        // Quick Settings Voice Tile / Widget Voice launch
        if (intent.getBooleanExtra(EXTRA_START_VOICE_CAPTURE, false)) {
            intent.removeExtra(EXTRA_START_VOICE_CAPTURE)
            showSettings = false
            replayingOnboarding = false
            viewModel.completeOnboarding()
            closeHomeProofDialog()
            viewModel.closeDetail()
            viewModel.closeSearch()
            viewModel.selectTab(ReminderTab.TODAY)
            pendingVoiceCaptureLaunch = true
            return
        }

        // Widget Quick Add launch
        if (intent.getBooleanExtra(EXTRA_FOCUS_QUICK_CAPTURE, false)) {
            intent.removeExtra(EXTRA_FOCUS_QUICK_CAPTURE)
            showSettings = false
            replayingOnboarding = false
            viewModel.completeOnboarding()
            closeHomeProofDialog()
            viewModel.closeDetail()
            viewModel.closeSearch()
            viewModel.selectTab(ReminderTab.TODAY)
            focusQuickCaptureTick += 1
            return
        }

        // Deep-link into a specific reminder detail sheet
        val breakdownId = intent.getStringExtra(EXTRA_OPEN_BREAKDOWN_ID)
        if (!breakdownId.isNullOrBlank()) {
            intent.removeExtra(EXTRA_OPEN_BREAKDOWN_ID)
            showSettings = false
            replayingOnboarding = false
            viewModel.completeOnboarding()
            closeHomeProofDialog()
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

        val newExactAlarmsAllowed = AlarmScheduler.canScheduleExact(this)
        val wasExactDisallowed = previousExactAlarmsAllowed == false
        exactAlarmsAllowed = newExactAlarmsAllowed
        previousExactAlarmsAllowed = newExactAlarmsAllowed
        if (wasExactDisallowed && newExactAlarmsAllowed) {
            AlarmScheduler.rescheduleAll(this)
        }

        fullScreenIntentAllowed = AlarmScheduler.canUseFullScreenIntent(this)
    }

    private fun refreshNfcStates() {
        nfcSupported = NfcHelper.isSupported(this)
        nfcEnabled = NfcHelper.isEnabled(this)
    }

    private fun isShowingOnboarding(): Boolean {
        return replayingOnboarding ||
            (!viewModel.settings.value.hasCompletedOnboarding && viewModel.reminders.value.isEmpty())
    }

    private fun shouldListenForNfc(): Boolean {
        if (showSettings || isShowingOnboarding()) return false
        if (!nfcSupported || !nfcEnabled) return false
        if (viewModel.pairingReminderId.value != null) return true
        val activeProofId = viewModel.proofReminderId.value ?: return false
        val activeProof = viewModel.reminders.value.firstOrNull { it.id == activeProofId }
        return activeProof != null && !activeProof.isCompleted && activeProof.proofType == ProofType.NFC
    }

    private fun updateNfcForegroundDispatch() {
        if (!isResumedState) return
        if (shouldListenForNfc()) {
            NfcHelper.enableForegroundDispatch(this)
        } else {
            NfcHelper.disableForegroundDispatch(this)
        }
    }

    private fun startStepTrackingForActiveReminder(
        initialCount: Int,
        requestPermissionIfMissing: Boolean = true
    ) {
        val hasActivityPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        if (hasActivityPerm) {
            stepTracker.start(preferDetector = true, initialCount = initialCount)
            if (!stepTracker.isRunning) {
                Toast.makeText(
                    this,
                    "Step sensor unavailable — use the override below if needed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else if (requestPermissionIfMissing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            stepTracker.start(preferDetector = false, initialCount = initialCount)
            if (!stepTracker.isRunning) {
                Toast.makeText(
                    this,
                    "Step sensor unavailable — use the override below if needed",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun hasAskedPermission(prefKey: String): Boolean {
        return getSharedPreferences(PREFS_PERMISSIONS, MODE_PRIVATE).getBoolean(prefKey, false)
    }

    private fun isPermanentlyDenied(permission: String, prefKey: String): Boolean {
        return hasAskedPermission(prefKey) &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
    }

    private fun markPermissionAsked(prefKey: String) {
        getSharedPreferences(PREFS_PERMISSIONS, MODE_PRIVATE)
            .edit()
            .putBoolean(prefKey, true)
            .apply()
    }

    private fun requestNotificationsPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            if (isPermanentlyDenied(permission, KEY_ASKED_NOTIFICATIONS)) {
                Toast.makeText(this, "Enable notifications in App Settings", Toast.LENGTH_LONG).show()
                openAppDetailsSettings()
            } else {
                notificationPermissionLauncher.launch(permission)
            }
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:$packageName")
            }
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall back to App Settings below.
            }
        }
        openAppDetailsSettings()
    }

    private fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:$packageName")
            }
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall back to App Settings below.
            }
        }
        openAppDetailsSettings()
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Couldn't open App Settings", Toast.LENGTH_SHORT).show()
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

    private fun launchExportBackup() {
        try {
            exportBackupLauncher.launch(DEFAULT_BACKUP_FILENAME)
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage("No file picker is available on this device")
        }
    }

    private fun launchImportBackup() {
        try {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage("No file picker is available on this device")
        }
    }

    private fun readBoundedUtf8(stream: java.io.InputStream, maxBytes: Int): String? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun requestCameraAndLaunch(reminder: Reminder) {
        pendingPhotoReminderId = reminder.id
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (hasCamera) {
            launchCameraFor(reminder)
        } else if (isPermanentlyDenied(Manifest.permission.CAMERA, KEY_ASKED_CAMERA)) {
            Toast.makeText(this, "Enable camera permission in App Settings for photo proof", Toast.LENGTH_LONG).show()
            openAppDetailsSettings()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCameraFor(reminder: Reminder) {
        val proofsDir = File(cacheDir, "proofs").apply { mkdirs() }
        val photoFile = File(proofsDir, "proof_${reminder.id}_${System.currentTimeMillis()}.jpg")
        pendingPhotoFilePath = photoFile.absolutePath
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        try {
            takePictureLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingPhotoFilePath = null
            deleteProofFile(photoFile.absolutePath)
            Toast.makeText(this, "No camera app is available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearCapturedPhoto(deleteFile: Boolean) {
        val oldPath = capturedPhotoFilePath
        capturedPhotoFilePath = null
        if (deleteFile) {
            deleteProofFile(oldPath)
        }
    }

    private fun deleteProofFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path)
            val proofsDir = File(cacheDir, "proofs").canonicalPath
            val prefix = if (proofsDir.endsWith(File.separator)) proofsDir else proofsDir + File.separator
            if (file.canonicalPath.startsWith(prefix) && file.isFile) {
                file.delete()
            }
        }
    }

    private fun pruneStaleProofFiles() {
        val proofsDir = File(cacheDir, "proofs")
        if (!proofsDir.exists() || !proofsDir.isDirectory) return
        val cutoff = System.currentTimeMillis() - STALE_PROOF_MAX_AGE_MS
        val keepPaths = setOfNotNull(pendingPhotoFilePath, capturedPhotoFilePath)
        proofsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in keepPaths && file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_BREAKDOWN_ID = "extra_open_breakdown_id"
        const val EXTRA_START_VOICE_CAPTURE = "extra_start_voice_capture"
        const val EXTRA_FOCUS_QUICK_CAPTURE = "extra_focus_quick_capture"

        private const val DEFAULT_BACKUP_FILENAME = "nudge-backup.json"
        private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024

        private const val PREFS_PERMISSIONS = "nudge_permission_prefs"
        private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
        private const val KEY_ASKED_CAMERA = "asked_camera"

        private const val KEY_PENDING_PHOTO_PATH = "state_pending_photo_path"
        private const val KEY_CAPTURED_PHOTO_PATH = "state_captured_photo_path"
        private const val KEY_PENDING_PHOTO_REMINDER_ID = "state_pending_photo_reminder_id"
        private const val KEY_STEP_COUNT = "state_step_count"
        private const val KEY_ACTIVE_STEP_REMINDER_ID = "state_active_step_reminder_id"
        private const val KEY_PROOF_REMINDER_ID = "state_proof_reminder_id"
        private const val KEY_NFC_MISMATCH_MESSAGE = "state_nfc_mismatch_message"
        private const val KEY_SHOW_SETTINGS = "state_show_settings"
        private const val KEY_REPLAYING_ONBOARDING = "state_replaying_onboarding"

        private const val STALE_PROOF_MAX_AGE_MS = 60 * 60_000L
    }
}
