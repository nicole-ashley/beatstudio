package kiwi.ashley.nicole.beatstudio

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.platform.AndroidPlatform
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding
import kiwi.ashley.nicole.beatstudio.platform.toDocRef
import kiwi.ashley.nicole.beatstudio.player.PlayMode
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.ui.AppSurface
import kiwi.ashley.nicole.beatstudio.ui.BeatstudioTheme
import kiwi.ashley.nicole.beatstudio.ui.ColourEditorScreen
import kiwi.ashley.nicole.beatstudio.ui.LocalPlatform
import kiwi.ashley.nicole.beatstudio.ui.PlayerScreen
import kiwi.ashley.nicole.beatstudio.testing.FakeAudioDecoder
import kiwi.ashley.nicole.beatstudio.ui.TempoScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * The README's screenshots: a made-up chart (demo.chart) with synthetic music, played through
 * the app's own view model. Only written when recording: ./gradlew :androidApp:recordRoborazziDebug
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
class ReadmeScreenshots {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun editor() = shoot("editor", setUp = { vm ->
        vm.selectMode(PlayMode.Edit)
        vm.zoomBy(1.4)
        // Select the rail (bar 11, lane 1) as a tap on it at the hit line would.
        vm.seekTo(RAIL_SECONDS)
        vm.editTap(1.0, 0.0)
        check(vm.editor?.selected is Note.Rail) { "The rail is not selected" }
        vm.seekTo(RAIL_SECONDS - 0.3)
    }) { vm -> EditorScreen(vm) }

    @Test
    fun test() = shoot("test", setUp = { vm ->
        vm.selectMode(PlayMode.Test)
        vm.seekTo(TEST_SECONDS)
        vm.session?.let { playUntil(it, TEST_SECONDS) }
    }, after = { vm ->
        // Playing, as in a real run: one frame after the music starts.
        vm.play()
    }, settleMs = 16) { vm -> EditorScreen(vm) }

    @Test
    fun colours() = shoot("colours", setUp = { vm ->
        vm.changeColours(SongColours.fromBase(0x26A69A))
    }, after = {
        // Past the menu card, so no cover art shows.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
    }) { vm -> ColourEditorScreen(vm, onBack = {}) }

    @Test
    fun tempo() = shoot("tempo", setUp = { vm ->
        vm.enterTempoPage()
        vm.seekTo(SHOT_SECONDS)
    }) { vm -> TempoScreen(vm, fromSettings = true, onDone = {}, onBack = {}, onCalibrate = {}) }

    @Composable
    private fun EditorScreen(vm: PlayerViewModel) =
        PlayerScreen(vm, onBack = {}, onExport = {}, onOpenProject = {}, onOpenSettings = {})

    /** Sets up the demo song with [setUp], draws [page], runs [after], waits [settleMs] and saves docs/screenshots/[name].png. */
    private fun shoot(
        name: String,
        setUp: (PlayerViewModel) -> Unit,
        after: (PlayerViewModel) -> Unit = {},
        settleMs: Long = 1_000,
        page: @Composable (PlayerViewModel) -> Unit,
    ) {
        val vm = demoSong()
        setUp(vm)
        // The editor draws every frame, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        val platform = AndroidPlatform.get(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent {
            CompositionLocalProvider(LocalPlatform provides platform) { BeatstudioTheme(vm.songColours) { AppSurface { page(vm) } } }
        }
        compose.mainClock.advanceTimeBy(1_000)
        after(vm)
        compose.mainClock.advanceTimeBy(settleMs)
        // The whole screen, so popups show too.
        captureScreenRoboImage("../docs/screenshots/$name.png")
    }

    /** The demo chart with its music, ready in the editor. */
    private fun demoSong(): PlayerViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val chart = File(app.cacheDir, "demo.chart")
        chart.writeBytes(javaClass.getResourceAsStream("/demo.chart")!!.readBytes())
        val music = File(app.cacheDir, "demo.wav")
        val samples = demoMusic()
        music.writeBytes(wav(samples))
        val musicRef = Uri.fromFile(music).toDocRef()
        // Android's decoder does not run here: the waveform is read from the same samples.
        val decoder = FakeAudioDecoder().apply { songs[musicRef] = listOf(floatChunk(samples)) }
        val vm = PlayerViewModel(AndroidPlatform.get(app).copy(audioDecoder = decoder))
        vm.openChart(Uri.fromFile(chart).toDocRef())
        waitFor(vm) { vm.loaded != null }
        vm.openAudio(musicRef)
        waitFor(vm) { vm.audioUri != null && !vm.waveformLoading }
        vm.changeSongDifficulty(Difficulty.Hard)
        vm.startPlayer()
        check(vm.issues.isEmpty()) { "demo.chart has chart issues: " + vm.issues.joinToString { it.message } }
        return vm
    }

    private fun waitFor(vm: PlayerViewModel, timeoutMs: Long = 60_000, required: Boolean = true, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done()) {
            if (System.currentTimeMillis() >= deadline) {
                check(!required) { "Timed out: ${vm.error}" }
                return
            }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /**
     * Plays every note that starts before [shot] as a good player would: a little early or
     * late, following rails and swiping where the note asks. A hold still going is left held.
     */
    private fun playUntil(session: PlaySession, shot: Double) {
        val random = Random(1)
        val actions = ArrayList<Pair<Double, () -> Unit>>()
        fun at(t: Double, action: () -> Unit) {
            if (t <= shot) actions += t to action
        }
        val timing = session.timing
        for (i in 0 until session.noteCount) {
            val note = session.note(i)
            val start = timing.secondsAt(note.startBeat)
            val end = timing.secondsAt(note.endBeat)
            val pointer = i.toLong()
            // A note due at the shot is pressed exactly then, so the shot catches the press.
            val down = if (abs(start - shot) < 0.05) shot else start + random.nextDouble(-0.05, 0.05)
            if (down > shot) continue
            at(down) { session.pointerDown(pointer, note.lane.toDouble(), down) }
            if (note is Note.Tap) {
                note.swipe?.let { s -> at(down + 0.03) { session.swipe(pointer, s, down + 0.03) } }
                at(down + 0.08) { session.pointerUp(pointer, down + 0.08) }
            } else {
                var t = down + 0.05
                while (t < end) {
                    val now = t
                    val x = (note as? Note.Rail)?.laneAt(timing.beatAt(now)) ?: note.lane.toDouble()
                    at(now) { session.pointerMove(pointer, x, now) }
                    t += 0.05
                }
                note.swipe?.let { s -> at(end) { session.swipe(pointer, s, end) } }
                at(end + 0.02) { session.pointerUp(pointer, end + 0.02) }
            }
        }
        for ((t, action) in actions.sortedBy { it.first }) {
            session.update(t)
            action()
        }
        session.update(shot)
    }

    /** A kick on every beat over a slowly swelling chord, louder from the drop (bar 8) on. */
    /** [samples] as one decoded chunk, mono at [RATE]. */
    private fun floatChunk(samples: FloatArray): PcmChunk {
        val bytes = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach(::putFloat) }.array()
        return PcmChunk(bytes, bytes.size, PcmEncoding.Float, 1, RATE, 0.0, samples.size.toDouble() / RATE)
    }

    private fun demoMusic(): FloatArray {
        val beat = 60.0 / BPM
        return FloatArray((SONG_SECONDS * RATE).toInt()) { i ->
            val t = i.toDouble() / RATE
            val sinceBeat = t % beat
            val level = if (t < 8 * 4 * beat) 0.5 else 0.9
            val kick = exp(-sinceBeat * 18) * sin(2 * PI * 60 * t)
            val chord = 0.12 * (sin(2 * PI * 220 * t) + sin(2 * PI * 277 * t) + sin(2 * PI * 330 * t)) *
                (0.6 + 0.4 * sin(2 * PI * t / (4 * beat)))
            (level * (kick + chord)).toFloat()
        }
    }

    /** Mono 16-bit PCM WAV. */
    private fun wav(samples: FloatArray): ByteArray {
        val data = samples.size * 2
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data)
            for (s in samples) putShort((s.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        }.array()
    }

    private companion object {
        const val RATE = 8000
        const val BPM = 128.0
        const val SONG_SECONDS = 40 * 4 * 60.0 / BPM
        const val SHOT_SECONDS = 20.0
        const val RAIL_SECONDS = 11 * 4 * 60.0 / BPM
        /**
         * The bar 27 rail held in lane 1, before it moves to lane 2 (beats 1 to 2), as the lane 3 tap on
         * beat 0.5 is pressed.
         */
        const val TEST_SECONDS = (27 * 4 + 0.5) * 60.0 / BPM
    }
}
