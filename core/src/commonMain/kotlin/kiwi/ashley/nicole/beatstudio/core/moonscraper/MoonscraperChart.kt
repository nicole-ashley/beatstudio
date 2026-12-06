package kiwi.ashley.nicole.beatstudio.core.moonscraper

/** A tempo marker. [bpm] is in beats per minute (the file stores bpm × 1000). */
data class TempoEvent(val tick: Long, val bpm: Double)

/** A text event, global ([Events]) or local to a track. */
data class TextEvent(val tick: Long, val text: String)

/** A note line `N <fret> <length>`. */
data class TrackNote(val tick: Long, val fret: Int, val length: Long)

data class Track(val notes: List<TrackNote>, val events: List<TextEvent>)

/**
 * The parts of a Moonscraper / Clone Hero `.chart` file that Beatstar charts use.
 *
 * The format is a list of `[Section]` blocks with `key = value` lines; see
 * https://thenathannator.github.io/GuitarGame_ChartFormats for the general format.
 */
data class MoonscraperChart(
    val song: Map<String, String>,
    val resolution: Int,
    val tempos: List<TempoEvent>,
    val globalEvents: List<TextEvent>,
    val tracks: Map<String, Track>,
) {
    companion object {
        const val DEFAULT_RESOLUTION = 192
        const val EXPERT_SINGLE = "ExpertSingle"

        fun parse(text: String): MoonscraperChart {
            val blocks = parseBlocks(text)
            val song = blocks["Song"].orEmpty().associate { (k, v) -> k to v.trim().removeSurrounding("\"") }
            val resolution = song["Resolution"]?.toIntOrNull()?.takeIf { it > 0 }
                ?: throw ChartParseException("Missing or invalid Resolution in [Song]")

            val tempos = blocks["SyncTrack"].orEmpty().mapNotNull { (k, v) ->
                val parts = v.trim().split(WHITESPACE)
                val tick = k.toLongOrNull() ?: return@mapNotNull null
                if (parts.size >= 2 && parts[0] == "B") {
                    val milli = parts[1].toLongOrNull() ?: throw ChartParseException("Bad BPM value '$v' at tick $tick")
                    TempoEvent(tick, milli / 1000.0)
                } else null
            }.sortedBy { it.tick }

            val globalEvents = blocks["Events"].orEmpty().mapNotNull { (k, v) -> parseTextEvent(k, v) }

            val tracks = blocks.filterKeys { it !in setOf("Song", "SyncTrack", "Events") }.mapValues { (_, lines) ->
                val notes = mutableListOf<TrackNote>()
                val events = mutableListOf<TextEvent>()
                for ((k, v) in lines) {
                    val tick = k.toLongOrNull() ?: continue
                    val parts = v.trim().split(WHITESPACE)
                    when (parts.firstOrNull()) {
                        "N" -> if (parts.size >= 3) {
                            val fret = parts[1].toIntOrNull()
                            val length = parts[2].toLongOrNull()
                            if (fret != null && length != null) notes += TrackNote(tick, fret, length)
                        }
                        "E" -> parseTextEvent(k, v)?.let { events += it }
                    }
                }
                Track(notes.sortedBy { it.tick }, events.sortedBy { it.tick })
            }
            return MoonscraperChart(song, resolution, tempos, globalEvents, tracks)
        }

        private val WHITESPACE = Regex("\\s+")

        private fun parseTextEvent(key: String, value: String): TextEvent? {
            val tick = key.toLongOrNull() ?: return null
            val v = value.trim()
            if (!v.startsWith("E")) return null
            return TextEvent(tick, v.substring(1).trim().removeSurrounding("\""))
        }

        /** Splits the file into named blocks of (key, value) pairs, keeping line order. */
        private fun parseBlocks(text: String): Map<String, List<Pair<String, String>>> {
            val result = linkedMapOf<String, MutableList<Pair<String, String>>>()
            var current: MutableList<Pair<String, String>>? = null
            for (raw in text.removePrefix("﻿").lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() || line == "{" -> Unit
                    line == "}" -> current = null
                    line.startsWith("[") && line.endsWith("]") -> {
                        current = result.getOrPut(line.substring(1, line.length - 1)) { mutableListOf() }
                    }
                    current != null -> {
                        val eq = line.indexOf('=')
                        if (eq > 0) current += line.substring(0, eq).trim() to line.substring(eq + 1).trim()
                    }
                }
            }
            return result
        }
    }
}

class ChartParseException(message: String) : RuntimeException(message)
