package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.TimedMultiplier
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.core.project.EditorState
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.VersionInfo
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertFailsWith

class ProjectHistoryTest {
    private val chart = BeatstarChart(
        id = 508,
        interactionsId = "77-1",
        notes = listOf(Note.Tap(1.0 / 3, 1), Note.Hold(NotePoint(6.0, 2), NotePoint(8.125, 2))),
        sections = listOf(10.0),
        perfectSizes = listOf(TimedMultiplier(null, 1.0)),
        speeds = listOf(TimedMultiplier(null, 0.8)),
        effects = emptyList(),
    )
    private val settings = ProjectSettings(
        song = SongSettings(title = "Song", artist = "Someone", songId = 123456),
        bpm = 128.5,
        offsetSeconds = -0.042,
        tempoChanges = listOf(TempoChange(64.0, 140.0)),
        music = ProjectFile("music.mp3", "My song.mp3"),
        editor = EditorState(positionSeconds = 12.5, tool = "Hold"),
    )

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun `a version survives a round trip exactly`() {
        val savedAt = 1_764_287_423_123L
        val name = ProjectHistory.fileName(savedAt, VersionKind.Named)
        val v = ProjectHistory.decode(name, ProjectHistory.encode(savedAt, VersionKind.Named, "  Before the\nbridge  ", settings, chart))
        assertEquals(VersionInfo(name, savedAt, VersionKind.Named), v.info)
        assertEquals("Before the bridge", v.label)
        assertEquals(settings, v.settings)
        assertEquals(chart, v.chart)
    }

    @Test
    fun `file names give the time and kind`() {
        val name = ProjectHistory.fileName(42L, VersionKind.BeforeRestore)
        assertEquals("v-42-before-restore.json", name)
        assertEquals(VersionInfo(name, 42L, VersionKind.BeforeRestore), ProjectHistory.parseFileName(name))
        assertNull(ProjectHistory.parseFileName("v-42-other.json"))
        assertNull(ProjectHistory.parseFileName("v-42-auto.json (1)"))
        assertNull(ProjectHistory.parseFileName("notes.txt"))
    }

    @Test
    fun `other json is refused`() {
        assertFailsWith<IllegalArgumentException> { ProjectHistory.decode("v-1-auto.json", """{"format": "beatstudio-project"}""") }
        assertFailsWith<IllegalArgumentException> { ProjectHistory.decode("v-1-auto.json", """{"format": "beatstudio-version"}""") }
    }

    @Test
    fun `labels are one short line`() {
        assertNull(ProjectHistory.cleanLabel("   "))
        assertNull(ProjectHistory.cleanLabel(null))
        assertEquals(ProjectHistory.LABEL_MAX, ProjectHistory.cleanLabel("x".repeat(200))!!.length)
    }

    @Test
    fun `where the editor was does not make a new version`() {
        val v = ProjectHistory.decode("v-1-auto.json", ProjectHistory.encode(1L, VersionKind.Auto, null, settings, chart))
        assertTrue(ProjectHistory.sameContent(v, settings.copy(editor = EditorState(positionSeconds = 99.0)), chart))
        assertFalse(ProjectHistory.sameContent(v, settings.copy(bpm = 130.0), chart))
        assertFalse(ProjectHistory.sameContent(v, settings, chart.copy(notes = chart.notes.drop(1))))
    }

    private fun info(savedAt: Long, kind: VersionKind = VersionKind.Auto) = VersionInfo(ProjectHistory.fileName(savedAt, kind), savedAt, kind)

    @Test
    fun `the recent versions all stay`() {
        val versions = (0 until ProjectHistory.KEEP_RECENT).map { info(now - it * 60_000L) }
        assertEquals(emptyList<VersionInfo>(), ProjectHistory.toPrune(versions, now))
    }

    @Test
    fun `older versions keep one a day then one a week`() {
        // 20 versions an hour apart today, then 3 a day for 60 days.
        val today = (0 until 20).map { info(now - it * 3_600_000L) }
        val older = (1..60).flatMap { d -> (0 until 3).map { h -> info(now - d * day - h * 3_600_000L) } }
        val all = today + older
        val pruned = ProjectHistory.toPrune(all, now).toSet()
        val kept = all.filter { it !in pruned }
        // The 10 newest stay, plus the newest of each day (today's newest is among them).
        assertTrue(kept.containsAll(today.take(ProjectHistory.KEEP_RECENT)))
        val dailyKept = kept.filter { now - it.savedAt in day until ProjectHistory.DAILY_DAYS * day }
        assertEquals(dailyKept.size, dailyKept.map { it.savedAt.floorDiv(day) }.toSet().size)
        assertTrue(dailyKept.size >= ProjectHistory.DAILY_DAYS - 2)
        // Past 30 days, about one a week.
        val weeklyKept = kept.filter { now - it.savedAt >= ProjectHistory.DAILY_DAYS * day }
        assertTrue(weeklyKept.size in 4..6, "kept ${weeklyKept.size} weekly versions")
        // Pruning again removes nothing more.
        assertEquals(emptyList<VersionInfo>(), ProjectHistory.toPrune(kept, now))
    }

    @Test
    fun `named versions are never pruned`() {
        val named = (0 until 50).map { info(now - it * day, VersionKind.Named) }
        val auto = (0 until 50).map { info(now - it * 600_000L) }
        val pruned = ProjectHistory.toPrune(named + auto, now)
        assertTrue(pruned.none { it.kind == VersionKind.Named })
        assertTrue(pruned.isNotEmpty())
    }

    @Test
    fun `restoring keeps the files the song id and the editor`() {
        val old = ProjectSettings(
            song = SongSettings(title = "Old title", songId = 1),
            bpm = 100.0,
            music = ProjectFile("music.ogg"),
            tempoConfirmed = false,
            editor = EditorState(positionSeconds = 1.0),
        )
        val current = settings.copy(artwork = ProjectFile("artwork.png"), useDefaultTimelines = true)
        val r = ProjectHistory.restoredSettings(old, current)
        assertEquals("Old title", r.song.title)
        assertEquals(100.0, r.bpm)
        assertNull(r.song.artist)
        assertEquals(current.music, r.music)
        assertEquals(current.artwork, r.artwork)
        assertEquals(current.song.songId, r.song.songId)
        assertEquals(true, r.useDefaultTimelines)
        assertTrue(r.tempoConfirmed)
        assertEquals(current.editor, r.editor)
    }

    @Test
    fun `a version needs a time from the file or its name`() {
        val text = ProjectHistory.encode(42L, VersionKind.Auto, null, settings, chart)
            .replace(Regex("\"savedAt\": *[0-9.]+,?"), "")
        assertFalse("savedAt" in text)
        assertEquals(42L, ProjectHistory.decode(ProjectHistory.fileName(42L, VersionKind.Auto), text).info.savedAt)
        assertFailsWith<IllegalArgumentException> { ProjectHistory.decode("notes.json", text) }
    }
}
