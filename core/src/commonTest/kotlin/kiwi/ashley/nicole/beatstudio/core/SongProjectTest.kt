package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.core.project.EditorState
import kiwi.ashley.nicole.beatstudio.core.project.Json
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.SongProject
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertFailsWith

class SongProjectTest {
    private val chart = BeatstarChart(
        id = 508,
        interactionsId = "77-1",
        notes = listOf(
            Note.Tap(1.0 / 3, 1),
            Note.Tap(5.0, 3, Swipe.UpLeft, NoteSize.SameAsNext),
            Note.Hold(NotePoint(6.0, 2), NotePoint(8.125, 2), swipe = Swipe.Down),
            Note.Rail(listOf(NotePoint(8.0, 1), NotePoint(9.0, 2), NotePoint(9.1, 5)), swipe = Swipe.Right, size = NoteSize.SameAsPrevious),
        ),
        sections = listOf(10.0, 20.5),
        perfectSizes = listOf(TimedMultiplier(null, 1.0)),
        speeds = listOf(TimedMultiplier(null, 0.8), TimedMultiplier(8.0, 0.55)),
        effects = listOf(EffectEvent(2.0, listOf(1, 14))),
    )

    @Test
    fun `chart survives a round trip exactly`() {
        val back = SongProject.decodeChart(SongProject.encodeChart(chart))
        assertEquals(chart, back)
        // Beats that a float would round stay exact.
        assertEquals(1.0 / 3, (back.notes[0] as Note.Tap).beat)
    }

    @Test
    fun `empty chart survives a round trip`() {
        val empty = BeatstarChart(1, "x", emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(empty, SongProject.decodeChart(SongProject.encodeChart(empty)))
    }

    @Test
    fun `settings survive a round trip`() {
        val s = ProjectSettings(
            song = SongSettings(
                title = "Song \"with\" quotes\nand é",
                artist = "Someone",
                difficulty = Difficulty.Hard,
                deluxe = true,
                songId = 123456,
            ),
            bpm = 128.5,
            offsetSeconds = -0.042,
            tempoChanges = listOf(TempoChange(64.0, 140.0)),
            tempoConfirmed = false,
            barStartBeat = 3,
            music = ProjectFile("music.mp3", "My song.mp3"),
            artwork = ProjectFile("artwork.png", "cover.png"),
            useDefaultTimelines = false,
            editor = EditorState(
                positionSeconds = 61.25, mode = "Edit", snap = "Eighth", tool = "Hold", editScale = 3.0,
                scrollScale = 2.4, rate = 0.75, metronome = true, hitSounds = false,
            ),
        )
        assertEquals(s, SongProject.decodeSettings(SongProject.encodeSettings(s)))
    }

    @Test
    fun `missing and unknown fields fall back to defaults`() {
        val s = SongProject.decodeSettings("""{"bpm": 100, "future": {"x": [1, 2]}, "difficulty": "Impossible", "barStartBeat": 6}""")
        assertEquals(100.0, s.bpm)
        assertNull(s.song.difficulty)
        assertEquals(2, s.barStartBeat)
        assertEquals(EditorState(), s.editor)
        assertTrue(s.tempoConfirmed)
    }

    @Test
    fun `file names must stay inside the project folder`() {
        val s = SongProject.decodeSettings("""{"music": {"file": "../secret.mp3"}, "artwork": {"file": "artwork.jpg"}}""")
        assertNull(s.music)
        assertEquals(ProjectFile("artwork.jpg"), s.artwork)
    }

    @Test
    fun `other json is refused`() {
        assertFailsWith<IllegalArgumentException> { SongProject.decodeSettings("""{"format": "something-else"}""") }
        assertFailsWith<IllegalArgumentException> { SongProject.decodeSettings("[1]") }
    }

    @Test
    fun `folder names are safe and unique`() {
        assertEquals("AC_DC _ Live", SongProject.folderName("AC/DC : Live", emptySet()))
        assertEquals("Untitled song", SongProject.folderName("  ", emptySet()))
        assertEquals("Song 3", SongProject.folderName("Song", setOf("song", "Song 2")))
    }

    @Test
    fun `copied files keep their extension`() {
        assertEquals("music.mp3", SongProject.musicFileName("My Song.MP3"))
        assertEquals("music.bundle", SongProject.musicFileName("audio.bundle"))
        assertEquals("music", SongProject.musicFileName("__data"))
        assertEquals("artwork.jpg", SongProject.artworkFileName("cover.jpg"))
    }

    @Test
    fun `json reads escapes numbers and nesting`() {
        val v = Json.parse("""{"a": [1, -2.5e2, true, null, "xé\"\\"], "b": {}}""") as Map<*, *>
        assertEquals(listOf(1.0, -250.0, true, null, "xé\"\\"), v["a"])
        assertEquals(emptyMap<String, Any?>(), v["b"])
        assertFailsWith<IllegalArgumentException> { Json.parse("{\"a\": 1,}") }
        assertFailsWith<IllegalArgumentException> { Json.parse("[1] x") }
    }

    @Test
    fun `damaged notes are refused`() {
        val bad = listOf(
            """{"type": "tap", "beat": 1}""",
            """{"type": "tap", "lane": 1}""",
            """{"type": "tap", "beat": 1, "lane": 1, "swipe": "Sideways"}""",
            """{"type": "tap", "beat": 1, "lane": 1, "size": "Huge"}""",
            """{"type": "hold", "points": [{"beat": 1, "lane": 1}]}""",
            """{"type": "rail", "points": [{"beat": 1, "lane": 1}]}""",
            """{"type": "rail", "points": [{"beat": 1}, {"beat": 2, "lane": 1}]}""",
            """{"type": "rail", "points": [1, 2]}""",
            """{"type": "slide", "beat": 1, "lane": 1}""",
        )
        for (note in bad) {
            assertFailsWith<IllegalArgumentException>(note) { SongProject.decodeChart("""{"notes": [$note]}""") }
        }
    }

    @Test
    fun `settings give the timing of their tempo map`() {
        val s = SongProject.decodeSettings("""{"bpm": 100, "offsetSeconds": 0.25}""")
        assertEquals(0.25 + 0.6, s.timing.secondsAt(1.0), 1e-9)
    }
}
