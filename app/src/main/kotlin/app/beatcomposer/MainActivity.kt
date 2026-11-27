package app.beatcomposer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import app.beatcomposer.player.PlayerViewModel
import app.beatcomposer.ui.BeatComposerTheme
import app.beatcomposer.ui.LoadScreen
import app.beatcomposer.ui.Palette
import app.beatcomposer.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BeatComposerTheme {
                Surface(Modifier.fillMaxSize(), color = Palette.background) {
                    Box(Modifier.safeDrawingPadding()) {
                        val vm: PlayerViewModel = viewModel()
                        var playing by rememberSaveable { mutableStateOf(false) }
                        if (playing && vm.playfield != null) {
                            PlayerScreen(vm, onBack = {
                                vm.stopPlayer()
                                playing = false
                            })
                        } else {
                            LoadScreen(vm, onStart = {
                                vm.startPlayer()
                                playing = true
                            })
                        }
                    }
                }
            }
        }
    }
}
