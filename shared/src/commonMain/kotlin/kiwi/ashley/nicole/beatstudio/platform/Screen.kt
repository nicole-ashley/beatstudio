package kiwi.ashley.nicole.beatstudio.platform

import androidx.compose.runtime.Composable

/** The device's screen. */
interface Screen {
    /** Keeps the screen from turning off while this is in the composition. */
    @Composable
    fun KeepOn()
}
