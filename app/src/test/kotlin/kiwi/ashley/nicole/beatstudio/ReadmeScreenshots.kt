package kiwi.ashley.nicole.beatstudio

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kiwi.ashley.nicole.beatstudio.core.audio.WaveformBuilder
import kiwi.ashley.nicole.beatstudio.player.PlayMode
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.ui.AppSurface
import kiwi.ashley.nicole.beatstudio.ui.BeatstudioTheme
import kiwi.ashley.nicole.beatstudio.ui.PlayerScreen
import kiwi.ashley.nicole.beatstudio.ui.TempoScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The README's screenshots, drawn from a made-up chart (demo.chart) and a synthetic waveform.
 * Only written when recording: ./gradlew :app:recordRoborazziDebug
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
class ReadmeScreenshots {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun editor() = shoot("editor") { vm ->
        vm.selectMode(PlayMode.Edit)
        vm.zoomBy(2.0)
        vm.seekTo(SHOT_SECONDS)
        PlayerScreen(vm, onBack = {}, onExport = {}, onOpenProject = {}, onOpenSettings = {})
    }

    @Test
    fun tempo() = shoot("tempo") { vm ->
        vm.enterTempoPage()
        TempoScreen(vm, fromSettings = true, onDone = {}, onBack = {}, onCalibrate = {})
    }

    @Test
    fun test() = shoot("test") { vm ->
        vm.selectMode(PlayMode.Test)
        vm.seekTo(SHOT_SECONDS)
        PlayerScreen(vm, onBack = {}, onExport = {}, onOpenProject = {}, onOpenSettings = {})
    }

    private fun shoot(name: String, content: @androidx.compose.runtime.Composable (PlayerViewModel) -> Unit) {
        val vm = demoSong()
        // The editor draws every frame, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.setContent { BeatstudioTheme(vm.songColours) { AppSurface { content(vm) } } }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("../docs/screenshots/$name.png")
    }

    /** The demo chart in the editor, with a waveform but no music to play. */
    private fun demoSong(): PlayerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val file = File(app.cacheDir, "demo.chart")
        file.writeBytes(javaClass.getResourceAsStream("/demo.chart")!!.readBytes())
        val vm = PlayerViewModel(app)
        vm.openChart(Uri.fromFile(file))
        val deadline = System.currentTimeMillis() + 10_000
        while (vm.loaded == null) {
            check(System.currentTimeMillis() < deadline) { "demo.chart did not load: ${vm.error}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        vm.skipAudio()
        vm.waveform = demoWaveform()
        vm.startPlayer()
        return vm
    }

    /** A kick on every beat over a quieter tone, louder from the drop (bar 8) on. */
    private fun demoWaveform() = WaveformBuilder().run {
        val rate = 4000
        val beat = 60.0 / BPM
        val samples = FloatArray((SONG_SECONDS * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            val sinceBeat = t % beat
            val level = if (t < 8 * 4 * beat) 0.5 else 0.9
            val kick = exp(-sinceBeat * 18) * sin(2 * PI * 60 * t)
            val tone = 0.25 * sin(2 * PI * 220 * t) * (0.6 + 0.4 * sin(2 * PI * t / (4 * beat)))
            (level * (kick + tone)).toFloat()
        }
        addFloat(samples, samples.size, 1, rate)
        build()
    }

    private companion object {
        const val BPM = 128.0
        const val SONG_SECONDS = 40 * 4 * 60.0 / BPM
        const val SHOT_SECONDS = 20.0
    }
}
