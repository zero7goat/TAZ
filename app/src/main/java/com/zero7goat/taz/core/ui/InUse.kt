package com.zero7goat.taz.core.ui

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import com.zero7goat.taz.core.AppContainer
import com.zero7goat.taz.core.security.AppLockManager
import kotlinx.coroutines.delay

/*
 * Android only reports touches on an activity's own window as "the user is here". These cover the
 * rest, so auto-lock doesn't cut in while someone is drawing, typing, recording or watching.
 */

/** Counts touches as use of TAZ. For the content of full-screen dialogs, which are other windows. */
fun Modifier.countsAsUse(): Modifier = composed {
    val context = LocalContext.current
    val lock = remember(context) { AppContainer.lockManager(context.applicationContext) }
    pointerInput(lock) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                lock.onUserInteraction()
            }
        }
    }
}

/** Holds auto-lock off while [active] (recording, or playing something) and TAZ stays open. */
@Composable
fun InUseWhile(active: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(active) {
        val lock = AppContainer.lockManager(context.applicationContext)
        while (active) {
            lock.onUserInteraction()
            delay(1_000)
        }
    }
}

/**
 * For every text field in TAZ: counts typing on the on-screen keyboard (a window of another app) as
 * use of TAZ, and asks the keyboard not to learn from it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateTyping(lock: AppLockManager, content: @Composable () -> Unit) {
    val interceptor = remember(lock) {
        PlatformTextInputInterceptor { request, nextHandler ->
            nextHandler.startInputMethod(
                PlatformTextInputMethodRequest { info ->
                    val connection = request.createInputConnection(info)
                    // Asks the keyboard not to remember what is typed in TAZ. Most keyboards do as asked.
                    info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    TypingConnection(connection, lock)
                }
            )
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

private class TypingConnection(target: InputConnection, private val lock: AppLockManager) : InputConnectionWrapper(target, false) {
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        lock.onUserInteraction()
        return super.commitText(text, newCursorPosition)
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        lock.onUserInteraction()
        return super.setComposingText(text, newCursorPosition)
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        lock.onUserInteraction()
        return super.deleteSurroundingText(beforeLength, afterLength)
    }
}
