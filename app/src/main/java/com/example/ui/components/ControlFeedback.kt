package com.example.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** Platform haptics respect the device's touch feedback preference, including silent fallback. */
internal class ControlFeedback(private val view: View) {
    fun tap() {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun tick(frequent: Boolean = false) {
        val effect = when {
            Build.VERSION.SDK_INT < 34 -> HapticFeedbackConstants.CLOCK_TICK
            frequent -> HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
            else -> HapticFeedbackConstants.SEGMENT_TICK
        }
        view.performHapticFeedback(effect)
    }

    fun stop() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

@Composable
internal fun rememberControlFeedback(): ControlFeedback {
    val view = LocalView.current
    return remember(view) { ControlFeedback(view) }
}
