package com.nudge.reminders.data

import android.content.Context
import android.os.UserManager
import com.nudge.reminders.domain.EscalationEngine
import com.nudge.reminders.model.MicroStep
import com.nudge.reminders.model.ProofType
import com.nudge.reminders.model.Reminder
import com.nudge.reminders.model.RepeatRule
import com.nudge.reminders.model.UrgencyLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lightweight, dependency-free JSON repository stored atomically in Device-Protected storage
 * so Direct Boot alarms remain available before PIN unlock.
 */
class ReminderRepository private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val deviceContext: Context = appContext.createDeviceProtectedStorageContext()
    private val storageFile: File = File(deviceContext.filesDir, "reminders.json")
    private val backupFile: File = File(deviceContext.filesDir, "reminders.json.bak")
    private val tmpFile: File = File(deviceContext.filesDir, "reminders.json.tmp")
    private val bakTmpFile: File = File(deviceContext.filesDir, "reminders.json.bak.tmp")

    private val lock = Any()
    private val ioLock = Any()
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nudge-reminder-io").apply { isDaemon = true }
    }

    @Volatile
    private var migrationChecked = false

    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders.asStateFlow()

    init {
        synchronized(lock) {
            migrateLegacyStorageLocked()
            loadFromDiskLocked()
        }
    }

    fun getAll(): List<Reminder> {
        ensureMigratedIfUnlocked()
        return _reminders.value
    }

    fun getById(id: String): Reminder? {
        ensureMigratedIfUnlocked()
        return _reminders.value.firstOrNull { it.id == id }
    }

    fun upsert(reminder: Reminder) {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val mutable = _reminders.value.toMutableList()
            val idx = mutable.indexOfFirst { it.id == reminder.id }
            val existing = if (idx >= 0) mutable[idx] else null
            val normalized = withAnchorPopulated(reminder, existing)
            if (idx >= 0) {
                mutable[idx] = normalized
            } else {
                mutable.add(normalized)
            }
            commitLocked(sortReminders(mutable))
        }
    }

    /**
     * Atomically transforms an existing reminder under the repository lock, re-sorts,
     * emits to StateFlow immediately, and queues durable background persistence.
     */
    fun update(id: String, transform: (Reminder) -> Reminder): Reminder? {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val current = _reminders.value.firstOrNull { it.id == id } ?: return null
            val transformed = transform(current).copy(id = current.id)
            val updated = withAnchorPopulated(transformed, existing = current)
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            commitLocked(list)
            return updated
        }
    }

    fun delete(id: String) {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val updated = _reminders.value.filterNot { it.id == id }
            commitLocked(updated)
        }
    }

    /**
     * Marks a reminder done (idempotent: returns null immediately if already completed).
     * If recurring, returns the newly scheduled next occurrence; otherwise returns null.
     */
    fun markCompleted(id: String, proofNote: String? = null): Reminder? {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val current = _reminders.value.firstOrNull { it.id == id } ?: return null
            if (current.isCompleted) return null

            val now = System.currentTimeMillis()
            val completed = current.copy(
                isCompleted = true,
                completedAtMillis = now,
                escalationStage = 0,
                followUpCount = 0,
                lastProofNote = proofNote
            )
            val mutable = _reminders.value.map { if (it.id == id) completed else it }.toMutableList()

            val anchored = withAnchorPopulated(current)
            val nextTrigger = EscalationEngine.nextRecurrenceMillis(
                currentTriggerMillis = current.triggerAtMillis,
                rule = current.repeatRule,
                nowMillis = now,
                anchorTime = anchored.anchorLocalTime()
            )
            val nextReminder = if (nextTrigger != null) {
                val nextDt = ZonedDateTime.ofInstant(
                    Instant.ofEpochMilli(nextTrigger),
                    ZoneId.systemDefault()
                )
                val (nextAnchorHour, nextAnchorMinute) = if (current.repeatRule == RepeatRule.HOURLY_2) {
                    nextDt.hour to nextDt.minute
                } else {
                    (anchored.anchorHour ?: nextDt.hour) to (anchored.anchorMinute ?: nextDt.minute)
                }
                current.copy(
                    id = UUID.randomUUID().toString(),
                    triggerAtMillis = nextTrigger,
                    escalationStage = 0,
                    snoozeCount = 0,
                    followUpCount = 0,
                    anchorHour = nextAnchorHour,
                    anchorMinute = nextAnchorMinute,
                    microSteps = current.microSteps.map { it.copy(done = false) },
                    isCompleted = false,
                    completedAtMillis = null,
                    lastProofNote = null,
                    createdAtMillis = now
                ).also { mutable.add(it) }
            } else {
                null
            }

            commitLocked(sortReminders(mutable))
            return nextReminder
        }
    }

    /**
     * Safely reopens a completed reminder. If the reminder was recurring and an active occurrence
     * with the same title and repeatRule already exists, clears repeatRule to RepeatRule.NONE on
     * the reopened item so it never spawns duplicate infinite recurring chains.
     */
    fun reopen(id: String): Reminder? {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val current = _reminders.value.firstOrNull { it.id == id } ?: return null
            if (!current.isCompleted) return null

            val hasActiveRecurringSibling = current.repeatRule != RepeatRule.NONE &&
                _reminders.value.any { other ->
                    other.id != current.id &&
                        !other.isCompleted &&
                        other.repeatRule == current.repeatRule &&
                        other.title.equals(current.title, ignoreCase = true)
                }

            val newTrigger = maxOf(current.triggerAtMillis, System.currentTimeMillis() + 30 * 60_000L)
            val reopened = withAnchorPopulated(
                current.copy(
                    isCompleted = false,
                    completedAtMillis = null,
                    triggerAtMillis = newTrigger,
                    repeatRule = if (hasActiveRecurringSibling) RepeatRule.NONE else current.repeatRule,
                    escalationStage = 0,
                    snoozeCount = 0,
                    followUpCount = 0,
                    lastProofNote = null
                ),
                existing = current
            )
            val list = sortReminders(_reminders.value.map { if (it.id == id) reopened else it })
            commitLocked(list)
            return reopened
        }
    }

    fun recordSnooze(id: String, snoozeMinutes: Long = 10L): Reminder? {
        ensureMigratedIfUnlocked()
        synchronized(lock) {
            val current = _reminders.value.firstOrNull { it.id == id } ?: return null
            if (current.isCompleted) return null

            // Capture wall-clock anchor BEFORE overwriting triggerAtMillis with the snoozed time.
            val anchored = withAnchorPopulated(current)
            val newSnoozeCount = current.snoozeCount + 1
            val nextStage = if (current.escalationEnabled) {
                val snoozeEscalation = when {
                    newSnoozeCount >= 3 -> EscalationEngine.STAGE_URGENT_ALERT
                    newSnoozeCount >= 2 -> EscalationEngine.STAGE_FOLLOW_UP
                    else -> EscalationEngine.STAGE_CALM
                }
                maxOf(current.escalationStage, snoozeEscalation)
            } else {
                current.escalationStage
            }

            val updated = anchored.copy(
                triggerAtMillis = System.currentTimeMillis() + snoozeMinutes.coerceAtLeast(1L) * 60_000L,
                snoozeCount = newSnoozeCount,
                escalationStage = nextStage,
                followUpCount = 0
            )
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            commitLocked(list)
            return updated
        }
    }

    fun setEscalationStage(id: String, stage: Int): Reminder? {
        return update(id) { it.copy(escalationStage = stage.coerceIn(0, 2)) }
    }

    fun updateMicroSteps(id: String, steps: List<MicroStep>): Reminder? {
        return update(id) { it.copy(microSteps = steps) }
    }

    fun pairNfcTag(id: String, tagHexId: String): Reminder? {
        return update(id) { it.copy(nfcTagId = tagHexId, proofType = ProofType.NFC) }
    }

    private fun withAnchorPopulated(reminder: Reminder, existing: Reminder? = null): Reminder {
        if (reminder.anchorHour != null && reminder.anchorMinute != null) {
            return reminder
        }
        if (existing != null &&
            existing.triggerAtMillis == reminder.triggerAtMillis &&
            existing.anchorHour != null &&
            existing.anchorMinute != null
        ) {
            return reminder.copy(
                anchorHour = existing.anchorHour,
                anchorMinute = existing.anchorMinute
            )
        }
        val dt = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(reminder.triggerAtMillis),
            ZoneId.systemDefault()
        )
        return reminder.copy(
            anchorHour = dt.hour,
            anchorMinute = dt.minute
        )
    }

    private fun sortReminders(list: List<Reminder>): List<Reminder> {
        return list.sortedWith(
            compareBy<Reminder> { it.isCompleted }
                .thenBy { if (it.isCompleted) -(it.completedAtMillis ?: 0L) else it.triggerAtMillis }
        )
    }

    private fun commitLocked(sorted: List<Reminder>) {
        _reminders.value = sorted
        val snapshot = sorted.toList()
        try {
            ioExecutor.execute {
                saveToDisk(snapshot)
            }
        } catch (_: Exception) {
            // Never crash caller if executor rejects work.
        }
    }

    private fun ensureMigratedIfUnlocked() {
        if (migrationChecked) return
        if (!isUserUnlocked()) return
        synchronized(lock) {
            if (!migrationChecked && migrateLegacyStorageLocked()) {
                loadFromDiskLocked()
            }
        }
    }

    private fun isUserUnlocked(): Boolean {
        return try {
            val um = appContext.getSystemService(UserManager::class.java)
            um?.isUserUnlocked ?: true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * One-time safe migration from legacy Credential-Encrypted filesDir to Device-Protected storage.
     * Returns true if legacy data was migrated into Device-Protected storage.
     */
    private fun migrateLegacyStorageLocked(): Boolean {
        if (migrationChecked) return false
        if (!isUserUnlocked()) return false
        migrationChecked = true
        return try {
            val legacyFile = File(appContext.filesDir, "reminders.json")
            if (!legacyFile.exists() || legacyFile.length() == 0L) return false
            if (legacyFile.canonicalPath == storageFile.canonicalPath) return false

            val deAlreadyHasData = (storageFile.exists() && storageFile.length() > 0L) ||
                (backupFile.exists() && backupFile.length() > 0L)
            if (deAlreadyHasData) return false

            val bytes = legacyFile.readBytes()
            val parsed = parseRemindersJson(bytes.toString(Charsets.UTF_8)) ?: return false
            if (parsed.isNotEmpty() || !storageFile.exists()) {
                writeAtomically(storageFile, tmpFile, bytes)
                writeAtomically(backupFile, bakTmpFile, bytes)
                legacyFile.delete()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun loadFromDiskLocked() {
        val primary = readRemindersFile(storageFile)
        if (primary != null) {
            _reminders.value = sortReminders(primary)
            return
        }

        val backup = readRemindersFile(backupFile)
        if (backup != null) {
            val sorted = sortReminders(backup)
            _reminders.value = sorted
            // Heal corrupted primary file from valid backup on the background writer.
            try {
                val snapshot = sorted.toList()
                ioExecutor.execute { saveToDisk(snapshot) }
            } catch (_: Exception) {
                // Ignore background heal failure.
            }
            return
        }

        _reminders.value = emptyList()
    }

    private fun readRemindersFile(file: File): List<Reminder>? {
        if (!file.exists()) return null
        return try {
            val raw = file.readText(Charsets.UTF_8)
            parseRemindersJson(raw)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses a JSON array of reminders with per-entry isolation.
     * Returns null when the file itself is corrupt/unparseable or all non-empty entries failed,
     * signaling loadFromDiskLocked to fall back to the backup file.
     */
    private fun parseRemindersJson(raw: String): List<Reminder>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val array = JSONArray(trimmed)
            val loaded = mutableListOf<Reminder>()
            for (i in 0 until array.length()) {
                try {
                    loaded.add(fromJson(array.getJSONObject(i)))
                } catch (_: Exception) {
                    // Isolate corrupt entry so valid reminders are preserved.
                }
            }
            if (array.length() > 0 && loaded.isEmpty()) {
                null
            } else {
                loaded
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveToDisk(list: List<Reminder>) {
        try {
            val array = JSONArray()
            list.forEach { array.put(toJson(it)) }
            val bytes = array.toString().toByteArray(Charsets.UTF_8)
            // Atomically update primary while backup still holds the previous good copy,
            // then atomically update backup to match the new committed copy.
            writeAtomically(storageFile, tmpFile, bytes)
            writeAtomically(backupFile, bakTmpFile, bytes)
        } catch (_: IOException) {
            // Disk full or transient I/O error: keep in-memory state intact without crashing.
        } catch (_: Exception) {
            // Never crash background persistence thread.
        }
    }

    @Throws(IOException::class)
    private fun writeAtomically(target: File, temp: File, bytes: ByteArray) {
        synchronized(ioLock) {
            target.parentFile?.mkdirs()
            FileOutputStream(temp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            if (!temp.renameTo(target)) {
                try {
                    Files.move(
                        temp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (e: Exception) {
                    temp.delete()
                    throw IOException("Failed to atomically replace ${target.name}", e)
                }
            }
        }
    }

    private fun toJson(r: Reminder): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("title", r.title)
        put("triggerAtMillis", r.triggerAtMillis)
        put("urgency", r.urgency.name)
        put("proofType", r.proofType.name)
        put("requiredSteps", r.requiredSteps)
        if (r.nfcTagId != null) put("nfcTagId", r.nfcTagId) else put("nfcTagId", JSONObject.NULL)
        put("repeatRule", r.repeatRule.name)
        put("escalationEnabled", r.escalationEnabled)
        put("escalationStage", r.escalationStage)
        put("snoozeCount", r.snoozeCount)
        put("isCompleted", r.isCompleted)
        if (r.completedAtMillis != null) put("completedAtMillis", r.completedAtMillis) else put("completedAtMillis", JSONObject.NULL)
        if (r.lastProofNote != null) put("lastProofNote", r.lastProofNote) else put("lastProofNote", JSONObject.NULL)
        put("createdAtMillis", r.createdAtMillis)
        if (r.anchorHour != null) put("anchorHour", r.anchorHour) else put("anchorHour", JSONObject.NULL)
        if (r.anchorMinute != null) put("anchorMinute", r.anchorMinute) else put("anchorMinute", JSONObject.NULL)
        put("followUpCount", r.followUpCount)
        val stepsArray = JSONArray()
        r.microSteps.forEach { step ->
            stepsArray.put(
                JSONObject().apply {
                    put("id", step.id)
                    put("text", step.text)
                    put("done", step.done)
                }
            )
        }
        put("microSteps", stepsArray)
    }

    private fun fromJson(o: JSONObject): Reminder {
        val stepsArray = o.optJSONArray("microSteps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArray.length()) {
                try {
                    val s = stepsArray.getJSONObject(i)
                    add(
                        MicroStep(
                            id = s.getString("id"),
                            text = s.getString("text"),
                            done = s.optBoolean("done", false)
                        )
                    )
                } catch (_: Exception) {
                    // Skip malformed micro-step without discarding the reminder.
                }
            }
        }
        val triggerAtMillis = o.getLong("triggerAtMillis")
        val rawAnchorHour = if (o.isNull("anchorHour")) null else o.optInt("anchorHour", -1).takeIf { it in 0..23 }
        val rawAnchorMinute = if (o.isNull("anchorMinute")) null else o.optInt("anchorMinute", -1).takeIf { it in 0..59 }
        val (anchorHour, anchorMinute) = if (rawAnchorHour != null && rawAnchorMinute != null) {
            rawAnchorHour to rawAnchorMinute
        } else {
            val dt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(triggerAtMillis), ZoneId.systemDefault())
            dt.hour to dt.minute
        }
        return Reminder(
            id = o.getString("id"),
            title = o.getString("title"),
            triggerAtMillis = triggerAtMillis,
            urgency = enumValueOrDefault(o.optString("urgency"), UrgencyLevel.CALM),
            proofType = enumValueOrDefault(o.optString("proofType"), ProofType.NONE),
            requiredSteps = o.optInt("requiredSteps", 15).coerceIn(5, 500),
            nfcTagId = if (o.isNull("nfcTagId")) null else o.optString("nfcTagId").takeIf { it.isNotBlank() },
            repeatRule = enumValueOrDefault(o.optString("repeatRule"), RepeatRule.NONE),
            escalationEnabled = o.optBoolean("escalationEnabled", true),
            escalationStage = o.optInt("escalationStage", 0).coerceIn(0, 2),
            snoozeCount = o.optInt("snoozeCount", 0).coerceAtLeast(0),
            microSteps = steps,
            isCompleted = o.optBoolean("isCompleted", false),
            completedAtMillis = if (o.isNull("completedAtMillis")) null else o.optLong("completedAtMillis"),
            lastProofNote = if (o.isNull("lastProofNote")) null else o.optString("lastProofNote").takeIf { it.isNotBlank() },
            createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
            anchorHour = anchorHour,
            anchorMinute = anchorMinute,
            followUpCount = o.optInt("followUpCount", 0).coerceAtLeast(0)
        )
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(name: String, default: T): T {
        return try {
            enumValueOf<T>(name)
        } catch (_: Exception) {
            default
        }
    }

    companion object {
        @Volatile
        private var instance: ReminderRepository? = null

        fun getInstance(context: Context): ReminderRepository {
            return instance ?: synchronized(this) {
                instance ?: ReminderRepository(context).also { instance = it }
            }
        }
    }
}
