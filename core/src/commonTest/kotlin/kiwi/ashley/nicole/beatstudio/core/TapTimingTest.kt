package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TapTimings
import kiwi.ashley.nicole.beatstudio.core.play.TapTimings.Tap
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kiwi.ashley.nicole.beatstudio.core.play.TimingPassage
import kiwi.ashley.nicole.beatstudio.core.play.TimingReport
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class TapTimingTest {
    /** A player with [spread] seconds of scatter and [bias] seconds of constant lateness. */
    private class Player(val spread: Double, val bias: Double = 0.0, seed: Long = 1) {
        private val random = SeededRandom(seed)
        fun tap(chartError: Double = 0.0) = bias + chartError + random.nextGaussian() * spread
    }

    /** Two notes a beat (lane 1 and 2 in turn) over [bars] bars; [chartError] gives each beat's misplacement. */
    private fun play(player: Player, bars: Int, runs: Int = 1, chartError: (Double) -> Double = { 0.0 }): List<Tap> =
        (0 until runs).flatMap {
            (0 until bars * 8).map { i ->
                val beat = i * 0.5
                Tap(beat, 1 + i % 2, player.tap(chartError(beat)))
            }
        }

    private fun analyse(taps: List<Tap>) = TapTimings.analyseTaps(taps)!!

    private fun flaggedPassages(report: TimingReport) = report.passages.filter { it.level != TimingLevel.Ok }

    @Test
    fun `player scatter and a constant delay flag nothing`() {
        val report = analyse(play(Player(spread = 0.025, bias = 0.030), bars = 16))
        // One run: a stray tap can ask to check its note, but nothing more.
        assertTrue(report.flagged.all { it is TimingNote && it.level == TimingLevel.Attention }, "flagged ${report.flagged}")
        assertEquals(0.030, report.overall, 0.012)
        assertEquals(0.025, report.spread, 0.010)
        // OK bars join into one passage.
        assertEquals(1, report.passages.size)
        assertEquals(0.0, report.passages[0].startBeat)
        assertEquals(64.0, report.passages[0].endBeat)
    }

    @Test
    fun `a bar placed early is the worst with its direction`() {
        // Bar 5 (beats 20 to 24) is 50 ms early in the chart: taps land 50 ms late on it.
        val report = analyse(play(Player(spread = 0.020, bias = 0.015), bars = 12) { if (it in 20.0..23.9) 0.050 else 0.0 })
        // Only the passage: its notes, even at its edges, are not flagged one by one.
        val p = flaggedPassages(report).single()
        assertTrue(report.notes.none { it.beat in 16.0..28.0 }, "notes ${report.notes}")
        assertEquals(TimingLevel.Worst, p.level)
        assertEquals(20.0, p.startBeat)
        assertEquals(24.0, p.endBeat)
        assertEquals(0.050, p.offset, 0.015)
    }

    @Test
    fun `a smaller offset needs attention`() {
        val report = analyse(play(Player(spread = 0.010, seed = 3), bars = 12) { if (it in 8.0..11.9) -0.020 else 0.0 })
        val p = flaggedPassages(report).single()
        assertEquals(TimingLevel.Attention, p.level)
        assertTrue(p.offset < 0)
    }

    @Test
    fun `one wild tap only asks to check its note`() {
        val taps = play(Player(spread = 0.015), bars = 8).toMutableList()
        taps[13] = taps[13].copy(error = 0.130)
        val report = analyse(taps)
        assertTrue(report.passages.all { it.level == TimingLevel.Ok })
        // One tap cannot tell a slip from a misplaced note: the note needs attention, not more.
        assertEquals(TimingLevel.Attention, report.notes.single { it.beat == taps[13].beat }.level)
        assertTrue(report.notes.none { it.level == TimingLevel.Worst })
        // Played again on time, the note is fine.
        val again = analyse(taps + play(Player(spread = 0.015, seed = 2), bars = 8) + play(Player(spread = 0.015, seed = 3), bars = 8))
        assertTrue(again.notes.none { it.beat == taps[13].beat }, "notes ${again.notes}")
        assertTrue(again.flagged.none { it.level == TimingLevel.Worst }, "flagged ${again.flagged}")
    }

    @Test
    fun `the same offset is not flagged when the player scatters too much to tell`() {
        // 25 ms off, but taps scatter by 60 ms: four taps cannot tell that from chance.
        val report = analyse(play(Player(spread = 0.060, seed = 7), bars = 8) { if (it in 12.0..13.9) 0.025 else 0.0 })
        assertTrue(report.flagged.none { it.level == TimingLevel.Worst })
    }

    @Test
    fun `a single note off over several runs is the worst and its bar stays OK`() {
        val report = analyse(play(Player(spread = 0.012, seed = 5), bars = 8, runs = 3) { if (it == 17.5) 0.070 else 0.0 })
        val n = report.flagged.single() as TimingNote
        assertEquals(TimingLevel.Worst, n.level)
        assertEquals(17.5, n.beat)
        assertEquals(2, n.lane)
        assertEquals(3, n.taps)
        assertEquals(0.070, n.offset, 0.02)
        assertTrue(report.passages.all { it.level == TimingLevel.Ok })
    }

    @Test
    fun `at a beat the note there else its passage`() {
        val report = analyse(play(Player(spread = 0.012, seed = 5), bars = 8, runs = 3) { if (it == 17.5) 0.070 else 0.0 })
        assertEquals(17.5, (report.at(17.6) as TimingNote).beat)
        val p = report.at(18.0) as TimingPassage
        assertTrue(18.0 >= p.startBeat && 18.0 < p.endBeat)
        assertEquals(null, report.at(500.0))
    }

    @Test
    fun `one run shows a note far off but only as needing attention`() {
        // One note a 1/8 beat (125 ms at 120 BPM) early, among taps scattering 20 ms.
        val report = analyse(play(Player(spread = 0.020, seed = 9), bars = 8) { if (it == 9.0) 0.125 else 0.0 })
        val n = report.flagged.single() as TimingNote
        assertEquals(9.0, n.beat)
        assertEquals(TimingLevel.Attention, n.level)
        assertTrue(n.offset > 0)
    }

    @Test
    fun `a note in a passage that is off as a whole is judged against its neighbours`() {
        // Beats 16 to 32 are 60 ms early; beat 24 is 60 ms earlier still.
        val report = analyse(play(Player(spread = 0.010, seed = 13), bars = 12, runs = 2) {
            (if (it >= 16 && it < 32) 0.060 else 0.0) + (if (it == 24.0) 0.060 else 0.0)
        })
        val n = report.notes.single()
        assertEquals(24.0, n.beat)
        assertEquals(0.060, n.offset, 0.02)
    }

    @Test
    fun `neighbouring bars off the same way join into one passage`() {
        // A tempo that drifts in the last quarter: from beat 48 the notes get earlier and earlier.
        val report = analyse(play(Player(spread = 0.012, seed = 11), bars = 16) { if (it >= 48) 0.045 + (it - 48) * 0.002 else 0.0 })
        val p = report.flagged.single() as TimingPassage
        assertEquals(48.0, p.startBeat)
        assertEquals(64.0, p.endBeat)
        assertEquals(TimingLevel.Worst, p.level)
    }

    @Test
    fun `too few taps say nothing`() {
        assertNull(TapTimings.analyseTaps(play(Player(spread = 0.01), bars = 1).take(TapTimings.MIN_TAPS - 1)))
    }

    // --- collecting from Test ---

    // 60 BPM: one beat per second.
    private val timing = SongTiming(60.0)

    private fun chart(notes: List<Note>) = BeatstarChart(
        id = 1, interactionsId = "t", notes = notes, sections = listOf(100.0),
        perfectSizes = listOf(TimedMultiplier(null, 1.0)), speeds = listOf(TimedMultiplier(null, 0.5)), effects = emptyList(),
    )

    @Test
    fun `collects presses from each session not misses or end swipes`() {
        val hold = Note.Hold(NotePoint(10.0, 2), NotePoint(11.0, 2), swipe = Swipe.Up)
        val notes = (1..8).map { Note.Tap(it.toDouble(), 1) } + hold
        val c = chart(notes)
        val timings = TapTimings()
        val first = PlaySession(c, timing)
        for (i in 1..4) first.pointerDown(i.toLong(), 1.0, i + 0.030)
        assertTrue(timings.collect(first))
        assertEquals(4, timings.size)
        assertTrue(!timings.collect(first)) // nothing new
        // After a seek, a new session: read from its start.
        val second = PlaySession(c, timing)
        for (i in 5..8) second.pointerDown(i.toLong(), 1.0, i + 0.030)
        second.pointerDown(20, 2.0, 10.0)
        second.swipe(20, Swipe.Up, 11.05) // the end swipe: not counted
        second.update(30.0)
        timings.collect(second)
        assertEquals(9, timings.size)

        val report = timings.analyse(c, timing)!!
        assertEquals(9, report.taps)
        assertEquals(0.030, report.overall, 1e-9)

        // A moved note drops its taps; a retimed chart drops them all.
        val moved = chart(notes.map { if (it.startBeat == 1.0) Note.Tap(1.5, 1) else it })
        assertEquals(8, timings.analyse(moved, timing)!!.taps)
        assertNull(timings.analyse(c, SongTiming(61.0)))

        timings.clear()
        assertEquals(0, timings.size)
    }

    @Test
    fun `misses count by their touch too early or too late to hit`() {
        val notes = (1..8).map { Note.Tap(it * 2.0, 1) } + Note.Tap(20.0, 2, swipe = Swipe.Up)
        val c = chart(notes)
        val timings = TapTimings()
        val s = PlaySession(c, timing)
        // Notes 1 and 2: touched 200 ms early, then missed.
        s.pointerDown(1, 1.0, 1.8)
        s.pointerDown(2, 1.0, 3.8)
        s.update(4.5)
        // Note 3: 250 ms late, after it was marked missed.
        s.update(6.2)
        s.pointerDown(3, 1.0, 6.25)
        // Note 4: an early stray touch, then a hit: only the hit counts.
        s.pointerDown(4, 1.0, 7.75)
        s.pointerDown(5, 1.0, 8.01)
        // Note 5: missed with no touch near it: nothing to count.
        s.update(11.0)
        // The swipe: touched 50 ms late, swiped the wrong way.
        s.pointerDown(6, 2.0, 20.05)
        s.swipe(6, Swipe.Down, 20.1)
        s.update(30.0)
        timings.collect(s)
        assertEquals(5, timings.size)
    }

    @Test
    fun `a stray touch is dropped when judging starts again before its note is over`() {
        val c = chart((1..4).map { Note.Tap(it * 2.0, 1) })
        val timings = TapTimings()
        val s = PlaySession(c, timing)
        s.pointerDown(1, 1.0, 1.8)
        timings.collect(s)
        timings.collect(PlaySession(c, timing)) // a seek: a new session
        assertEquals(0, timings.size)
    }

    @Test
    fun `a report counts its findings by level and each finding has a beat to show`() {
        val passage = TimingPassage(4.0, 8.0, TimingLevel.Worst, 0.1, 12)
        val note = TimingNote(6.0, 2, TimingLevel.Attention, 0.05, 3)
        val report = TimingReport(listOf(passage, passage.copy(level = TimingLevel.Ok)), listOf(note), overall = 0.0, spread = 0.02, taps = 12)
        assertEquals(1, report.count(TimingLevel.Worst))
        assertEquals(0, report.count(TimingLevel.Attention))
        assertEquals(1, report.noteCount(TimingLevel.Attention))
        assertEquals(4.0, passage.focusBeat)
        assertEquals(6.0, note.focusBeat)
    }
}
