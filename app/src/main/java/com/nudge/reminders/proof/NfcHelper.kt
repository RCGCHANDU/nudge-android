package com.nudge.reminders.proof

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import java.util.Locale

object NfcHelper {

    fun isSupported(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context) != null

    fun isEnabled(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context)?.isEnabled == true

    /**
     * Maps [NfcAdapter.EXTRA_ADAPTER_STATE] values from [NfcAdapter.ACTION_ADAPTER_STATE_CHANGED]
     * to a live boolean enabled state, falling back to [fallbackEnabled] for unrecognized values.
     */
    fun resolveAdapterEnabledState(adapterState: Int, fallbackEnabled: Boolean): Boolean = when (adapterState) {
        NfcAdapter.STATE_ON -> true
        NfcAdapter.STATE_OFF,
        NfcAdapter.STATE_TURNING_OFF,
        NfcAdapter.STATE_TURNING_ON -> false
        else -> fallbackEnabled
    }

    fun enableForegroundDispatch(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        if (!adapter.isEnabled) return
        val intent = Intent(activity, activity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val pendingIntent = PendingIntent.getActivity(activity, 0, intent, flags)
        try {
            adapter.enableForegroundDispatch(activity, pendingIntent, null, null)
        } catch (_: Exception) {
            // Activity may not be in resumed foreground state yet.
        }
    }

    fun disableForegroundDispatch(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        try {
            adapter.disableForegroundDispatch(activity)
        } catch (_: Exception) {
            // Ignore if dispatch was not enabled.
        }
    }

    fun extractTagHexId(intent: Intent?): String? {
        if (intent == null) return null
        val action = intent.action
        if (action != NfcAdapter.ACTION_TAG_DISCOVERED &&
            action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            action != NfcAdapter.ACTION_NDEF_DISCOVERED
        ) {
            return null
        }
        val tag: Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        val idBytes = tag?.id ?: return null
        if (idBytes.isEmpty()) return null
        return idBytes.joinToString(":") { "%02X".format(Locale.US, it) }
    }
}
