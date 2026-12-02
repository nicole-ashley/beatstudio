package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.project.Json
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectMigration
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.SongProject
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ProjectMigrationTest {
    private val settings = ProjectSettings(song = SongSettings(title = "Song", artist = "Someone"), bpm = 128.5)
    private val chart = BeatstarChart(
        id = 508,
        interactionsId = "77-1",
        notes = listOf(Note.Tap(1.0, 1)),
        sections = listOf(10.0),
        perfectSizes = emptyList(),
        speeds = emptyList(),
        effects = emptyList(),
    )

    private fun legacy(text: String) = text
        .replace("\"${SongProject.FORMAT}\"", "\"${ProjectMigration.LEGACY_PROJECT_FORMAT}\"")
        .replace("\"${ProjectHistory.FORMAT}\"", "\"${ProjectMigration.LEGACY_VERSION_FORMAT}\"")

    @Test
    fun `old project files still open`() {
        assertEquals(settings, SongProject.decodeSettings(legacy(SongProject.encodeSettings(settings))))
        val v = ProjectHistory.decode("v-1-auto.json", legacy(ProjectHistory.encode(1L, VersionKind.Auto, null, settings, chart)))
        assertEquals(chart, v.chart)
    }

    @Test
    fun `old project files are rewritten with the new ids`() {
        val project = SongProject.encodeSettings(settings)
        assertEquals(project, ProjectMigration.migrate(legacy(project)))
        val version = ProjectHistory.encode(1L, VersionKind.Named, "Intro", settings, chart)
        assertEquals(version, ProjectMigration.migrate(legacy(version)))
    }

    @Test
    fun `unknown fields are kept`() {
        val text = """{"format": "beat-composer-project", "fromTheFuture": [1, "a"]}"""
        val migrated = Json.parse(ProjectMigration.migrate(text)!!) as Map<*, *>
        assertEquals(SongProject.FORMAT, migrated["format"])
        assertEquals(listOf(1.0, "a"), migrated["fromTheFuture"])
    }

    @Test
    fun `current and other files are left alone`() {
        assertNull(ProjectMigration.migrate(SongProject.encodeSettings(settings)))
        assertNull(ProjectMigration.migrate(ProjectHistory.encode(1L, VersionKind.Auto, null, settings, chart)))
        assertNull(ProjectMigration.migrate("""{"format": "something-else"}"""))
        assertNull(ProjectMigration.migrate("not json"))
        assertNull(ProjectMigration.migrate("[1, 2]"))
    }

    @Test
    fun `an old project id is still not a version`() {
        assertThrows<IllegalArgumentException> {
            ProjectHistory.decode("v-1-auto.json", """{"format": "beat-composer-project", "settings": {}, "chart": {}}""")
        }
    }
}
