package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.GameScore
import kiwi.ashley.nicole.beatstudio.core.play.HitEvent
import kiwi.ashley.nicole.beatstudio.core.play.HitWindows
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.classifySwipe
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaySessionEdgeTest {
    private val timing = SongTiming(60.0)

    private fun chart(vararg notes: Note, sections: List<Double> = listOf(100.0)) = BeatstarChart(
        id = 1, interactionsId = "t", notes = notes.toList(), sections = sections,
        perfectSizes = listOf(TimedMultiplier(null, 1.0)), speeds = listOf(TimedMultiplier(null, 0.5)), effects = emptyList(),
    )

    /** A drag at [degrees] counter-clockwise from right, in screen axes (y down). */
    private fun drag(degrees: Double, length: Float = 10f): Pair<Float, Float> {
        val r = radians(degrees)
        return (cos(r) * length).toFloat() to (-sin(r) * length).toFloat()
    }

    @Test
    fun `swipes are classified into eight directions`() {
        val expected = listOf(Swipe.Right, Swipe.UpRight, Swipe.Up, Swipe.UpLeft, Swipe.Left, Swipe.DownLeft, Swipe.Down, Swipe.DownRight)
        expected.forEachIndexed { i, swipe ->
            val (dx, dy) = drag(i * 45.0)
            assertEquals(swipe, classifySwipe(dx, dy, minDistance = 5f), "angle ${i * 45}")
        }
    }

    @Test
    fun `swipes are classified into four directions without diagonals`() {
        val expected = listOf(Swipe.Right, Swipe.Up, Swipe.Left, Swipe.Down)
        expected.forEachIndexed { i, swipe ->
            val (dx, dy) = drag(i * 90.0 + 30)
            assertEquals(swipe, classifySwipe(dx, dy, minDistance = 5f, allowDiagonals = false), "angle ${i * 90 + 30}")
        }
    }

    @Test
    fun `a drag shorter than the minimum is no swipe`() {
        assertNull(classifySwipe(3f, 3f, minDistance = 5f))
    }

    @Test
    fun `a judgement past the great window is a miss`() {
        assertEquals(Judgement.Miss, HitWindows().judge(0.5, 1.0))
    }

    @Test
    fun `accuracy is full before any judgement and weighted after`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1), Note.Tap(2.0, 1)), timing)
        assertEquals(1.0, s.accuracy)
        assertEquals(2, s.noteCount)
        s.pointerDown(1, 1.0, 1.0)
        s.pointerDown(2, 1.0, 2.12)
        assertEquals((1.0 + 0.6) / 2, s.accuracy, 1e-9)
    }

    @Test
    fun `a held note reports its press and is not done`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1))), timing)
        assertNull(s.heldJudgement(0))
        s.pointerDown(1, 1.0, 1.0)
        assertEquals(Judgement.PerfectPlus, s.heldJudgement(0))
        assertTrue(s.wasHit(0))
        assertFalse(s.isDone(0))
        s.update(3.0)
        assertTrue(s.isDone(0))
    }

    @Test
    fun `note index finds equal notes by identity`() {
        val a = Note.Tap(1.0, 1)
        val b = Note.Tap(1.0, 1)
        val s = PlaySession(chart(a, b), timing)
        assertEquals(0, s.noteIndex(a))
        assertEquals(1, s.noteIndex(b))
        assertEquals(-1, s.noteIndex(Note.Tap(1.0, 1)))
    }

    @Test
    fun `lifting a finger that touched nothing changes nothing`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1)), timing)
        s.pointerUp(7, 0.5)
        s.pointerDown(7, 3.0, 0.5)
        s.pointerUp(7, 0.6)
        assertEquals(0, s.events.size)
    }

    @Test
    fun `letting go of a hold with an end swipe misses the swipe`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1), swipe = Swipe.Up)), timing)
        s.pointerDown(1, 1.0, 1.0)
        s.pointerUp(1, 2.0)
        assertEquals(listOf(Judgement.PerfectPlus, Judgement.Miss), s.events.map { it.judgement })
        assertTrue(s.events.last().end)
        assertEquals(Judgement.PerfectPlus, s.judgementOf(0))
    }

    @Test
    fun `holding past the end without the end swipe misses it`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1), swipe = Swipe.Up)), timing)
        s.pointerDown(1, 1.0, 1.0)
        s.update(3.5)
        assertEquals(Judgement.Miss, s.events.last().judgement)
        assertTrue(s.isDone(0))
    }

    @Test
    fun `an early end swipe is ignored`() {
        val s = PlaySession(chart(Note.Hold(NotePoint(1.0, 1), NotePoint(3.0, 1), swipe = Swipe.Up)), timing)
        s.pointerDown(1, 1.0, 1.0)
        s.swipe(1, Swipe.Up, 2.0)
        assertFalse(s.isDone(0))
        s.swipe(1, Swipe.Up, 3.0)
        assertEquals(Judgement.PerfectPlus, s.events.last().judgement)
    }

    @Test
    fun `a swipe from a finger with no note takes the closest swipe tap in its lane`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1, Swipe.Up), Note.Tap(1.1, 1, Swipe.Up)), timing)
        s.pointerDown(1, 1.0, 0.5)
        s.swipe(1, Swipe.Up, 1.09)
        assertEquals(listOf(1), s.events.map { it.noteIndex })
    }

    @Test
    fun `a stray touch is kept against the closest note in its lane`() {
        val s = PlaySession(chart(Note.Tap(1.0, 1), Note.Tap(1.5, 1)), timing)
        s.pointerDown(1, 1.0, 1.3)
        assertEquals(listOf(1), s.strays.map { it.noteIndex })
    }

    @Test
    fun `a stage ended before the session started gives no bonus`() {
        fun score() = GameScore(Difficulty.Normal, stageCount = 2, rawMax = 1000.0)
        val fromStart = score()
        PlaySession(chart(Note.Tap(1.0, 1), sections = listOf(2.0, 4.0)), timing, score = fromStart).apply { update(0.0); update(5.0) }
        val midSong = score()
        PlaySession(chart(Note.Tap(1.0, 1), sections = listOf(2.0, 4.0)), timing, score = midSong).apply { update(3.0); update(5.0) }
        assertEquals(2 * GameScore.STAGE_BONUS, fromStart.total)
        assertEquals(GameScore.STAGE_BONUS, midSong.total)
    }

    @Test
    fun `a great is early or late by the sign of its error`() {
        assertTrue(HitEvent(0, Judgement.Great, 1.0, 1, error = -0.1).early)
        assertTrue(HitEvent(0, Judgement.Great, 1.0, 1, error = 0.1).late)
        assertFalse(HitEvent(0, Judgement.Perfect, 1.0, 1, error = -0.1).early)
    }
}
