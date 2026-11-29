package kiwi.ashley.nicole.beatstudio.core.project

/**
 * Moves project files saved before the app was renamed from Beat Composer to Beatstudio.
 *
 * Those files carry the old format ids. The decoders still accept them, and [migrate] rewrites a
 * file with the new id (and nothing else changed) so the app can save it back.
 */
object ProjectMigration {
    const val LEGACY_PROJECT_FORMAT = "beat-composer-project"
    const val LEGACY_VERSION_FORMAT = "beat-composer-version"

    private val RENAMES = mapOf(
        LEGACY_PROJECT_FORMAT to SongProject.FORMAT,
        LEGACY_VERSION_FORMAT to ProjectHistory.FORMAT,
    )

    /** True when [format] is a current or legacy id for [current]. */
    fun isFormat(format: Any?, current: String): Boolean = format == current || RENAMES[format] == current

    /**
     * The text of a `project.json` or version file with its legacy format ids replaced (a version
     * also holds the project settings, which carry their own id), or null when it needs no change.
     * Unknown fields are kept.
     */
    fun migrate(text: String): String? {
        val o = (try { Json.parse(text) } catch (e: Exception) { return null }) as? Map<*, *> ?: return null
        var changed = false
        fun renamed(m: Map<*, *>): Map<*, *> {
            val to = RENAMES[m["format"]] ?: return m
            changed = true
            return LinkedHashMap<Any?, Any?>(m).apply { put("format", to) }
        }
        val top = LinkedHashMap<Any?, Any?>(renamed(o))
        (top["settings"] as? Map<*, *>)?.let { top["settings"] = renamed(it) }
        return if (changed) Json.write(top) else null
    }
}
