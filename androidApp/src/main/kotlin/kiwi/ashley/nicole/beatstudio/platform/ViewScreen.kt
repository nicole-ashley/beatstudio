package kiwi.ashley.nicole.beatstudio.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/** [Screen] through the Compose view's keepScreenOn flag. */
object ViewScreen : Screen {
    @Composable
    override fun KeepOn() {
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
    }
}
