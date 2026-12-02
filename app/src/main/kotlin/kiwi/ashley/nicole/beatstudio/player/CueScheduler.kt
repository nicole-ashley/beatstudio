package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.play.Cues

/** What [CueScheduler] plays. Each cue can be heard, felt, both, or neither. */
data class CueOptions(
    val beatSound: Boolean,
    val beatVibration: Boolean,
    val noteSound: Boolean,
    val noteVibration: Boolean,
    /** The beat (0 to 3) the bars start on: it gets the accented click and vibration. */
    val barStart: Int,
    /** How much earlier clicks are played than the beat is heard, in ms (the audio delay and the click correction). */
    val soundLeadMs: Int,
)

/**
 * Schedules the metronome and note cues a little ahead, each at the exact time it must be heard:
 * the click player places it in its output so that the phone's audio delay does not make it
 * late, and the buzzer vibrates when the beat is heard. Used by the song and by the audio delay
 * calibration, so both sound and feel the same.
 */
class CueScheduler(private val clicks: ClickPlayer, private val buzzer: Buzzer?) {
    /** Song time up to which cues are scheduled (NaN: nothing scheduled). */
    private var scheduledUntil = Double.NaN
    /** What the scheduled cues were made for; a change schedules them again. */
    private var scheduledFor: Any? = null
    /** The tag of each note vibration scheduled ahead, by its song time in ms (see [cancelNoteVibration]). */
    private val noteVibrations = HashMap<Long, Any>()

    /** Drops the cues scheduled ahead; the next [update] schedules again from then. */
    fun reset() {
        clicks.cancelScheduled()
        buzzer?.cancelScheduled()
        noteVibrations.clear()
        scheduledUntil = Double.NaN
    }

    /** Drops the vibration of the note at song time [t], if it is scheduled and not felt yet. */
    fun cancelNoteVibration(t: Double) {
        noteVibrations.remove(msOf(t))?.let { buzzer?.cancel(it) }
    }

    /**
     * Called every frame. [now] is the song time, [exactNow] the same instant from the music
     * player's own position when there is one (exact to the millisecond; the smoothed clock can
     * lag it a little). [rate] is the music speed.
     */
    fun update(cues: Cues, playing: Boolean, now: Double, exactNow: () -> Double, rate: Double, options: CueOptions) {
        val key = listOf(playing, cues, rate, options)
        // Song seconds scheduled ahead: clicks played early need that much more.
        val ahead = (LOOKAHEAD + maxOf(0, options.soundLeadMs) / 1000.0) * rate
        if (!playing) {
            if (!scheduledUntil.isNaN()) reset()
            scheduledFor = key
            return
        }
        // A seek, or a change of what to play: start again from now.
        val until = scheduledUntil
        if (key != scheduledFor || until.isNaN() || now > until + 0.1 || now < until - ahead - 0.1) {
            reset()
            scheduledFor = key
        }
        val from = if (scheduledUntil.isNaN()) now else scheduledUntil
        val horizon = now + ahead
        if (horizon <= from) return
        val monoNow = System.nanoTime()
        val exact = exactNow()
        val lead = options.soundLeadMs * 1_000_000L
        fun heard(t: Double) = monoNow + ((t - exact) / rate * 1e9).toLong()
        fun at(t: Double) = heard(t) - lead
        if (options.beatSound || options.beatVibration) {
            for ((t, bar) in cues.beatTimesIn(from, horizon, barStart = options.barStart)) {
                if (options.beatSound) clicks.schedule(at(t), if (bar) ClickPlayer.Sound.Accent else ClickPlayer.Sound.Tick)
                if (options.beatVibration) buzzer?.schedule(heard(t), if (bar) Buzzer.Kind.Accent else Buzzer.Kind.Beat)
            }
        }
        if (options.noteSound) for (t in cues.noteTimesIn(from, horizon)) clicks.schedule(at(t), ClickPlayer.Sound.Hit)
        if (options.noteVibration && buzzer != null) {
            noteVibrations.keys.removeAll { it < (now - 1.0) * 1000 }
            for (t in cues.noteTimesIn(from, horizon)) {
                val tag = Any()
                noteVibrations[msOf(t)] = tag
                buzzer.schedule(heard(t), Buzzer.Kind.Note, tag)
            }
        }
        scheduledUntil = horizon
    }

    private companion object {
        fun msOf(t: Double) = Math.round(t * 1000)

        /** Cues are scheduled this far ahead (song seconds at normal speed); more than any audio delay. */
        const val LOOKAHEAD = 0.6
    }
}
