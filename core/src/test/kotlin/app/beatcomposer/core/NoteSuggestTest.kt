package app.beatcomposer.core

import app.beatcomposer.core.audio.Waveform
import app.beatcomposer.core.audio.WaveformBuilder
import app.beatcomposer.core.compose.BeatSnap
import app.beatcomposer.core.compose.ChartCheck
import app.beatcomposer.core.compose.ChartDraft
import app.beatcomposer.core.compose.ChartEditor
import app.beatcomposer.core.compose.EditTool
import app.beatcomposer.core.compose.EditView
import app.beatcomposer.core.compose.NoteSuggest
import app.beatcomposer.core.model.Difficulty
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.play.SongTiming
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class NoteSuggestTest {
    private val bps = 50

    /**
     * [seconds] of quiet noise with a hit (a jump in loudness that fades out) at each of [hits],
     * of the given strength.
     */
    private fun waveform(seconds: Double, hits: Map<Double, Float>): Waveform {
        val rnd = Random(7)
        val p = FloatArray((seconds * bps).toInt()) { 0.1f + rnd.nextFloat() * 0.03f }
        for ((t, level) in hits) {
            val i = (t * bps).toInt()
            for (k in 0 until 10) if (i + k < p.size) p[i + k] = maxOf(p[i + k], level * (1f - k / 10f))
        }
        return Waveform(p, bps)
    }

    // 120 BPM: a beat every 0.5 s.
    private val timing = SongTiming(120.0)

    /** Synthetic music as mono floats at [RATE]: a [Mix] of parts, clipped like loud mastered music. */
    private val RATE = 22050

    private fun render(seconds: Double, gain: Float = 1f, part: (t: Double, rnd: Random) -> Double): FloatArray {
        val rnd = Random(3)
        return FloatArray((seconds * RATE).toInt()) { i -> (part(i.toDouble() / RATE, rnd) * gain).coerceIn(-1.0, 1.0).toFloat() }
    }

    private fun waveformOf(samples: FloatArray): Waveform =
        WaveformBuilder().apply { addFloat(samples, samples.size, 1, RATE) }.build()

    private fun kick(dt: Double) = if (dt in 0.0..0.15) sin(2 * PI * 55 * dt) * exp(-dt * 25) else 0.0
    private fun snare(dt: Double, rnd: Random) = if (dt in 0.0..0.12) (rnd.nextDouble() * 2 - 1) * exp(-dt * 30) * 0.8 else 0.0
    private fun hat(dt: Double, rnd: Random) = if (dt in 0.0..0.03) (rnd.nextDouble() * 2 - 1) * exp(-dt * 120) * 0.4 else 0.0

    /** A sustained chord and noise that never stop: the "wall of sound" that hides the drums in the loudness outline. */
    private fun pad(t: Double, rnd: Random, loud: Boolean) =
        (sin(2 * PI * 220 * t) + sin(2 * PI * 277 * t) + sin(2 * PI * 330 * t)) * 0.12 +
            (rnd.nextDouble() * 2 - 1) * (if (loud) 0.35 else 0.05)

    /** Drums at 120 BPM: a kick on every beat, a snare on beats 2 and 4, hi-hats on the off-beats. */
    private fun drums(t: Double, rnd: Random): Double {
        val beat = t / 0.5
        val b = kotlin.math.floor(beat)
        val dt = (beat - b) * 0.5
        val inBar = b.toInt() % 4
        val half = (beat * 2 - kotlin.math.floor(beat * 2)) * 0.25
        return kick(dt) * 0.9 + (if (inBar == 1 || inBar == 3) snare(dt, rnd) else 0.0) +
            (if (kotlin.math.floor(beat * 2).toInt() % 2 == 1) hat(half, rnd) else 0.0)
    }

    @Test
    fun `drum hits are found under a loud wall of sound`() {
        // 8 s quiet, then 8 s with loud noise over everything, clipped hard.
        val samples = render(16.0, gain = 1.6f) { t, rnd -> drums(t, rnd) + pad(t, rnd, loud = t >= 8.0) }
        val w = waveformOf(samples)
        val onsets = NoteSuggest.onsets(w, focus = NoteSuggest.Focus.Rhythm)
        val beats = (1 until 32).map { it * 0.5 }
        for (part in listOf(beats.filter { it < 8.0 }, beats.filter { it >= 8.25 })) {
            val found = part.count { b -> onsets.any { abs(it.seconds - b) < 0.03 } }
            assertTrue(found >= part.size - 1, "found $found of ${part.size} beats: ${onsets.map { "%.2f".format(it.seconds) }}")
        }
        // Kicks are found in the low band, snares in the high one.
        val kickOnly = beats.filter { (it / 0.5).toInt() % 4 == 0 }
        val kickBands = kickOnly.mapNotNull { b -> onsets.firstOrNull { abs(it.seconds - b) < 0.03 }?.band }
        assertTrue(kickBands.count { it == 0 } >= kickBands.size * 2 / 3, "kick bands $kickBands")
    }

    @Test
    fun `sung syllables are found with the voice focus`() {
        // A sung note (with harmonics) every 0.6 s that fades in over 60 ms, over a soft pad.
        val starts = (0 until 20).map { 0.3 + it * 0.6 }
        val samples = render(12.6) { t, rnd ->
            val k = ((t - 0.3) / 0.6).toInt()
            val dt = t - (0.3 + k * 0.6)
            val voice = if (t >= 0.3 && dt < 0.45) {
                val f = listOf(330.0, 392.0, 440.0, 494.0)[k % 4]
                (sin(2 * PI * f * t) + 0.5 * sin(4 * PI * f * t) + 0.25 * sin(6 * PI * f * t)) * 0.3 * minOf(1.0, dt / 0.06) * minOf(1.0, (0.45 - dt) / 0.05)
            } else 0.0
            voice + pad(t, rnd, loud = false) * 0.5
        }
        val onsets = NoteSuggest.onsets(waveformOf(samples), focus = NoteSuggest.Focus.Voice)
        val found = starts.count { s -> onsets.any { abs(it.seconds - s) < 0.06 } }
        assertTrue(found >= 18, "found $found of 20: ${onsets.map { "%.2f".format(it.seconds) }}")
        assertTrue(onsets.size <= 24, "${onsets.size} hits for 20 syllables")
    }

    @Test
    fun `hits are found where the music gets suddenly louder`() {
        val hits = (0 until 16).associate { it * 0.5 + 0.25 to 1f }
        val onsets = NoteSuggest.onsets(waveform(10.0, hits))
        assertEquals(16, onsets.size)
        for ((o, t) in onsets.zip(hits.keys.sorted())) assertEquals(t, o.seconds, 0.03)
    }

    @Test
    fun `suggestions are on the grid, spread over lanes and pass the checks`() {
        // A hit on every quarter beat for 20 s (8 per second), strongest on beats.
        val hits = (0 until 160).associate { it * 0.125 to if (it % 4 == 0) 1f else 0.6f }
        val w = waveform(21.0, hits)
        val taps = NoteSuggest.suggest(w, timing, emptyList(), BeatSnap.Quarter, Difficulty.Normal)
        assertTrue(taps.isNotEmpty())
        for (t in taps) assertEquals(0.0, (t.beat * 4) % 1.0, 1e-9)
        assertTrue(taps.map { it.lane }.toSet().size == 3)
        val chart = ChartDraft.empty().copy(notes = taps)
        assertEquals(emptyList<Any>(), ChartCheck.check(chart, timing, Difficulty.Normal, false).map { it.kind })
        // Extreme allows more notes than Normal.
        val extreme = NoteSuggest.suggest(w, timing, emptyList(), BeatSnap.Quarter, Difficulty.Extreme)
        assertTrue(extreme.size > taps.size)
        assertEquals(emptyList<Any>(), ChartCheck.check(ChartDraft.empty().copy(notes = extreme), timing, Difficulty.Extreme, false).map { it.kind })
    }

    @Test
    fun `suggestions keep away from existing notes`() {
        val hits = (0 until 16).associate { it * 0.5 to 1f }
        val w = waveform(9.0, hits)
        val hold = Note.Hold(NotePoint(4.0, 2), NotePoint(8.0, 2))
        val existing = listOf(Note.Tap(2.0, 1), hold)
        val taps = NoteSuggest.suggest(w, timing, existing, BeatSnap.Quarter, Difficulty.Normal)
        assertFalse(taps.any { it.beat == 2.0 })
        assertFalse(taps.any { it.beat in 4.0..8.0 })
        val chart = ChartDraft.empty().copy(notes = existing + taps)
        assertEquals(emptyList<Any>(), ChartCheck.check(chart, timing, Difficulty.Normal, false).map { it.kind })
    }

    @Test
    fun `the suggest tool adds one ghost note, or every one in the stage`() {
        val draft = ChartDraft(ChartDraft.empty().copy(sections = listOf(4.0, 8.0)))
        val editor = ChartEditor(draft)
        editor.tool = EditTool.Suggest
        editor.suggestions = listOf(Note.Tap(1.0, 1), Note.Tap(2.0, 2), Note.Tap(5.0, 3))
        // At song time 0, track position p is beat 4p.
        val view = object : EditView {
            override fun beatAt(position: Double) = position * 4
            override fun positionOfBeat(beat: Double) = beat / 4
            override fun noteAt(laneX: Double, position: Double): Note? = null
            override fun pointAt(points: List<NotePoint>, laneX: Double, position: Double): Int? = null
        }
        assertFalse(editor.tap(3.0, 0.25, view)) // lane 3 at beat 1: nothing there
        assertTrue(editor.tap(1.0, 0.25, view))
        assertEquals(listOf(Note.Tap(1.0, 1)), draft.notes)
        assertEquals(2, editor.suggestions.size)
        // The hit line is at beat 0: stage 1 (beats 0 to 4) has one suggestion left.
        assertTrue(editor.acceptSuggestionsInStage(view))
        assertEquals(listOf(Note.Tap(1.0, 1), Note.Tap(2.0, 2)), draft.notes)
        assertEquals(listOf(Note.Tap(5.0, 3)), editor.suggestions)
        draft.undo()
        assertEquals(1, draft.notes.size)
        editor.tool = EditTool.Select
        assertTrue(editor.suggestions.isEmpty())
    }
}
