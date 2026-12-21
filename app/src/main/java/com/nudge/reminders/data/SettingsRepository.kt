package com.nudge.reminders.data

import android.content.Context
import com.nudge.reminders.model.AlarmSoundMode
import com.nudge.reminders.model.NudgeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lightweight, dependency-free JSON settings repository stored atomically in Device-Protected
 * storage so Quiet Hours, sound mode, and follow-up preferences remain available in Direct Boot.
 */
class SettingsRepository private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val deviceContext: Context = appContext.createDeviceProtectedStorageContext()
    private val storageFile: File = File(deviceContext.filesDir, "nudge_settings.json")
    private val backupFile: File = File(deviceContext.filesDir, "nudge_settings.json.bak")
    private val tmpFile: File = File(deviceContext.filesDir, "nudge_settings.json.tmp")
    private val bakTmpFile: File = File(deviceContext.filesDir, "nudge_settings.json.bak.tmp")

    private val lock = Any()
    private val ioLock = Any()
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nudge-settings-io").apply { isDaemon = true }
    }

    private val _settings = MutableStateFlow(NudgeSettings())
    val settings: StateFlow<NudgeSettings> = _settings.asStateFlow()

    init {
        synchronized(lock) {
            loadFromDiskLocked()
        }
    }

    fun current(): NudgeSettings = _settings.value

    fun update(transform: (NudgeSettings) -> NudgeSettings): NudgeSettings {
        synchronized(lock) {
            val updated = sanitize(transform(_settings.value))
            _settings.value = updated
            try {
                ioExecutor.execute { saveToDisk(updated) }
            } catch (_: Exception) {
                // Never crash caller if executor rejects work.
            }
            return updated
        }
    }

    private fun sanitize(s: NudgeSettings): NudgeSettings = s.copy(
        quietStartHour = s.quietStartHour.coerceIn(0, 23),
        quietStartMinute = s.quietStartMinute.coerceIn(0, 59),
        quietEndHour = s.quietEndHour.coerceIn(0, 23),
        quietEndMinute = s.quietEndMinute.coerceIn(0, 59),
        defaultSnoozeMinutes = s.defaultSnoozeMinutes.coerceIn(5, 120),
        calmFollowUpMinutes = s.calmFollowUpMinutes.coerceIn(5, 120)
    )

    private fun loadFromDiskLocked() {
        val primary = readSettingsFile(storageFile)
        if (primary != null) {
            _settings.value = primary
            return
        }

        val backup = readSettingsFile(backupFile)
        if (backup != null) {
            _settings.value = backup
            try {
                ioExecutor.execute { saveToDisk(backup) }
            } catch (_: Exception) {
                // Ignore background heal failure.
            }
            return
        }

        _settings.value = NudgeSettings()
    }

    private fun readSettingsFile(file: File): NudgeSettings? {
        if (!file.exists()) return null
        return try {
            val raw = file.readText(Charsets.UTF_8)
            parseSettingsJson(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSettingsJson(raw: String): NudgeSettings? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val o = JSONObject(trimmed)
            val defaults = NudgeSettings()
            val modeName = o.optString("alarmSoundMode", defaults.alarmSoundMode.name)
            val mode = try {
                enumValueOf<AlarmSoundMode>(modeName)
            } catch (_: Exception) {
                defaults.alarmSoundMode
            }
            sanitize(
                NudgeSettings(
                    quietHoursEnabled = o.optBoolean("quietHoursEnabled", defaults.quietHoursEnabled),
                    quietStartHour = o.optInt("quietStartHour", defaults.quietStartHour),
                    quietStartMinute = o.optInt("quietStartMinute", defaults.quietStartMinute),
                    quietEndHour = o.optInt("quietEndHour", defaults.quietEndHour),
                    quietEndMinute = o.optInt("quietEndMinute", defaults.quietEndMinute),
                    defaultSnoozeMinutes = o.optInt("defaultSnoozeMinutes", defaults.defaultSnoozeMinutes),
                    calmFollowUpMinutes = o.optInt("calmFollowUpMinutes", defaults.calmFollowUpMinutes),
                    alarmSoundMode = mode,
                    hasCompletedOnboarding = o.optBoolean(
                        "hasCompletedOnboarding",
                        defaults.hasCompletedOnboarding
                    )
                )
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun toJson(s: NudgeSettings): JSONObject = JSONObject().apply {
        put("quietHoursEnabled", s.quietHoursEnabled)
        put("quietStartHour", s.quietStartHour)
        put("quietStartMinute", s.quietStartMinute)
        put("quietEndHour", s.quietEndHour)
        put("quietEndMinute", s.quietEndMinute)
        put("defaultSnoozeMinutes", s.defaultSnoozeMinutes)
        put("calmFollowUpMinutes", s.calmFollowUpMinutes)
        put("alarmSoundMode", s.alarmSoundMode.name)
        put("hasCompletedOnboarding", s.hasCompletedOnboarding)
    }

    private fun saveToDisk(settings: NudgeSettings) {
        try {
            val bytes = toJson(settings).toString().toByteArray(Charsets.UTF_8)
            writeAtomically(storageFile, tmpFile, bytes)
            writeAtomically(backupFile, bakTmpFile, bytes)
        } catch (_: IOException) {
            // Keep in-memory state intact on transient I/O errors.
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

    companion object {
        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context).also { instance = it }
            }
        }
    }
}
