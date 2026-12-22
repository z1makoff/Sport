package com.z1makoff.sport.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Light tick for steppers. */
fun View.hapticTick() {
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

/** Firmer tap when something was recorded. */
fun View.hapticConfirm() {
    performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
    )
}

/** Shows «… Отменить» after a delete; lives above navigation, so it survives leaving the screen. */
class UndoController(private val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(message: String, restore: suspend () -> Unit) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(message, actionLabel = "Отменить", duration = SnackbarDuration.Long)
            // The parent (a workout or a gym day) may be gone by now; then there is nothing to restore into.
            if (result == SnackbarResult.ActionPerformed) runCatching { restore() }
        }
    }
}

val LocalUndo = staticCompositionLocalOf<UndoController> { error("UndoHost is missing") }

@Composable
fun UndoHost(content: @Composable () -> Unit) {
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undo = remember(host, scope) { UndoController(host, scope) }
    CompositionLocalProvider(LocalUndo provides undo) {
        Box(Modifier.fillMaxSize()) {
            content()
            // High enough to clear the bottom tabs and the rest timer.
            SnackbarHost(
                host,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
            ) { data ->
                Snackbar(
                    data,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
