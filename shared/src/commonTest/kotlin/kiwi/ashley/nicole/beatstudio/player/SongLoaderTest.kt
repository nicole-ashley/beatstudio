package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.audio.AudioFileKind
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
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

    @Test
    fun aWemInAnUnknownCodecIsRefusedInABundleAndPlayedAsItIsAlone() {
        // MP3 in a RIFF wrapper (format tag 0x55): no Wwise codec this app converts.
        val wem = PcmWem.build(ByteArray(400), channels = 2, sampleRate = 48000).also { it[20] = 0x55; it[21] = 0 }
        val alone = files.put("Music/odd.wem", wem)
        assertEquals(alone, loader.prepareAudio(alone))
        val bundle = files.put("Music/odd.bundle", WwiseBank.writeBundle(wem))
        val e = assertFailsWith<IllegalArgumentException> { loader.prepareAudio(bundle) }
        assertTrue(e.message!!.startsWith("Unsupported .wem codec"))
    }

    private val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart
    private val folder = DocRef("mem:/Songs/My song")

    private fun songFolder(info: String? = null, config: String? = null, audio: Boolean = false) {
        files.put("Songs/My song/chart.bundle", ChartBundle.write(chart))
        info?.let { files.put("Songs/My song/info.json", it.encodeToByteArray()) }
        config?.let { files.put("Songs/My song/config.json", it.encodeToByteArray()) }
        if (audio) files.put("Songs/My song/audio.bundle", ByteArray(4))
    }

    @Test
    fun aSongFolderWithoutInfoNeedsItsTempo() {
        songFolder(config = "{ not json", audio = true)
        val loaded = loader.loadSongFolder(folder)
        assertEquals("My song", loaded.sourceName)
        assertEquals(chart.notes, loaded.chart.notes)
        assertNull(loaded.bpm)
        assertNull(loaded.offsetSeconds)
        assertTrue(loaded.needsTempo)
        assertTrue(loaded.offsetBakedIn)
        assertNull(loaded.song.colours)
        assertEquals(DocRef("mem:/Songs/My song/audio.bundle"), loaded.audioBundle)
    }

    @Test
    fun aGameSongFolderStartsOnBeatZero() {
        songFolder(info = """{"title": "Song", "artist": "Band", "bpm": 120, "maxScore": 5000}""")
        val loaded = loader.loadSongFolder(folder)
        assertEquals(120.0, loaded.bpm)
        assertEquals(0.0, loaded.offsetSeconds)
        assertEquals(5000, loaded.maxScore)
        assertEquals("Song", loaded.song.title)
        assertEquals("Band", loaded.song.artist)
        assertNull(loaded.audioBundle)
    }

    @Test
    fun anExportedSongFolderGetsItsNotesMovedBackByTheOffset() {
        songFolder(info = """{"bpm": 120, "offset": 0.5}""")
        val loaded = loader.loadSongFolder(folder)
        assertEquals(chart.notes.map { it.startBeat - 1.0 }, loaded.chart.notes.map { it.startBeat })
        assertEquals(0.5, loaded.offsetSeconds)
        assertFalse(loaded.offsetBakedIn)
    }

    @Test
    fun aFolderWithoutAChartIsRefused() {
        files.put("Songs/My song/info.json", "{}".encodeToByteArray())
        assertFailsWith<IllegalStateException> { loader.loadSongFolder(folder) }
    }

    @Test
    fun rawChartBytesLoadAsAChart() {
        val ref = files.put("Charts/508.bytes", ChartProto.encode(chart))
        val loaded = loader.loadChart(ref)
        assertEquals(chart.notes, loaded.chart.notes)
        assertNull(loaded.bpm)
        assertFalse(loaded.offsetBakedIn)
    }

    @Test
    fun aPlainWavIsPlayedAsItIs() {
        val wav = files.put("Music/song.wav", PcmWem.build(ByteArray(400), channels = 2, sampleRate = 48000).also { it[20] = 1; it[21] = 0 })
        assertEquals(wav, loader.prepareAudio(wav))
    }
}
