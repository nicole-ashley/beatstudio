package app.beatcomposer.core

import app.beatcomposer.core.audio.Waveform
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
