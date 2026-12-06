package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.GameScore
import kiwi.ashley.nicole.beatstudio.core.play.HeldTouch
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.classifySwipe
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.Test

class PlaySessionTest {
    // 60 BPM: one beat per second.
    private val timing = SongTiming(60.0)

    private fun chart(vararg notes: Note) = BeatstarChart(
        id = 1, interactionsId = "t", notes = notes.toList(), sections = listOf(100.0),
        perfectSizes = listOf(TimedMultiplier(null, 1.0)), speeds = listOf(TimedMultiplier(null, 0.5)), effects = emptyList(),
    )

    private fun last(s: PlaySession) = s.events.last().judgement

    @Test
    fun `judges taps by timing error`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1), Note.Tap(2.0, 2), Note.Tap(3.0, 3), Note.Tap(4.0, 1)), timing)
        s.pointerDown(1, 1.0, 1.01); assertEquals(Judgement.PerfectPlus, last(s))
        s.pointerDown(2, 2.1, 2.07); assertEquals(Judgement.Perfect, last(s))
        s.pointerDown(3, 3.0, 2.88); assertEquals(Judgement.Great, last(s))
        s.update(4.5); assertEquals(Judgement.Miss, last(s))
        assertEquals(3, s.maxCombo)
        assertEquals(0, s.combo)
    }

    @Test
    fun `tells hit notes from untouched misses`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1), Note.Tap(2.0, 2)), timing)
        assertEquals(false, s.wasHit(0))
        s.pointerDown(1, 1.0, 1.0)
        s.pointerUp(1, 1.08)
        assertEquals(true, s.wasHit(0))
        assertEquals(false, s.isUntouchedMiss(0))
        s.update(3.0)
        assertEquals(false, s.wasHit(1))
        assertEquals(true, s.isUntouchedMiss(1))
    }

    @Test
    fun `ignores touches in the wrong lane or far from any note`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1)), timing)
        s.pointerDown(1, 2.0, 1.0)
        s.pointerDown(2, 1.0, 0.5)
        assertEquals(0, s.judgedCount)
    }

    @Test
    fun `holds stay on the track while held and leave when let go`() {
        val hold = Note.Hold(NotePoint(1.0, 2), NotePoint(3.0, 2))
        val ok = PlaySession(chart(hold), timing)
        ok.pointerDown(1, 2.0, 1.0)
        ok.update(2.0)
        assertEquals(0, ok.judgedCount)
        ok.update(3.0)
        assertEquals(1, ok.judgedCount)

        val early = PlaySession(chart(hold), timing)
        early.pointerDown(1, 2.0, 1.0)
        early.pointerUp(1, 2.0)
        assertEquals(1, early.judgedCount)
        assertEquals(0, early.counts[Judgement.Miss])
    }

    @Test
    fun `swipe notes need the right direction`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1, Swipe.Up), Note.Tap(2.0, 1, Swipe.Left)), timing)
        s.pointerDown(1, 1.0, 1.0); s.swipe(1, Swipe.Up, 1.05)
        assertEquals(Judgement.PerfectPlus, last(s))
        // The wrong way is ignored; the note is missed once the finger lifts without the right swipe.
        s.pointerDown(2, 1.0, 2.0); s.swipe(2, Swipe.Right, 2.05)
        assertEquals(1, s.judgedCount)
        s.pointerUp(2, 2.1)
        assertEquals(Judgement.Miss, last(s))
    }

    @Test
    fun `swipes are as forgiving as in the game`() {
        val s = PlaySession(
            chart(Note.Tap(1.0, 1, Swipe.Up), Note.Tap(2.0, 1, Swipe.UpRight), Note.Tap(3.0, 1, Swipe.Left), Note.Tap(4.0, 1, Swipe.Down)),
            timing,
        )
        // Up, 40 degrees off: still up.
        s.pointerDown(1, 1.0, 1.0); s.swipe(1, 0.64f, -0.77f, 1.05)
        assertEquals(Judgement.PerfectPlus, last(s))
        // A wobble to the side first, then the right way.
        s.pointerDown(2, 1.0, 2.0); s.swipe(2, -1f, 0f, 2.02); s.swipe(2, 1f, -0.2f, 2.05)
        assertEquals(Judgement.PerfectPlus, last(s))
        // Down early, held, then swiped on time: judged by the swipe.
        s.pointerDown(3, 1.0, 2.6); s.swipe(3, -1f, 0f, 3.01)
        assertEquals(Judgement.PerfectPlus, last(s))
        // The same, swiping in another lane: nothing.
        s.pointerDown(4, 2.0, 3.6); s.swipe(4, 0f, 1f, 4.0)
        assertEquals(3, s.judgedCount)
    }

    @Test
    fun `holds are judged as they are pressed and their end swipes at the end`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(2.0, 1), swipe = Swipe.Down)), timing)
        s.pointerDown(1, 1.0, 1.0)
        assertEquals(Judgement.PerfectPlus, last(s))
        s.update(2.0)
        assertEquals(0, s.judgedCount)
        s.swipe(1, Swipe.Down, 2.05)
        assertEquals(Judgement.Perfect, last(s))
        assertEquals(1, s.judgedCount)
        assertEquals(2, s.events.size)
    }

    @Test
    fun `letting go of a hold early misses only its end swipe`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1), swipe = Swipe.Down)), timing)
        s.pointerDown(1, 1.0, 1.0)
        s.pointerUp(1, 2.0)
        assertEquals(listOf(Judgement.PerfectPlus, Judgement.Miss), s.events.map { it.judgement })
        assertEquals(1, s.judgedCount)
    }

    @Test
    fun `holds end quietly`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(2.0, 1))), timing)
        s.pointerDown(1, 1.0, 1.0)
        s.update(2.0)
        assertEquals(1, s.judgedCount)
        assertEquals(1, s.events.size) // only the press
    }

    @Test
    fun `drifting off a rail does not break it`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 3), NotePoint(3.0, 3)))
        val followed = PlaySession(chart(rail), timing)
        followed.pointerDown(1, 1.0, 1.0)
        followed.pointerMove(1, 2.0, 1.5)
        followed.pointerMove(1, 3.0, 2.5)
        followed.update(3.0)
        assertEquals(Judgement.PerfectPlus, last(followed))

        val drifted = PlaySession(chart(rail), timing)
        drifted.pointerDown(1, 1.0, 1.0)
        drifted.pointerMove(1, 1.0, 1.9)
        drifted.update(2.5)
        assertEquals(0, drifted.judgedCount)
        drifted.update(3.0)
        assertEquals(Judgement.PerfectPlus, last(drifted))

        // Letting go early is not a miss: the rail just stops scoring and leaves.
        val lifted = PlaySession(chart(rail), timing)
        lifted.pointerDown(1, 1.0, 1.0)
        lifted.pointerUp(1, 2.0)
        assertEquals(1, lifted.judgedCount)
        assertEquals(listOf(Judgement.PerfectPlus), lifted.events.map { it.judgement })
        assertEquals(1, lifted.combo)
    }

    /** One stage on Normal and a raw max of 48,000: one raw point shows as one point. */
    private fun plainScore() = GameScore(Difficulty.Normal, stageCount = 1, rawMax = 48_000.0)

    /** A rail that stays in [lane] from [from] to [to]: it scores its beats like a hold, less the last. */
    private fun straightRail(from: Double, to: Double, lane: Int = 1) = Note.Rail(listOf(NotePoint(from, lane), NotePoint(to, lane)))

    @Test
    fun `rails score beat lines for the time the finger was on them`() {
        val score = plainScore()
        val s = PlaySession(chart(straightRail(1.0, 4.0)), timing, score = score)
        s.pointerDown(1, 1.0, 1.0) // the press scores at once
        s.update(1.9)
        assertEquals(250L, score.shown)
        s.update(2.0) // beat line 2: on the rail all along
        assertEquals(250L + 50, score.shown)
        s.pointerMove(1, 3.0, 2.5) // on until now, then off
        s.update(3.0) // beat line 3: half on, half off (0.5 + 0.5 × 0.4 of 50)
        assertEquals(250L + 85, score.shown)
        s.update(4.0) // the rail completes (its last beat line does not score)
        assertEquals(1, s.judgedCount)
        assertEquals(250L + 85, score.shown)
    }

    @Test
    fun `holds keep their full beat points wherever the finger drifts`() {
        val score = plainScore()
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1))), timing, score = score)
        s.pointerDown(1, 1.0, 1.0)
        s.pointerMove(1, 3.0, 1.1)
        s.update(3.0)
        assertEquals(250L + 50 + 50, score.shown)
    }

    @Test
    fun `beat points already earned stay when a hold is let go too early`() {
        val score = plainScore()
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(4.0, 1))), timing, score = score)
        s.pointerDown(1, 1.0, 1.0)
        s.update(2.0)
        s.pointerUp(1, 2.5)
        assertEquals(Judgement.PerfectPlus, last(s))
        assertEquals(250L + 50, score.shown)
    }

    @Test
    fun `rails score beat lines where the finger follows them`() {
        val score = plainScore()
        // Beat lines 2 and 3 count (a rail loses its last one); the rail moves one lane a beat to lane 3.
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(3.0, 3), NotePoint(4.0, 3)))
        val s = PlaySession(chart(rail), timing, score = score)
        s.pointerDown(1, 1.0, 1.0)
        // Frame by frame: follow the rail to beat 2, then stay in lane 2 while it moves on.
        var t = 1.0
        while (t < 4.0 - 1e-9) {
            t += 0.05
            s.pointerMove(1, minOf(t, 2.0), t)
            s.update(t)
            if (t in 2.01..2.04) assertEquals(250.0 + 50, score.total, 1e-9)
        }
        s.update(4.0)
        // Beat line 3: on until the rail is more than half a tile away (0.37 of the beat), off for the rest.
        assertEquals(50 + 50 * (0.37 + 0.63 * 0.4) + 250, score.total, 3.0)
        assertEquals(Judgement.PerfectPlus, last(s))
    }

    @Test
    fun `a held rail is off as soon as the finger leaves its tile and a hold never is`() {
        val s = PlaySession(chart(straightRail(1.0, 4.0, lane = 2), Note.Hold(NotePoint(1.0, 4), NotePoint(4.0, 4))), timing)
        assertNull(s.heldTouch(0, 1.0))
        s.pointerDown(1, 2.0, 1.0)
        s.pointerDown(2, 4.0, 1.0)
        val rail = 0 // both start together; the chart's order is kept
        val hold = 1
        assertEquals(HeldTouch(2.0, 2.0, onNote = true), s.heldTouch(rail, 1.1))
        s.pointerMove(1, 2.4, 1.2) // just off the tile
        assertEquals(HeldTouch(2.0, 2.4, onNote = false), s.heldTouch(rail, 1.2))
        s.pointerMove(1, 2.3, 1.3)
        assertEquals(HeldTouch(2.0, 2.3, onNote = true), s.heldTouch(rail, 1.3))
        s.pointerMove(2, 2.0, 1.3)
        assertEquals(HeldTouch(4.0, 2.0, onNote = true), s.heldTouch(hold, 1.3))
    }

    @Test
    fun `a rail's beat points follow the timing of its press`() {
        val score = plainScore()
        val s = PlaySession(chart(straightRail(1.0, 4.0)), timing, score = score)
        s.pointerDown(1, 1.0, 1.06) // Perfect: 0.8 of a note
        assertEquals(Judgement.Perfect, last(s))
        s.update(2.0) // a beat on the rail: 0.8 of 50
        assertEquals(200L + 40, score.shown)
        s.pointerMove(1, 3.0, 2.0)
        s.update(3.0) // a beat off it: 0.4 of 50
        assertEquals(200L + 40 + 20, score.shown)
    }

    @Test
    fun `a late hold press scores like a perfect and keeps the streak`() {
        val score = plainScore()
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(1.5, 1), swipe = Swipe.UpRight)), timing, score = score)
        s.pointerDown(1, 1.0, 1.12)
        assertEquals(true, s.events.last().late)
        assertEquals(200L, score.shown)
        assertEquals(1, score.streak)
        s.swipe(1, Swipe.UpRight, 1.5) // the end swipe: a full Perfect+ note
        assertEquals(200L + 250, score.shown)
    }

    @Test
    fun `greats are shown as early or late`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1), Note.Tap(2.0, 1), Note.Tap(3.0, 1)), timing)
        s.pointerDown(1, 1.0, 0.88)
        assertEquals(true, s.events.last().early)
        s.pointerDown(2, 1.0, 2.12)
        assertEquals(true, s.events.last().late)
        s.pointerDown(3, 1.0, 3.06) // Perfect: neither
        assertEquals(false, s.events.last().early || s.events.last().late)
    }

    @Test
    fun `classifies swipe directions`() {
        assertEquals(Swipe.Up, classifySwipe(0f, -100f, 10f))
        assertEquals(Swipe.DownRight, classifySwipe(70f, 70f, 10f))
        assertEquals(Swipe.Right, classifySwipe(70f, 60f, 10f, allowDiagonals = false))
        assertNull(classifySwipe(3f, 3f, 10f))
    }

    @Test
    fun `playfield positions notes by the speed timeline`() {
        val pf = Playfield(chart(Note.Tap(4.0, 1), Note.Tap(10.0, 2)), timing, approachSecondsPerUnit = 4.0)
        // Speed 0.5 × 4 s = 2 s on screen.
        assertEquals(0.5, pf.positionOfBeat(4.0, 3.0), 1e-9)
        assertEquals(listOf(4.0), pf.visibleNotes(3.0).map { it.startBeat })
        assertEquals(0, pf.stageAt(3.0))
    }

    @Test
    fun `notes after a speed change approach at the new speed`() {
        // Speed 0.5 until beat 10, then 0.25: 2 s on screen, then 1 s on screen (approachSecondsPerUnit 4).
        val c = chart(Note.Tap(9.0, 1), Note.Tap(11.0, 2)).copy(
            speeds = listOf(TimedMultiplier(null, 0.5), TimedMultiplier(10.0, 0.25)),
        )
        val pf = Playfield(c, timing, approachSecondsPerUnit = 4.0)
        // At t = 9.5: 0.5 s at 0.5 units/s, then 1 s at 1 unit/s.
        assertEquals(0.25 + 1.0, pf.positionOfBeat(11.0, 9.5), 1e-9)
        assertEquals(-0.25, pf.positionOfBeat(9.0, 9.5), 1e-9)
        // Top of the track at t = 9.5 is 0.5 s of old speed plus 0.75 s of new speed away.
        assertEquals(10.75, pf.horizonSeconds(9.5), 1e-9)
        assertEquals(listOf(9.0), pf.visibleNotes(9.2).map { it.startBeat })
        // After the change everything moves at the new speed.
        assertEquals(0.5, pf.positionOfBeat(11.0, 10.5), 1e-9)
        assertEquals(1.0, pf.approachSeconds(12.0), 1e-9)
        assertEquals(1.5, pf.approachSeconds(10.5), 1e-9)
    }
}
