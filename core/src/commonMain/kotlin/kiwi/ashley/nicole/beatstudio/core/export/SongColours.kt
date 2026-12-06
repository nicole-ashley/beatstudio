package kiwi.ashley.nicole.beatstudio.core.export

import kiwi.ashley.nicole.beatstudio.core.project.Json
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A colour stop of a gradient: [colour] as 0xRRGGBB at [time] (0 to 1). */
data class ColourStop(val colour: Int, val time: Double)

/** The colours of one streak level (the mod's `StreakConfig` entries). */
data class StreakColours(val glow: Int, val perfectBar: Int, val vfx: Int, val invertPerfectBar: Boolean = false)

/**
 * A song's colours, as the mods read them from `config.json` in the song folder (`SongTemplate`).
 * Colours are 0xRRGGBB. The optional ones are written as "" when unset, like the community config editor does.
 */
data class SongColours(
    val base: Int,
    val dark: Int,
    /** The background behind the song: song select and menus. */
    val gradient: List<ColourStop>,
    val checkpointOutline: Int,
    /** The background while playing. */
    val gradientInGame: List<ColourStop>,
    /** One entry per streak level (the editor makes 4). */
    val streaks: List<StreakColours>,
    val trackIntensityGlow: Int? = null,
    val vfx: Int? = null,
    val vfxAlternative: Int? = null,
) {
    /** The `SongTemplate` object, without the title and artist (they come from the song). */
    /**
     * The same colours with exactly [levels] streak entries (3 for Normal, 4 for Hard, 5 for Extreme):
     * extra ones are dropped, missing ones repeat the last.
     */
    fun forLevels(levels: Int): SongColours {
        if (streaks.size == levels || streaks.isEmpty()) return this
        val out = streaks.take(levels).toMutableList()
        while (out.size < levels) out += out.last()
        return copy(streaks = out)
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "BaseColor" to hex(base),
        "DarkColor" to hex(dark),
        "ColorGradient" to gradient.map(::stopMap),
        "CheckpointOutlineColour" to hex(checkpointOutline),
        "ColorGradientInGame" to gradientInGame.map(::stopMap),
        "StreakConfig" to streaks.map {
            linkedMapOf("glowColor" to hex(it.glow), "perfectBarColor" to hex(it.perfectBar), "VFXColor" to hex(it.vfx), "invertPerfectBar" to if (it.invertPerfectBar) 1 else 0)
        },
        "TrackIntensityGlow" to (trackIntensityGlow?.let(::hex) ?: ""),
        "VFXColor" to (vfx?.let(::hex) ?: ""),
        "VFXAlternativeColor" to (vfxAlternative?.let(::hex) ?: ""),
    )

    /** The song folder's `config.json`. */
    fun configJson(title: String, artist: String): String =
        Json.write(linkedMapOf("SongTemplate" to LinkedHashMap(toMap()).apply { put("SongTitle", title); put("SongArtist", artist) }))

    companion object {
        /** A `config.json` with only the title and artist: the game uses its own colours. */
        fun plainConfigJson(title: String, artist: String): String =
            Json.write(linkedMapOf("SongTemplate" to linkedMapOf("SongTitle" to title, "SongArtist" to artist)))

        /** Reads a `config.json` (with its `SongTemplate`), or the bare template map; null if it holds no colours. */
        fun parseConfig(text: String): SongColours? {
            val root = Json.parse(text) as? Map<*, *> ?: return null
            return fromMap(root["SongTemplate"] as? Map<*, *> ?: root)
        }

        fun fromMap(m: Map<*, *>): SongColours? {
            val base = colour(m["BaseColor"]) ?: return null
            fun stops(key: String) = (m[key] as? List<*>).orEmpty().mapNotNull { s ->
                val o = s as? Map<*, *> ?: return@mapNotNull null
                ColourStop(colour(o["color"]) ?: return@mapNotNull null, (o["time"] as? Double ?: 0.0).coerceIn(0.0, 1.0))
            }
            val derived = fromBase(base)
            return SongColours(
                base = base,
                dark = colour(m["DarkColor"]) ?: derived.dark,
                gradient = stops("ColorGradient").ifEmpty { derived.gradient },
                checkpointOutline = colour(m["CheckpointOutlineColour"]) ?: derived.checkpointOutline,
                gradientInGame = stops("ColorGradientInGame").ifEmpty { derived.gradientInGame },
                streaks = (m["StreakConfig"] as? List<*>).orEmpty().mapNotNull { s ->
                    val o = s as? Map<*, *> ?: return@mapNotNull null
                    StreakColours(
                        colour(o["glowColor"]) ?: return@mapNotNull null,
                        colour(o["perfectBarColor"]) ?: return@mapNotNull null,
                        colour(o["VFXColor"]) ?: return@mapNotNull null,
                        (o["invertPerfectBar"] as? Double ?: 0.0) != 0.0,
                    )
                }.ifEmpty { derived.streaks },
                trackIntensityGlow = colour(m["TrackIntensityGlow"]),
                vfx = colour(m["VFXColor"]),
                vfxAlternative = colour(m["VFXAlternativeColor"]),
            )
        }

        /** A full set of colours made from one [base] colour: lighter for the menus, deeper while playing. */
        fun fromBase(base: Int): SongColours {
            val light = mix(base, 0xFFFFFF, 0.45)
            val mid = mix(base, 0xFFFFFF, 0.2)
            val deep = mix(base, 0x000000, 0.3)
            val darkest = mix(base, 0x000000, 0.55)
            return SongColours(
                base = base,
                dark = deep,
                gradient = listOf(ColourStop(light, 0.0), ColourStop(mid, 0.5), ColourStop(deep, 1.0)),
                checkpointOutline = mix(base, 0xFFFFFF, 0.6),
                gradientInGame = listOf(ColourStop(deep, 0.0), ColourStop(base, 0.5), ColourStop(darkest, 1.0)),
                streaks = listOf(0.0, 0.2, 0.4, 0.6, 0.8).map { t ->
                    val glow = mix(base, 0xFFFFFF, 0.15 + 0.5 * t)
                    StreakColours(glow = glow, perfectBar = mix(base, 0xFFFFFF, 0.6 + 0.3 * t), vfx = mix(base, 0xFFFFFF, 0.3 + 0.4 * t))
                },
            )
        }

        fun hex(c: Int): String = kiwi.ashley.nicole.beatstudio.core.hex(c and 0xFFFFFF, 6)

        /** "rrggbb" or "#rrggbb" (any case); null for "" or anything else. */
        fun colour(v: Any?): Int? {
            val s = (v as? String)?.trim()?.removePrefix("#") ?: return null
            if (s.length != 6 || !s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
            return s.toInt(16)
        }

        /** [a] moved [t] (0 to 1) of the way to [b]. */
        fun mix(a: Int, b: Int, t: Double): Int {
            fun ch(c: Int, shift: Int) = (c shr shift) and 0xFF
            fun one(shift: Int) = max(0, min(255, (ch(a, shift) + (ch(b, shift) - ch(a, shift)) * t).roundToInt()))
            return (one(16) shl 16) or (one(8) shl 8) or one(0)
        }

        private fun stopMap(s: ColourStop) = linkedMapOf("color" to hex(s.colour), "time" to s.time)
    }
}
