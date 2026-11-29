package kiwi.ashley.nicole.beatstudio.core.moonscraper

/**
 * Converts Moonscraper ticks to Beatstar beats.
 *
 * Beatstar has a single BPM per song, so later tempo changes are flattened: each tick is
 * turned into real time with the full tempo map, then expressed in beats of the first BPM.
 * Before the first tempo marker the first BPM applies.
 */
class TempoMap(private val resolution: Int, tempos: List<TempoEvent>) {
    private val tempos: List<TempoEvent> = tempos.sortedBy { it.tick }.ifEmpty { listOf(TempoEvent(0, DEFAULT_BPM)) }

    val firstBpm: Double get() = tempos.first().bpm
    val hasTempoChanges: Boolean get() = tempos.map { it.bpm }.distinct().size > 1

    // Seconds at the start of each tempo segment.
    private val segmentStartSeconds: DoubleArray = DoubleArray(this.tempos.size).also { starts ->
        for (i in 1 until this.tempos.size) {
            val prev = this.tempos[i - 1]
            starts[i] = starts[i - 1] + ticksToSeconds(this.tempos[i].tick - prev.tick, prev.bpm)
        }
    }

    private fun ticksToSeconds(ticks: Long, bpm: Double) = ticks.toDouble() / resolution * 60.0 / bpm

    fun secondsAt(tick: Long): Double {
        var i = tempos.indexOfLast { it.tick <= tick }
        if (i < 0) i = 0
        val t = tempos[i]
        return segmentStartSeconds[i] + ticksToSeconds(tick - t.tick, t.bpm)
    }

    /** Beats at the first BPM. */
    fun beatAt(tick: Long): Double {
        if (!hasTempoChanges) return tick.toDouble() / resolution
        return secondsAt(tick) * firstBpm / 60.0
    }

    companion object {
        const val DEFAULT_BPM = 120.0
    }
}
