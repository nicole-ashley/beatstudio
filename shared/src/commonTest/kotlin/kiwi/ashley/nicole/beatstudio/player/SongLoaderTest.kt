package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.AudioFileKind
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.testing.FakeFileCache
import kiwi.ashley.nicole.beatstudio.testing.FakeFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SongLoaderTest {
    private val files = FakeFiles()
    private val cache = FakeFileCache(files)
    private val loader = SongLoader(files, cache)

    @Test
    fun loadsAMoonscraperChart() {
        val ref = files.put("Charts/song.chart", TestCharts.BASIC.encodeToByteArray())
        val loaded = loader.loadChart(ref)
        assertEquals("song.chart", loaded.sourceName)
        assertEquals(120.0, loaded.bpm)
        assertEquals(0.0, loaded.offsetSeconds)
        assertEquals("Test Song", loaded.song.title)
        assertEquals("Test Artist", loaded.song.artist)
        assertEquals(4, loaded.chart.notes.size)
    }

    @Test
    fun playsOrdinaryAudioAsItIs() {
        val mp3 = files.put("Music/song.mp3", byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0, 0, 0, 0))
        assertEquals(mp3, loader.prepareAudio(mp3))
    }

    @Test
    fun convertsAWemOnceAndKeepsTheLatestConversions() {
        val wems = (0 until 14).map { i ->
            files.put("Music/$i.wem", PcmWem.build(ByteArray(400) { (it * (i + 1)).toByte() }, channels = 2, sampleRate = 48000))
        }
        val first = loader.prepareAudio(wems[0])
        assertNotEquals(wems[0], first)
        val wav = files.bytes(first)
        assertEquals(AudioFileKind.Riff, AudioFileKind.of(wav))
        // The format tag of a plain WAV: PCM.
        assertEquals(1, wav[20].toInt())
        assertEquals(first, loader.prepareAudio(wems[0]))
        for (wem in wems.drop(1)) loader.prepareAudio(wem)
        assertEquals(12, cache.names("audio").size)
        assertTrue(first.toString().substringAfterLast('/') !in cache.names("audio"))
    }
}
