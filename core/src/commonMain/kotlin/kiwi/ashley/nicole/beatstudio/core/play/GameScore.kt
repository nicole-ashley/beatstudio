package kiwi.ashley.nicole.beatstudio.core.play

import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kotlin.math.roundToLong

/**
 * The game's score, as worked out from play-throughs (see the scoring notes in the README):
 *
 * - The song is worth a fixed total by difficulty ([displayMax]). Each stage end adds
 *   [STAGE_BONUS]; the notes share the rest in proportion to the chart's raw max score
 *   (info.json `maxScore`, or [SongExport.maxScore]).
 * - A note is worth 250 raw points × the multiplier × the judgement's share (Perfect+ 1,
 *   Perfect 0.8, Great 0.4, Miss 0). Each beat line a hold or rail crosses adds 50 raw points
 *   (not multiplied) as it is passed while held, even if the hold is then let go too early;
 *   with the finger off the note, only [OFF_NOTE_SHARE] of that ([heldBeat]). A hold or rail with an end swipe counts as two notes.
 *   info.json `maxScore` does not always match that count (one community chart says 227,400
 *   where the count gives 244,200), so a full run can land above or below the total.
 * - The multiplier goes up with the streak of Perfect+ and Perfect notes: x2 after
 *   [STEPS][1] notes, x3 after [STEPS][2], and so on, up to [maxMultiplier]. A Great drops it
 *   to the start of the previous step and is scored there; a Miss drops it to x1.
 *
 * The running total is a decimal number; the game shows it rounded.
 */
class GameScore(
    val difficulty: Difficulty,
    private val stageCount: Int,
    private val rawMax: Double,
) {
    constructor(chart: BeatstarChart, difficulty: Difficulty, maxScore: Int? = null) : this(
        difficulty,
        chart.sections.size.coerceAtLeast(1),
        (maxScore ?: SongExport.maxScore(chart, difficulty)).toDouble(),
    )

    val displayMax: Int = when (difficulty) {
        Difficulty.Normal -> 50_000
        Difficulty.Hard -> 75_000
        Difficulty.Extreme -> 100_000
    }
    /**
     * Seen in play: x4 at a streak of 50 on a Normal song, so Normal is not capped at x3 as some
     * guides say. x5 at 100 is the guess for every difficulty until a play shows otherwise.
     */
    val maxMultiplier: Int = 5

    /** Shown points per raw point. */
    val scale: Double = if (rawMax > 0) (displayMax - STAGE_BONUS * stageCount).coerceAtLeast(0.0) / rawMax else 0.0

    var total = 0.0; private set
    val shown: Long get() = total.roundToLong()

    /** Perfect+ and Perfect notes in a row (after a Great, counted from the start of its step). */
    var streak = 0; private set
    val multiplier: Int get() = multiplierFor(streak)

    private fun multiplierFor(streak: Int): Int {
        var m = 1
        while (m < maxMultiplier && streak >= STEPS[m]) m++
        return m
    }

    /** A whole note judged at once: a tap, or a hold or rail missed at its start (two notes with an end swipe). */
    fun judged(note: Note, judgement: Judgement) {
        val notes = if (note !is Note.Tap && note.swipe != null) 2 else 1
        repeat(notes) { addNote(judgement) }
    }

    /** One part of a hold or rail judged: its press, or its end swipe. */
    fun judgedPart(judgement: Judgement) = addNote(judgement)

    /**
     * A beat line of a hold or rail passed while it is held (not multiplied): [share] is 1 if
     * the finger stayed on it since the previous line, down to [OFF_NOTE_SHARE] if it was off.
     */
    fun heldBeat(share: Double = 1.0) {
        total += HOLD_BEAT * share * scale
    }

    private fun addNote(judgement: Judgement) {
        when (judgement) {
            Judgement.PerfectPlus, Judgement.Perfect -> {
                total += NOTE * multiplier * share(judgement) * scale
                streak++
            }
            Judgement.Great -> {
                streak = STEPS[(multiplier - 2).coerceAtLeast(0)]
                total += NOTE * multiplier * share(judgement) * scale
            }
            Judgement.Miss -> streak = 0
        }
    }

    fun stageEnded() {
        total += STAGE_BONUS
    }

    companion object {
        const val NOTE = 250.0
        const val HOLD_BEAT = 50.0
        /** Share of a hold beat's points earned with the finger off the note (4.8 of 12 seen in play). */
        const val OFF_NOTE_SHARE = 0.4
        const val STAGE_BONUS = 2000.0
        /** Streak at which each multiplier starts: x1 at 0, x2 at 10, x3 at 25, x4 at 50, x5 at 100. */
        val STEPS = intArrayOf(0, 10, 25, 50, 100)

        fun share(j: Judgement): Double = when (j) {
            Judgement.PerfectPlus -> 1.0
            Judgement.Perfect -> 0.8
            Judgement.Great -> 0.4
            Judgement.Miss -> 0.0
        }
    }
}
