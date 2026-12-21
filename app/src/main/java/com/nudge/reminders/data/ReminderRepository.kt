package com.nudge.reminders.data

import android.content.Context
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

/**
 * Lightweight, dependency-free JSON repository stored atomically in app-private filesDir.
 */
class ReminderRepository private constructor(context: Context) {

    private val storageFile = File(context.applicationContext.filesDir, "reminders.json")
    private val lock = Any()
    private val _reminders = MutableStateFlow<List<Reminder>>(emptyList())
    val reminders: StateFlow<List<Reminder>> = _reminders.asStateFlow()

    init {
        loadFromDisk()
    }

    fun getAll(): List<Reminder> = _reminders.value

    fun getById(id: String): Reminder? = _reminders.value.firstOrNull { it.id == id }

    fun upsert(reminder: Reminder) {
        synchronized(lock) {
            val mutable = _reminders.value.toMutableList()
            val idx = mutable.indexOfFirst { it.id == reminder.id }
            if (idx >= 0) {
                mutable[idx] = reminder
            } else {
                mutable.add(reminder)
            }
            val sorted = sortReminders(mutable)
            saveToDisk(sorted)
            _reminders.value = sorted
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val updated = _reminders.value.filterNot { it.id == id }
            saveToDisk(updated)
            _reminders.value = updated
        }
    }

    /**
     * Marks a reminder done. If recurring, returns the newly scheduled next occurrence;
     * otherwise returns null.
     */
    fun markCompleted(id: String, proofNote: String? = null): Reminder? {
        synchronized(lock) {
            val current = getById(id) ?: return null
            val now = System.currentTimeMillis()
            val completed = current.copy(
                isCompleted = true,
                completedAtMillis = now,
                escalationStage = 0,
                lastProofNote = proofNote
            )
            val mutable = _reminders.value.map { if (it.id == id) completed else it }.toMutableList()

            val nextTrigger = EscalationEngine.nextRecurrenceMillis(
                currentTriggerMillis = current.triggerAtMillis,
                rule = current.repeatRule,
                nowMillis = now
            )
            val nextReminder = if (nextTrigger != null) {
                current.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    triggerAtMillis = nextTrigger,
                    escalationStage = 0,
                    snoozeCount = 0,
                    microSteps = current.microSteps.map { it.copy(done = false) },
                    isCompleted = false,
                    completedAtMillis = null,
                    lastProofNote = null,
                    createdAtMillis = now
                ).also { mutable.add(it) }
            } else {
                null
            }

            val sorted = sortReminders(mutable)
            saveToDisk(sorted)
            _reminders.value = sorted
            return nextReminder
        }
    }

    fun recordSnooze(id: String, snoozeMinutes: Long = 10L): Reminder? {
        synchronized(lock) {
            val current = getById(id) ?: return null
            val updated = current.copy(
                triggerAtMillis = System.currentTimeMillis() + snoozeMinutes * 60_000L,
                snoozeCount = current.snoozeCount + 1,
                escalationStage = maxOf(current.escalationStage, if (current.snoozeCount >= 1) 1 else 0)
            )
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            saveToDisk(list)
            _reminders.value = list
            return updated
        }
    }

    fun setEscalationStage(id: String, stage: Int): Reminder? {
        synchronized(lock) {
            val current = getById(id) ?: return null
            val updated = current.copy(escalationStage = stage.coerceIn(0, 2))
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            saveToDisk(list)
            _reminders.value = list
            return updated
        }
    }

    fun updateMicroSteps(id: String, steps: List<MicroStep>): Reminder? {
        synchronized(lock) {
            val current = getById(id) ?: return null
            val updated = current.copy(microSteps = steps)
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            saveToDisk(list)
            _reminders.value = list
            return updated
        }
    }

    fun pairNfcTag(id: String, tagHexId: String): Reminder? {
        synchronized(lock) {
            val current = getById(id) ?: return null
            val updated = current.copy(nfcTagId = tagHexId, proofType = ProofType.NFC)
            val list = sortReminders(_reminders.value.map { if (it.id == id) updated else it })
            saveToDisk(list)
            _reminders.value = list
            return updated
        }
    }

    private fun sortReminders(list: List<Reminder>): List<Reminder> {
        return list.sortedWith(
            compareBy<Reminder> { it.isCompleted }
                .thenBy { if (it.isCompleted) -(it.completedAtMillis ?: 0L) else it.triggerAtMillis }
        )
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) {
                _reminders.value = emptyList()
                return
            }
            try {
                val raw = storageFile.readText(Charsets.UTF_8)
                val array = JSONArray(raw)
                val loaded = buildList {
                    for (i in 0 until array.length()) {
                        add(fromJson(array.getJSONObject(i)))
                    }
                }
                _reminders.value = sortReminders(loaded)
            } catch (_: Exception) {
                _reminders.value = emptyList()
            }
        }
    }

    private fun saveToDisk(list: List<Reminder>) {
        val array = JSONArray()
        list.forEach { array.put(toJson(it)) }
        val tmpFile = File(storageFile.parentFile, "reminders.json.tmp")
        tmpFile.writeText(array.toString(), Charsets.UTF_8)
        if (!tmpFile.renameTo(storageFile)) {
            storageFile.writeText(array.toString(), Charsets.UTF_8)
            tmpFile.delete()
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
                val s = stepsArray.getJSONObject(i)
                add(
                    MicroStep(
                        id = s.getString("id"),
                        text = s.getString("text"),
                        done = s.optBoolean("done", false)
                    )
                )
            }
        }
        return Reminder(
            id = o.getString("id"),
            title = o.getString("title"),
            triggerAtMillis = o.getLong("triggerAtMillis"),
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
            createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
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
