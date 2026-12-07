package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.play.GameScore
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.Judgement.Great
import kiwi.ashley.nicole.beatstudio.core.play.Judgement.Perfect
import kiwi.ashley.nicole.beatstudio.core.play.Judgement.PerfectPlus
import kotlin.test.assertEquals
import kotlin.test.Test

class GameScoreTest {
    private val tap = Note.Tap(0.0, 1)
    private val twoBeatHold = Note.Hold(NotePoint(10.0, 1), NotePoint(12.0, 1))

    /**
     * A play-through of an official Normal song, score after each note as the game showed it.
     * One Perfect+ was worth about 58.75 there; a raw max of 170,200 (a multiple of 50, as raw
     * scores are) fits every value. The one exception is 7,243, which she noted as 7,242.
     */
    @Test
    fun matchesAnOfficialNormalPlayThrough() {
        val s = GameScore(Difficulty.Normal, stageCount = 5, rawMax = 170_200.0)
        val shown = ArrayList<Long>()
        fun hit(j: Judgement, note: Note = tap) {
            s.judged(note, j)
            shown += s.shown
        }
        repeat(5) { hit(PerfectPlus) }
        hit(Perfect)
        repeat(4) { hit(PerfectPlus) }
        assertEquals(listOf(59L, 118, 176, 235, 294, 341, 400, 458, 517, 576), shown)
        assertEquals(2, s.multiplier)
        shown.clear()

        hit(PerfectPlus) // x2
        hit(Great) // back to x1, scored there
        assertEquals(1, s.multiplier)
        hit(Perfect)
        s.judged(tap, Perfect)
        s.stageEnded()
        shown += s.shown
        repeat(7) { hit(PerfectPlus) }
        repeat(2) { s.heldBeat() } // the hold's two beat lines, held
        hit(PerfectPlus, twoBeatHold) // the tenth note in a row
        assertEquals(listOf(693L, 717, 764, 2811, 2870, 2928, 2987, 3046, 3105, 3163, 3222, 3304), shown)
        assertEquals(2, s.multiplier)
        shown.clear()

        repeat(2) { hit(PerfectPlus) }
        s.judged(tap, PerfectPlus)
        s.stageEnded()
        shown += s.shown
        repeat(12) { hit(PerfectPlus) }
        assertEquals(3, s.multiplier) // after 25 in a row
        assertEquals(listOf(3422L, 3539, 5657, 5774, 5892, 6009, 6127, 6244, 6362, 6479, 6597, 6714, 6832, 6949, 7067), shown)
        shown.clear()

        repeat(3) { hit(PerfectPlus) }
        hit(Perfect)
        hit(Great) // back to the start of x2, scored at x2
        assertEquals(listOf(7243L, 7420, 7596, 7737, 7784), shown)
        assertEquals(2, s.multiplier)
    }

    @Test
    fun oneCommunityPerfectPlusIsWorthFortyFour() {
        // A Normal chart with a maxScore of 227,400 and 5 stages.
        val s = GameScore(Difficulty.Normal, stageCount = 5, rawMax = 227_400.0)
        s.judged(tap, PerfectPlus)
        assertEquals(44L, s.shown)
    }

    @Test
    fun aFullPerfectPlusRunReachesTheMax() {
        for (d in Difficulty.entries) {
            val notes = 400
            // Raw max of an all-tap chart with the multiplier steps of GameScore.
            val raw = (1..notes).sumOf { i ->
                when {
                    i <= 10 -> 250
                    i <= 25 -> 500
                    i <= 50 -> 750
                    i <= 100 -> 1000
                    else -> 1250
                }
            }
            val s = GameScore(d, stageCount = 5, rawMax = raw.toDouble())
            repeat(notes) { s.judged(tap, PerfectPlus) }
            repeat(5) { s.stageEnded() }
            assertEquals(s.displayMax.toLong(), s.shown, d.name)
        }
    }

    @Test
    fun `each judgement earns its share of a note`() {
        assertEquals(listOf(1.0, 0.8, 0.4, 0.0), listOf(Judgement.PerfectPlus, Judgement.Perfect, Judgement.Great, Judgement.Miss).map(GameScore::share))
    }
}
