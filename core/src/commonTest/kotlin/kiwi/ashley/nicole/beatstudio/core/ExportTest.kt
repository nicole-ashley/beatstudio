package kiwi.ashley.nicole.beatstudio.core

import kotlin.math.roundToLong
import kotlin.test.assertNull
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.export.ExportException
import kiwi.ashley.nicole.beatstudio.core.export.SongDetails
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class ExportTest {
    private fun chart(notes: List<Note>, sections: List<Double> = listOf(16.0)) = BeatstarChart(
        BeatstarChart.CUSTOM_ID, BeatstarChart.CUSTOM_INTERACTIONS_ID, notes, sections,
        perfectSizes = listOf(TimedMultiplier(null, 1.0)), speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(8.0, 0.7)),
        effects = emptyList(),
    )

    private val details = SongDetails("My \"song\"", "Me", 4321, Difficulty.Hard)

    @Test
    fun `audio offset moves every position so notes keep their song time`() {
        val c = chart(listOf(Note.Tap(1.0, 1), Note.Hold(NotePoint(2.0, 2), NotePoint(3.0, 2)), Note.Rail(listOf(NotePoint(4.0, 1), NotePoint(5.0, 3)))))
        val bpm = 120.0
        val offset = 0.25
        val aligned = SongExport.alignToAudio(c, bpm, offset)
        val before = SongTiming(bpm, offset)
        val after = SongTiming(bpm, 0.0)
        c.notes.zip(aligned.notes).forEach { (a, b) ->
            assertEquals(before.secondsAt(a.startBeat), after.secondsAt(b.startBeat), 1e-9)
            assertEquals(before.secondsAt(a.endBeat), after.secondsAt(b.endBeat), 1e-9)
        }
        assertEquals(16.5, aligned.sections.single(), 1e-9)
        assertEquals(null, aligned.speeds[0].beat)
        assertEquals(8.5, aligned.speeds[1].beat!!, 1e-9)
    }

    @Test
    fun `tempo changes keep note times when flattened`() {
        // tempo-change.chart has several BPMs; every note must stay at its time in the song.
        val parsed = kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperChart.parse(TestResources.text("charts/tempo-change.chart"))
        val result = MoonscraperConverter.convert(parsed)
        val tempo = kiwi.ashley.nicole.beatstudio.core.moonscraper.TempoMap(parsed.resolution, parsed.tempos)
        val timing = SongTiming(result.bpm)
        val ticks = parsed.tracks.getValue("ExpertSingle").notes.filter { it.fret in 0..2 }.map { it.tick }.distinct().sorted()
        val starts = result.chart.notes.map { it.startBeat }.distinct().sorted()
        assertEquals(ticks.size, starts.size)
        ticks.zip(starts).forEach { (tick, beat) -> assertEquals(tempo.secondsAt(tick), timing.secondsAt(beat), 1e-6) }
    }

    @Test
    fun `negative note times stop the export`() {
        val c = chart(listOf(Note.Tap(0.0, 1)))
        assertFailsWith<ExportException> {
            SongExport.build(c, 120.0, -0.5, details, WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100)), null)
        }
    }

    @Test
    fun `max score follows the steps of each difficulty`() {
        fun taps(n: Int) = chart(List(n) { Note.Tap(it.toDouble(), 1) })
        assertEquals(10 * 250, SongExport.maxScore(taps(10), Difficulty.Normal))
        assertEquals(10 * 250 + 15 * 500, SongExport.maxScore(taps(25), Difficulty.Normal))
        assertEquals(2500 + 7500 + 75 * 750, SongExport.maxScore(taps(100), Difficulty.Normal))
        assertEquals(2500 + 7500 + 25 * 750 + 50 * 1000, SongExport.maxScore(taps(100), Difficulty.Hard))
        assertEquals(2500 + 7500 + 25 * 750 + 50 * 1000 + 20 * 1250, SongExport.maxScore(taps(120), Difficulty.Extreme))
        // A hold from beat 0.5 to 3.0 crosses beat lines 1, 2 and 3. With an end swipe it counts as
        // two notes and loses one crossed beat.
        val hold = Note.Hold(NotePoint(0.5, 1), NotePoint(3.0, 1))
        assertEquals(250 + 3 * 50, SongExport.maxScore(chart(listOf(hold)), Difficulty.Normal))
        assertEquals(500 + 2 * 50, SongExport.maxScore(chart(listOf(hold.copy(swipe = Swipe.Up))), Difficulty.Normal))
    }

    @Test
    fun `builds a song folder the app can read again`() {
        val c = MoonscraperConverter.convert(TestResources.text("charts/basic.chart")).chart
        val pcm = ByteArray(44100 * 4) { (it % 7).toByte() }
        val audio = WwiseBank.writeBundle(PcmWem.build(pcm, 2, 44100))
        val folder = SongExport.build(c, 128.0, 0.0, details, audio, null)
        assertEquals(setOf("info.json", "chart.bundle", "audio.bundle", "config.json"), folder.files.keys)
        // No colours: the config.json holds none, so the game uses its own.
        assertNull(SongColours.parseConfig(folder.files.getValue("config.json").decodeToString()))
        assertTrue(folder.warnings.any { it.contains("artwork") })
        assertEquals(c.notes, ChartBundle.readChart(folder.files.getValue("chart.bundle")).notes)
        val wem = SoundBank.extractWem(folder.files.getValue("audio.bundle"))
        assertEquals("PCM", WwiseBank.codecName(wem))
        assertContentEquals(pcm, wem.copyOfRange(wem.size - pcm.size, wem.size))

        val info = folder.files.getValue("info.json").decodeToString()
        assertTrue(info.contains("\"title\": \"My \\\"song\\\"\""), info)
        assertTrue(info.contains("\"id\": 4321"), info)
        assertTrue(info.contains("\"difficulty\": 3"), info)
        assertTrue(info.contains("\"bpm\": 128,"), info)
        assertTrue(info.contains("\"sections\": ${c.sections.size},"), info)
        assertTrue(info.contains("\"numLanes\": 3,"), info)
        assertTrue(info.contains("\"version\": 2"), info)
    }

    @Test
    fun `PCM wem has Wwise's extended fmt chunk`() {
        val wem = PcmWem.build(ByteArray(16), 2, 48000)
        assertEquals("RIFF", wem.decodeToString(0, 4))
        assertEquals(0xFFFE, (wem[20].toInt() and 0xff) or ((wem[21].toInt() and 0xff) shl 8))
        assertEquals(0x3102, (wem[40].toInt() and 0xff) or ((wem[41].toInt() and 0xff) shl 8))
        assertEquals(16, wem.size - 52)
    }

    @Test
    fun `folder names are safe`() {
        assertEquals("A_C_DC_-_Back_In_Black_4321", SongExport.folderName(SongDetails("Back In Black", "A/C DC", 4321, Difficulty.Normal)))
    }

    @Test
    fun `a chart without stage ends gets one on its last note`() {
        val c = chart(listOf(Note.Tap(1.0, 1), Note.Hold(NotePoint(5.0, 2), NotePoint(8.0, 2))), sections = emptyList())
        assertEquals(listOf(8.0), SongExport.withSongEnd(c).sections)
        val audio = WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100))
        val folder = SongExport.build(c, 120.0, 0.0, details, audio, null)
        assertEquals(listOf(8.0), ChartBundle.readChart(folder.files.getValue("chart.bundle")).sections)
        // One stage from the start: one speed and one perfect size.
        val one = SongExport.withDefaultTimelines(c, Difficulty.Hard)
        assertEquals(listOf(null), one.speeds.map { it.beat })
    }

    @Test
    fun `the song ends on the last note unless a stage end is placed there or later`() {
        val notes = listOf(Note.Tap(1.0, 1), Note.Hold(NotePoint(5.0, 2), NotePoint(10.0, 2)))
        // A placed last stage end on or after the last note is kept.
        assertEquals(listOf(4.0, 16.0), SongExport.withSongEnd(chart(notes, sections = listOf(4.0, 16.0))).sections)
        assertEquals(listOf(4.0, 10.0), SongExport.withSongEnd(chart(notes, sections = listOf(4.0, 10.0))).sections)
        // Without one, a stage end goes on the end of the last note.
        assertEquals(listOf(4.0, 10.0), SongExport.withSongEnd(chart(notes, sections = listOf(4.0))).sections)
        // Five stages is the most: the fifth is the last stage end, wherever it is.
        val five = listOf(1.0, 2.0, 3.0, 4.0, 8.0)
        assertEquals(five, SongExport.withSongEnd(chart(notes, sections = five)).sections)
        // The exported chart ends on its last note, after the offset moved it.
        val audio = WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100))
        val folder = SongExport.build(chart(notes, sections = listOf(4.0)), 120.0, 0.25, details, audio, null)
        assertEquals(listOf(4.5, 10.5), ChartBundle.readChart(folder.files.getValue("chart.bundle")).sections.map { it })
    }

    @Test
    fun `default timelines follow the stages`() {
        val c = chart(listOf(Note.Tap(1.0, 1)), sections = listOf(8.0, 16.0, 24.0))
        val d = SongExport.withDefaultTimelines(c, Difficulty.Extreme)
        assertEquals(listOf(null, 8.0, 16.0), d.speeds.map { it.beat })
        assertEquals(listOf(0.6, 0.55, 0.5), d.speeds.map { it.multiplier })
        assertEquals(Difficulty.Extreme, SongExport.defaultTimelinesOf(d))
        assertEquals(null, SongExport.defaultTimelinesOf(c))
    }

    @Test
    fun `Deluxe charts are written as Promode and diagonal swipes ask for it`() {
        val c = chart(listOf(Note.Tap(1.0, 1, Swipe.UpLeft)))
        val audio = WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100))
        val regular = SongExport.build(c, 120.0, 0.0, details, audio, null)
        assertTrue(regular.warnings.any { it.contains("Deluxe") })
        val deluxe = SongExport.build(c, 120.0, 0.0, details.copy(type = SongDetails.TYPE_DELUXE), audio, null)
        assertTrue(deluxe.warnings.none { it.contains("Deluxe") })
        assertTrue(deluxe.files.getValue("info.json").decodeToString().contains("\"type\": \"Promode\""))
        assertEquals(Swipe.UpLeft, ChartBundle.readChart(deluxe.files.getValue("chart.bundle")).notes.single().swipe)
    }

    @Test
    fun `rails need a Deluxe chart`() {
        val rail = Note.Rail(listOf(NotePoint(1.0, 1), NotePoint(2.0, 2)))
        val c = chart(listOf(rail))
        assertTrue(SongExport.needsDeluxe(c))
        assertFalse(SongExport.needsDeluxe(chart(listOf(Note.Tap(1.0, 1)))))
        val audio = WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100))
        assertTrue(SongExport.build(c, 120.0, 0.0, details, audio, null).warnings.any { it.contains("rails") })
        val deluxe = SongExport.build(c, 120.0, 0.0, details.copy(type = SongDetails.TYPE_DELUXE), audio, null)
        assertTrue(deluxe.warnings.none { it.contains("Deluxe") })
    }

    @Test
    fun `a PCM wem from an exported audio bundle turns back into a plain WAV`() {
        val pcm = ByteArray(400) { it.toByte() }
        val bundle = WwiseBank.writeBundle(PcmWem.build(pcm, 2, 48000))
        val wav = PcmWem.toWav(SoundBank.extractWem(bundle))!!
        assertEquals(44 + 400, wav.size)
        assertEquals("RIFF", wav.decodeToString(0, 4))
        assertEquals(1, wav[20].toInt()) // plain PCM, not extensible
        assertEquals(2, wav[22].toInt())
        assertContentEquals(pcm, wav.copyOfRange(44, wav.size))
        val vorbisLike = PcmWem.build(pcm, 2, 48000).also { it[20] = 0xff.toByte(); it[21] = 0xff.toByte() }
        assertEquals(null, PcmWem.toWav(vorbisLike))
    }

    @Test
    fun `an offset goes into the audio as whole beats and silence`() {
        // 120 BPM, beat 0 at 0.134 s: notes move by 1 beat, 0.366 s of silence in front.
        val (beats, silence) = SongExport.wholeBeatAlignment(120.0, 0.134)
        assertEquals(1, beats)
        assertEquals(0.366, silence, 1e-9)
        assertEquals(0 to 0.3, SongExport.wholeBeatAlignment(120.0, -0.3).let { it.first to (it.second * 1000).roundToLong() / 1000.0 })
        assertEquals(100 * 2 * 2, SongExport.padPcm(ByteArray(0), 2, 1000, 0.1).size)

        val c = chart(listOf(Note.Tap(2.0, 1)))
        val audio = WwiseBank.writeBundle(PcmWem.build(ByteArray(8), 2, 44100))
        val padded = SongExport.build(c, 120.0, 0.134, details, audio, null, audioAligned = true)
        assertEquals(3.0, ChartBundle.readChart(padded.files.getValue("chart.bundle")).notes.single().startBeat, 1e-6)
        assertFalse(padded.files.getValue("info.json").decodeToString().contains("offset"))

        val moved = SongExport.build(c, 120.0, 0.134, details, audio, null)
        assertEquals(2.268, ChartBundle.readChart(moved.files.getValue("chart.bundle")).notes.single().startBeat, 1e-5)
        assertTrue(moved.files.getValue("info.json").decodeToString().contains("\"offset\": 0.134"))
    }
}
