package kiwi.ashley.nicole.beatstudio.platform

/**
 * Files the app keeps for itself and can make again: converted audio, covers read from tags.
 * Each [folder] is separate. Blocking: call off the main thread.
 */
interface FileCache {
    /** The file in [folder] whose name without its extension is [stem], marked as just used; or null. */
    fun find(folder: String, stem: String): DocRef?

    /**
     * Keeps [bytes] as [name] in [folder], whole or not at all, then removes all but the [keep]
     * most recently used files there.
     */
    fun put(folder: String, name: String, bytes: ByteArray, keep: Int = Int.MAX_VALUE): DocRef
}
