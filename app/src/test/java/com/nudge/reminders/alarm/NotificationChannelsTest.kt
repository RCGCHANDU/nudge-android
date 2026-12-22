package com.nudge.reminders.alarm

import com.nudge.reminders.domain.EscalationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NotificationChannelsTest {

    @Test
    fun urgentChannelIdsAreBumpedFromLegacyV2Channels() {
        assertEquals("nudge_urgent_v3", NotificationChannels.CHANNEL_URGENT)
        assertEquals("nudge_urgent_fallback_v2", NotificationChannels.CHANNEL_URGENT_FALLBACK)
        assertNotEquals("nudge_urgent_v2", NotificationChannels.CHANNEL_URGENT)
        assertNotEquals("nudge_urgent_fallback", NotificationChannels.CHANNEL_URGENT_FALLBACK)
    }

    @Test
    fun selectChannelIdUsesAudibleFallbackWhenUnlockedAndInteractive() {
        val channel = NotificationChannels.selectChannelId(
            suppressForQuietHours = false,
            useFullScreen = true,
            canUseFullScreenIntent = true,
            isDeviceUnlockedAndInteractive = true,
            escalationStage = EscalationEngine.STAGE_URGENT_ALERT
        )
        assertEquals(NotificationChannels.CHANNEL_URGENT_FALLBACK, channel)
    }

    @Test
    fun selectChannelIdUsesSilentUrgentChannelWhenLockedOrScreenOffAndFsiAllowed() {
        val channel = NotificationChannels.selectChannelId(
            suppressForQuietHours = false,
            useFullScreen = true,
            canUseFullScreenIntent = true,
            isDeviceUnlockedAndInteractive = false,
            escalationStage = EscalationEngine.STAGE_URGENT_ALERT
        )
        assertEquals(NotificationChannels.CHANNEL_URGENT, channel)
    }

    @Test
    fun selectChannelIdUsesAudibleFallbackWhenFsiPermissionDeniedRegardlessOfLockState() {
        val lockedChannel = NotificationChannels.selectChannelId(
            suppressForQuietHours = false,
            useFullScreen = true,
            canUseFullScreenIntent = false,
            isDeviceUnlockedAndInteractive = false,
            escalationStage = EscalationEngine.STAGE_URGENT_ALERT
        )
        val unlockedChannel = NotificationChannels.selectChannelId(
            suppressForQuietHours = false,
            useFullScreen = true,
            canUseFullScreenIntent = false,
            isDeviceUnlockedAndInteractive = true,
            escalationStage = EscalationEngine.STAGE_URGENT_ALERT
        )
        assertEquals(NotificationChannels.CHANNEL_URGENT_FALLBACK, lockedChannel)
        assertEquals(NotificationChannels.CHANNEL_URGENT_FALLBACK, unlockedChannel)
    }

    @Test
    fun selectChannelIdHandlesQuietHoursFollowUpAndCalmStages() {
        assertEquals(
            NotificationChannels.CHANNEL_CALM,
            NotificationChannels.selectChannelId(
                suppressForQuietHours = true,
                useFullScreen = false,
                canUseFullScreenIntent = true,
                isDeviceUnlockedAndInteractive = true,
                escalationStage = EscalationEngine.STAGE_FOLLOW_UP
            )
        )
        assertEquals(
            NotificationChannels.CHANNEL_FOLLOWUP,
            NotificationChannels.selectChannelId(
                suppressForQuietHours = false,
                useFullScreen = false,
                canUseFullScreenIntent = true,
                isDeviceUnlockedAndInteractive = true,
                escalationStage = EscalationEngine.STAGE_FOLLOW_UP
            )
        )
        assertEquals(
            NotificationChannels.CHANNEL_CALM,
            NotificationChannels.selectChannelId(
                suppressForQuietHours = false,
                useFullScreen = false,
                canUseFullScreenIntent = true,
                isDeviceUnlockedAndInteractive = false,
                escalationStage = EscalationEngine.STAGE_CALM
            )
        )
    }
}
