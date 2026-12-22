package com.nudge.reminders.proof

import android.nfc.NfcAdapter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcHelperTest {

    @Test
    fun resolveAdapterEnabledStateMapsKnownStatesAndFallsBackSafely() {
        assertTrue(NfcHelper.resolveAdapterEnabledState(NfcAdapter.STATE_ON, fallbackEnabled = false))
        assertFalse(NfcHelper.resolveAdapterEnabledState(NfcAdapter.STATE_OFF, fallbackEnabled = true))
        assertFalse(NfcHelper.resolveAdapterEnabledState(NfcAdapter.STATE_TURNING_OFF, fallbackEnabled = true))
        assertFalse(NfcHelper.resolveAdapterEnabledState(NfcAdapter.STATE_TURNING_ON, fallbackEnabled = true))

        assertTrue(NfcHelper.resolveAdapterEnabledState(-1, fallbackEnabled = true))
        assertFalse(NfcHelper.resolveAdapterEnabledState(-1, fallbackEnabled = false))
    }
}
