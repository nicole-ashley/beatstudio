package kiwi.ashley.nicole.beatstudio.project

import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.SongProject
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.platform.Files
import kiwi.ashley.nicole.beatstudio.testing.FakeFiles
import kiwi.ashley.nicole.beatstudio.testing.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectStoreTest {
    private val files = FakeFiles()
    private val prefs = FakeKeyValueStore()
    private val store = ProjectStore(files, prefs)
    private val root = files.makeFolder(files.root, "Projects")
    private val chart = ChartDraft.empty()

    private fun settings(title: String) = ProjectSettings(song = SongSettings(title = title), bpm = 128.0)

    @Test
    fun createsSavesAndOpensAProject() {
        store.chooseProjectsFolder(root)
        assertEquals("Projects", store.projectsFolderName)
        assertTrue(root in files.kept)
        val dir = store.create("My Song")
        assertEquals(dir, store.lastProject)
        store.save(dir, settings("My Song"), chart)
        val opened = store.open(dir)
        assertEquals("My Song", opened.settings.song.title)
        assertEquals(128.0, opened.settings.bpm)
        assertEquals(chart, opened.chart)
        assertEquals(listOf("My Song"), store.list().map { it.title })
    }

    @Test
    fun copiesMusicAndRemovesTheOldCopy() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Song")
        val mp3 = files.put("Downloads/song.mp3", byteArrayOf(1, 2, 3))
        val music = store.copyMusic(dir, mp3, null)
        assertEquals("music.mp3", music?.file)
        store.save(dir, settings("Song").copy(music = music), chart)
        val ogg = files.put("Downloads/other.ogg", byteArrayOf(4))
        val newMusic = store.copyMusic(dir, ogg, null)
        store.save(dir, settings("Song").copy(music = newMusic), chart)
        val names = files.list(dir).keys
        assertTrue("music.ogg" in names)
        assertTrue("music.mp3" !in names)
        assertEquals(listOf<Byte>(4), files.bytes(store.open(dir).musicUri!!).toList())
    }

    @Test
    fun finishesASaveThatWasCutShort() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Song")
        store.save(dir, settings("Song"), chart)
        // The old project.json was removed, the new one not yet renamed.
        val settingsFile = files.list(dir).getValue(SongProject.SETTINGS)
        files.rename(settingsFile.ref, SongProject.SETTINGS + Files.PART)
        assertEquals("Song", store.open(dir).settings.song.title)
    }

    @Test
    fun renamesTheFolderAndKeepsItHidden() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Old")
        store.save(dir, settings("Old"), chart)
        store.setHidden(dir, true)
        val renamed = assertNotNull(store.rename(dir, "New"))
        assertEquals("New", store.folderName(renamed))
        assertEquals(renamed, store.lastProject)
        assertTrue(store.list().single().hidden)
        assertNull(store.rename(renamed, "New"))
        assertEquals("Old", store.open(renamed).settings.song.title)
    }

    @Test
    fun keepsVersionsAndSkipsUnchangedAutomaticOnes() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Song")
        store.save(dir, settings("Song"), chart)
        val first = assertNotNull(store.keepVersion(dir, VersionKind.Auto, now = 1_000))
        assertNull(store.keepVersion(dir, VersionKind.Auto, now = 2_000))
        store.save(dir, settings("Song 2"), chart)
        val named = assertNotNull(store.keepVersion(dir, VersionKind.Named, "Before", now = 1_000))
        // Same millisecond: the name moves on by one.
        assertEquals(1_001, named.savedAt)
        assertEquals(listOf(named.fileName, first.fileName), store.versions(dir).map { it.info.fileName })
        store.deleteVersion(dir, first.fileName)
        assertEquals(1, store.versions(dir).size)
        // Only version files can be deleted this way.
        store.deleteVersion(dir, SongProject.SETTINGS)
        assertTrue(SongProject.SETTINGS in files.list(dir))
        assertTrue(ProjectHistory.FOLDER in files.list(dir))
    }

    @Test
    fun refusesAFolderWithoutProject() {
        val other = files.makeFolder(files.root, "Other")
        assertFailsWith<IllegalStateException> { store.open(other) }
        assertFailsWith<IllegalStateException> { store.create("No folder") }
    }

    @Test
    fun copiesTheCoverAndFindsProjectFiles() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Song")
        assertNull(store.copyArtwork(dir, null))
        val png = files.put("Pictures/cover.png", byteArrayOf(7))
        val cover = assertNotNull(store.copyArtwork(dir, png))
        assertEquals("cover.png", cover.originalName)
        assertEquals(listOf<Byte>(7), files.bytes(assertNotNull(store.fileUri(dir, cover))).toList())
        assertNull(store.fileUri(dir, null))
        assertNull(store.fileUri(dir, cover.copy(file = "missing.png")))
    }

    @Test
    fun keepsAccessToAFolderPickedDirectly() {
        val elsewhere = files.makeFolder(files.root, "Elsewhere")
        store.keepAccess(elsewhere)
        assertTrue(elsewhere in files.kept)
    }

    @Test
    fun keepsAnAutomaticVersionWhenTheNewestCannotBeRead() {
        store.chooseProjectsFolder(root)
        val dir = store.create("Song")
        store.save(dir, settings("Song"), chart)
        val history = files.makeFolder(dir, ProjectHistory.FOLDER)
        files.write(history, ProjectHistory.fileName(500, VersionKind.Auto), "not json".encodeToByteArray(), files.list(history))
        assertNotNull(store.keepVersion(dir, VersionKind.Auto, now = 1_000))
    }
}
