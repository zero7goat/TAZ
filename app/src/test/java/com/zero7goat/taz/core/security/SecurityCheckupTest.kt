package com.zero7goat.taz.core.security

import com.zero7goat.taz.core.settings.AppSettings
import com.zero7goat.taz.core.settings.AutoBackupFrequency
import com.zero7goat.taz.core.settings.AutoLockTimeout
import com.zero7goat.taz.core.settings.FeatureSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityCheckupTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun good(topic: CheckupItem.Topic, lockOn: Boolean = true, settings: AppSettings = AppSettings(), features: FeatureSettings = FeatureSettings()) =
        SecurityCheckup.items(lockOn, settings, features, now).single { it.topic == topic }.good

    @Test
    fun aMissingAppLockIsPointedOutAndHidesAutoLock() {
        val items = SecurityCheckup.items(false, AppSettings(), FeatureSettings(), now)
        assertFalse(items.first { it.topic == CheckupItem.Topic.APP_LOCK }.good)
        assertTrue(items.none { it.topic == CheckupItem.Topic.AUTO_LOCK })
    }

    @Test
    fun longAutoLockIsPointedOut() {
        assertFalse(good(CheckupItem.Topic.AUTO_LOCK, settings = AppSettings(autoLockTimeout = AutoLockTimeout.NEVER)))
        assertTrue(good(CheckupItem.Topic.AUTO_LOCK, settings = AppSettings(autoLockTimeout = AutoLockTimeout.MINUTE_1)))
    }

    @Test
    fun backupsAreGoodWhileRecentAndWorking() {
        assertFalse(good(CheckupItem.Topic.BACKUP))
        assertTrue(good(CheckupItem.Topic.BACKUP, features = FeatureSettings(lastManualBackupAt = now - 5 * day)))
        assertFalse(good(CheckupItem.Topic.BACKUP, features = FeatureSettings(lastManualBackupAt = now - 40 * day)))
        assertTrue(good(CheckupItem.Topic.BACKUP, features = FeatureSettings(lastManualBackupAt = now - 40 * day, autoBackupLastAt = now - day)))
        val failing = FeatureSettings(autoBackupFrequency = AutoBackupFrequency.DAILY, autoBackupLastAt = now - day, autoBackupLastError = "No space")
        assertFalse(good(CheckupItem.Topic.BACKUP, features = failing))
    }

    @Test
    fun noteWidgetsAreMentionedOnlyWhenThereAreSome() {
        assertTrue(SecurityCheckup.items(true, AppSettings(), FeatureSettings(), now).none { it.topic == CheckupItem.Topic.WIDGETS })
        assertTrue(good(CheckupItem.Topic.WIDGETS, features = FeatureSettings(widgetNotes = mapOf(4 to "n1"))))
    }

    @Test
    fun historyKeepsTheNewestAndSkipsWhatItCannotRead() {
        var stored = ""
        for (i in 1..100L) stored = UnlockHistory.append(stored, UnlockEvent(UnlockEvent.Kind.PASSCODE, i))
        val events = UnlockHistory.parse(stored)
        assertEquals(UnlockHistory.MAX_EVENTS, events.size)
        assertEquals(100L, events.last().at)
        assertEquals(listOf(UnlockEvent(UnlockEvent.Kind.WRONG, 7)), UnlockHistory.parse("W7,X9,P,Pabc,"))
    }
}
