package kiwi.ashley.nicole.beatstudio.core.moonscraper

import kiwi.ashley.nicole.beatstudio.core.fixed
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Effects
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kotlin.math.roundToLong

/** What goes into the `[Song]` block. */
data class SongMeta(
    val name: String? = null,
    val artist: String? = null,
    /** Seconds; positive delays the notes against the audio (the player's audio offset). */
    val offsetSeconds: Double = 0.0,
)

/**
 * Writes a Beatstar chart as a Moonscraper `.chart`, using the same conventions that
 * [MoonscraperConverter] reads (with [RailMode.StartLane]), so a chart survives a round trip.
 *
 * Beats become ticks at [resolution] ticks per beat, rounded to the nearest tick. [tempoChanges]
 * become BPM markers after the first one (the chart's beats must follow them, as in the app).
 */
object MoonscraperWriter {
    fun write(
        chart: BeatstarChart,
        bpm: Double,
        meta: SongMeta = SongMeta(),
        resolution: Int = MoonscraperChart.DEFAULT_RESOLUTION,
        tempoChanges: List<TempoChange> = emptyList(),
    ): String {
        fun tick(beat: Double): Long = (beat * resolution).roundToLong()
        fun quote(s: String) = "\"" + s.replace("\"", "'") + "\""

        val out = StringBuilder()
        fun block(name: String, lines: List<String>) {
            out.append('[').append(name).append("]\n{\n")
            for (line in lines) out.append("  ").append(line).append('\n')
            out.append("}\n")
        }

        val song = buildList {
            meta.name?.let { add("Name = ${quote(it)}") }
            meta.artist?.let { add("Artist = ${quote(it)}") }
            add("Offset = ${formatNumber(meta.offsetSeconds)}")
            add("Resolution = $resolution")
        }
        block("Song", song)
        fun milli(v: Double) = (v * 1000).roundToLong()
        val sync = arrayListOf("0 = TS 4", "0 = B ${milli(bpm)}")
        for (c in tempoChanges.sortedBy { it.beat }) {
            val t = tick(c.beat)
            if (t > 0) sync += "$t = B ${milli(c.bpm)}"
        }
        block("SyncTrack", sync)

        // Global events: sections, then effects (sorted by tick, keeping that order on ties).
        val global = ArrayList<Pair<Long, String>>()
        chart.sections.forEachIndexed { i, beat -> global += tick(beat) to "E ${quote("section stage${i + 1}")}" }
        for (e in chart.effects) for (id in e.effectIds) {
            val name = Effects.name(id) ?: continue
            global += tick(e.beat) to "E ${quote(name)}"
        }
        block("Events", global.sortedBy { it.first }.map { (t, v) -> "$t = $v" })

        // Track: notes as N lines; everything else as comma-separated tokens in local events.
        val noteLines = ArrayList<Pair<Long, String>>()
        val tokens = HashMap<Long, MutableList<String>>()
        fun token(t: Long, s: String) { tokens.getOrPut(t) { mutableListOf() } += s }

        for (m in chart.speeds) token(m.beat?.let(::tick) ?: 0L, "s" + percent(m.multiplier))
        for (m in chart.perfectSizes) token(m.beat?.let(::tick) ?: 0L, "p" + percent(m.multiplier))

        for (note in chart.notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))) {
            val start = tick(note.startBeat)
            val length = tick(note.endBeat) - start
            if (note.lane in 1..5) noteLines += start to "N ${note.lane - 1} $length"
            else token(start, "n${note.lane}" + if (length > 0) "+$length" else "")
            note.size?.let { token(start, "/${it.protoValue}") }
            when (note) {
                is Note.Tap -> note.swipe?.let { token(start, it.code + note.lane) }
                is Note.Hold -> note.swipe?.let { token(start + length, it.code + note.end.lane) }
                is Note.Rail -> {
                    for (p in note.points.drop(1)) token(tick(p.beat), "h${note.lane}>${p.lane}")
                    note.swipe?.let { token(start + length, it.code + note.points.last().lane) }
                }
            }
        }

        val track = ArrayList<Pair<Long, String>>()
        track += noteLines
        for ((t, list) in tokens.entries.sortedBy { it.key }) track += t to "E " + list.joinToString(",")
        // Stable sort: notes before events on the same tick.
        block(MoonscraperChart.EXPERT_SINGLE, track.sortedBy { it.first }.map { (t, v) -> "$t = $v" })
        return out.toString()
    }

    /** Multiplier as hundredths, at least 3 digits: 0.5 → "050". */
    private fun percent(m: Double): String = (m * 100).roundToLong().toString().padStart(3, '0')

    private fun formatNumber(v: Double): String = if (v == 0.0) "0" else fixed(v, 3)
}
