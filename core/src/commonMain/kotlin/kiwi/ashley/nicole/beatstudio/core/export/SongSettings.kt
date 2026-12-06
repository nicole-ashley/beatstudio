package kiwi.ashley.nicole.beatstudio.core.export

import kiwi.ashley.nicole.beatstudio.core.model.Difficulty

/**
 * The song's details apart from its notes and tempo, as projects, loaded charts, info.json and
 * the export all carry them. Null means not known (or the default).
 */
data class SongSettings(
    val title: String? = null,
    val artist: String? = null,
    val difficulty: Difficulty? = null,
    /** Deluxe chart (diagonal swipes, rails); info.json type `Promode`. */
    val deluxe: Boolean? = null,
    /** The song's id in the game, so the next export updates the same song. */
    val songId: Int? = null,
    /** The song's colours (the song folder's `config.json`), or null for the game's defaults. */
    val colours: SongColours? = null,
) {
    /** These settings, with [fallback]'s for those not known here. */
    fun or(fallback: SongSettings): SongSettings = SongSettings(
        title = title ?: fallback.title,
        artist = artist ?: fallback.artist,
        difficulty = difficulty ?: fallback.difficulty,
        deluxe = deluxe ?: fallback.deluxe,
        songId = songId ?: fallback.songId,
        colours = colours ?: fallback.colours,
    )
}
