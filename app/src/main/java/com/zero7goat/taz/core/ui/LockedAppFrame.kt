package com.zero7goat.taz.core.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.settings.AppSettings
import com.zero7goat.taz.core.settings.FeaturePrefs
import com.zero7goat.taz.core.settings.FeatureSettings
import com.zero7goat.taz.ui.theme.TAZTheme

/** The theme and app lock for TAZ's small stand-alone screens: [content] only exists once unlocked. */
@Composable
fun LockedAppFrame(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val settings by produceState<AppSettings?>(null) { AppContainer.settings(context).settings.collect { value = it } }
    val features by produceState<FeatureSettings?>(null) { FeaturePrefs(context).settings.collect { value = it } }
    val loaded = settings ?: return
    val look = features ?: return
    TAZTheme(themeMode = loaded.themeMode, fontFamily = AppFonts.familyFor(loaded.fontKey), dynamicColor = look.dynamicColor, accent = look.accent) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            AppLockGate(lock = AppContainer.lockManager(context), biometricEnabled = loaded.biometricEnabled, onLocked = {}, content = content)
        }
    }
}
