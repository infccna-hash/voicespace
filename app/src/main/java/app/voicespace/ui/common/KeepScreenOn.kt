package app.voicespace.ui.common

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * Keeps the screen on while [enabled]: recording (Android cuts the mic off once the screen goes
 * dark, so the rest would be silent), previewing, posting, and watching posts full screen, like a
 * video app. Several screens can ask at once; the screen may sleep again when none does.
 */
@Composable
fun KeepScreenOn(enabled: Boolean = true) {
    if (!enabled) return
    val view = LocalView.current
    DisposableEffect(view) {
        ScreenOn.acquire(view)
        onDispose { ScreenOn.release(view) }
    }
}

private object ScreenOn {
    private var holders = 0
    fun acquire(view: View) { holders++; view.keepScreenOn = true }
    fun release(view: View) {
        holders = (holders - 1).coerceAtLeast(0)
        if (holders == 0) view.keepScreenOn = false
    }
}
