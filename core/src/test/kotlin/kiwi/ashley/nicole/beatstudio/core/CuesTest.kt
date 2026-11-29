package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CuesTest {
    private val chart = BeatstarChart(
        1, "t", listOf(Note.Tap(1.0, 1), Note.Tap(1.0, 2), Note.Tap(1.5, 3)),
        listOf(4.0), emptyList(), emptyList(), emptyList(),
    )
    // 120 BPM: a beat every 0.5 s.
    private val cues = Cues(chart, SongTiming(120.0))

    @Test
    fun `beats are found once per crossing`() {
        assertTrue(cues.beatIn(0.49, 0.51))
        assertFalse(cues.beatIn(0.51, 0.6))
        assertTrue(cues.barIn(1.99, 2.01))
        assertFalse(cues.barIn(0.49, 0.51))
    }

    @Test
    fun `chords count once and seeks are ignored`() {
        assertEquals(1, cues.noteStartsIn(0.49, 0.51))
        assertEquals(1, cues.noteStartsIn(0.70, 0.76))
        assertEquals(0, cues.noteStartsIn(0.0, 2.0))
        assertEquals(0, cues.noteStartsIn(0.51, 0.49))
    }

    @Test
    fun `lists beat and note times for scheduling`() {
        // 120 BPM: a beat every 0.5 s, bars every 2 s.
        val beats = cues.beatTimesIn(1.9, 3.0)
        assertEquals(listOf(2.0 to true, 2.5 to false, 3.0 to false), beats)
        assertEquals(emptyList<Pair<Double, Boolean>>(), cues.beatTimesIn(-2.0, -0.1))
        val notes = cues.noteTimesIn(-1.0, 100.0)
        assertEquals(notes.distinct(), notes)
        assertEquals(notes.sorted(), notes)
    }

    @Test
    fun `bars can start on another beat`() {
        // Bars from beat 1: beats 1, 5, 9... are accented (beat 1 is at 0.5 s).
        assertEquals(listOf(0.5 to true, 1.0 to false), cues.beatTimesIn(0.4, 1.0, barStart = 1))
        assertTrue(cues.barIn(2.49, 2.51, barStart = 1))
        assertFalse(cues.barIn(1.99, 2.01, barStart = 1))
        assertEquals(0L to 4L, Cues.barAndBeat(0, barStart = 1))
        assertEquals(1L to 1L, Cues.barAndBeat(1, barStart = 1))
        assertEquals(2L to 3L, Cues.barAndBeat(7, barStart = 1))
    }
}
