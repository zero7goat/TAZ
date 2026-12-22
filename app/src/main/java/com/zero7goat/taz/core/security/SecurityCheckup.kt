package com.zero7goat.taz.core.security

import com.zero7goat.taz.core.settings.AppSettings
import com.zero7goat.taz.core.settings.AutoBackupFrequency
import com.zero7goat.taz.core.settings.AutoLockTimeout
import com.zero7goat.taz.core.settings.FeatureSettings

/** One line of the security check-up. [good] false means it is worth a look. */
data class CheckupItem(val topic: Topic, val good: Boolean, val title: String, val detail: String) {
    /** Which setting the line leads to. */
    enum class Topic { APP_LOCK, AUTO_LOCK, HIDE, BACKUP, WIDGETS }
}

/** Looks over the settings that protect the vault. Pure, so it can be tested. */
object SecurityCheckup {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val BACKUP_MAX_DAYS = 30

    fun items(lockOn: Boolean, settings: AppSettings, features: FeatureSettings, now: Long): List<CheckupItem> = buildList {
        add(
            if (lockOn) CheckupItem(CheckupItem.Topic.APP_LOCK, true, "App lock is on", "TAZ asks for your passcode.")
            else CheckupItem(CheckupItem.Topic.APP_LOCK, false, "App lock is off", "Anyone holding your unlocked phone can open TAZ.")
        )
        if (lockOn) {
            val slow = settings.autoLockTimeout == AutoLockTimeout.NEVER || settings.autoLockTimeout == AutoLockTimeout.MINUTES_15
            add(
                if (slow) CheckupItem(CheckupItem.Topic.AUTO_LOCK, false, "TAZ stays open for long", "Lock sooner after you leave the app.")
                else CheckupItem(CheckupItem.Topic.AUTO_LOCK, true, "TAZ locks itself soon", "It locks a short time after you leave.")
            )
        }
        add(
            if (settings.hideInRecents) CheckupItem(CheckupItem.Topic.HIDE, true, "Hidden in the app switcher", "Screenshots are blocked too.")
            else CheckupItem(CheckupItem.Topic.HIDE, false, "Visible in the app switcher", "What was open can be seen there.")
        )
        val lastBackup = maxOf(features.lastManualBackupAt, features.autoBackupLastAt)
        val days = ((now - lastBackup) / DAY_MS).toInt()
        val failing = features.autoBackupFrequency != AutoBackupFrequency.OFF && features.autoBackupLastError.isNotEmpty()
        add(
            when {
                failing -> CheckupItem(CheckupItem.Topic.BACKUP, false, "The last automatic backup failed", features.autoBackupLastError)
                lastBackup <= 0L -> CheckupItem(CheckupItem.Topic.BACKUP, false, "No recent backup", "If this phone is lost or breaks, everything in TAZ is gone.")
                days > BACKUP_MAX_DAYS -> CheckupItem(CheckupItem.Topic.BACKUP, false, "The last backup is $days days old", "Make a new one, so nothing recent is lost.")
                else -> CheckupItem(CheckupItem.Topic.BACKUP, true, "Backed up", if (days <= 0) "Today." else if (days == 1) "Yesterday." else "$days days ago.")
            }
        )
        val widgets = features.widgetNotes.size
        if (widgets > 0) add(
            CheckupItem(
                CheckupItem.Topic.WIDGETS, true,
                if (widgets == 1) "One note is on your home screen" else "$widgets notes are on your home screen",
                "What it shows can be read without unlocking TAZ. Remove the widget to hide it."
            )
        )
    }
}
