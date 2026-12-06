package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.platform.FileCache
import kiwi.ashley.nicole.beatstudio.platform.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What every [FileCache] must do. Its files are read through [files]. */
abstract class FileCacheContract {
    /** A new, empty cache for each test. */
    protected abstract val cache: FileCache
    protected abstract val files: Files

    /** Lets the clock move on between two uses, for caches that order files by time. */
    protected open fun tick() {}

    @Test
    fun filesAreFoundByTheirNameWithoutExtension() {
        assertNull(cache.find("covers", "abc"))
        val ref = cache.put("covers", "abc.png", "png".encodeToByteArray())
        assertEquals("png", files.readText(ref))
        assertEquals("png", files.readText(assertNotNull(cache.find("covers", "abc"))))
        assertNull(cache.find("audio", "abc"))
    }

    @Test
    fun puttingAgainReplacesTheFile() {
        cache.put("audio", "song.wav", "old".encodeToByteArray())
        cache.put("audio", "song.wav", "new".encodeToByteArray())
        assertEquals("new", files.readText(assertNotNull(cache.find("audio", "song"))))
    }

    @Test
    fun theLeastRecentlyUsedFilesGoFirst() {
        cache.put("audio", "a.wav", "a".encodeToByteArray(), keep = 2)
        tick()
        cache.put("audio", "b.wav", "b".encodeToByteArray(), keep = 2)
        tick()
        // Using a makes b the oldest.
        assertNotNull(cache.find("audio", "a"))
        tick()
        cache.put("audio", "c.wav", "c".encodeToByteArray(), keep = 2)
        assertNotNull(cache.find("audio", "a"))
        assertNull(cache.find("audio", "b"))
        assertNotNull(cache.find("audio", "c"))
    }
}
