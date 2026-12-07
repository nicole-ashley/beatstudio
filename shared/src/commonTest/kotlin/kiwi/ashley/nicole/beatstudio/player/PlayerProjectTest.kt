package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.project.EditorState
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.project.ProjectStore
import kiwi.ashley.nicole.beatstudio.testing.viewModelTest
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerProjectTest {
    private val songs = PlayerTestSongs()
    private val fake = songs.fake
    private val projectsFolder = fake.files.makeFolder(fake.files.root, "Projects")
    /** The same store the ViewModel uses (same files and settings). */
    private val projects = ProjectStore(fake.files, fake.services.settings("projects"))
    private val chart = MoonscraperConverter.convert(TestCharts.BASIC).chart

    /** A project on disk with music, a cover and the editor as it was left. */
    private fun savedProject(title: String = "Saved", songId: Int? = 1234, withMusic: Boolean = true, editor: EditorState = EditorState()): DocRef {
        projects.chooseProjectsFolder(projectsFolder)
        val dir = projects.create(title)
        val music = if (withMusic) projects.copyMusic(dir, songs.music, "Original.mp3") else null
        val cover = projects.copyArtwork(dir, fake.files.put("Pictures/cover.png", byteArrayOf(1)))
        projects.save(
            dir,
            ProjectSettings(song = SongSettings(title = title, artist = "Band", songId = songId), bpm = 100.0, offsetSeconds = 0.2, music = music, artwork = cover, editor = editor),
            chart,
        )
        return dir
    }

    private suspend fun PlayerViewModel.openSaved(dir: DocRef, direct: Boolean = false) {
        var opened = false
        openProject(dir, direct) { opened = true }
        waitUntil { opened && !audioConverting && versions.isNotEmpty() }
    }

    private suspend fun PlayerViewModel.waitForSave() {
        waitUntil { !projectSaving }
    }

    @Test
    fun aProjectOpensWithItsSongMusicAndCover() = viewModelTest {
        val dir = savedProject()
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        assertEquals(dir, vm.projectUri)
        assertEquals("Saved", vm.projectName)
        assertEquals("Saved", vm.song.title)
        assertEquals(1234, vm.songId)
        assertEquals(100.0, vm.bpm)
        assertEquals(200, vm.audioOffsetMs)
        assertEquals("Original.mp3", vm.audioName)
        assertEquals("cover.png", vm.artworkName)
        assertNotNull(vm.artworkUri)
        // Opening keeps a version to come back to.
        assertEquals(VersionKind.Opened, vm.versions.single().info.kind)
    }

    @Test
    fun theEditorIsWhereItWasLeft() = viewModelTest {
        val dir = savedProject(editor = EditorState(positionSeconds = 3.0, mode = "Test", snap = "Half", tool = "Rail", editScale = 5.0, scrollScale = 3.0, rate = 0.75, metronome = true, hitSounds = true))
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        assertEquals(3.0, vm.songSeconds)
        vm.startPlayer()
        assertEquals(PlayMode.Test, vm.mode)
        assertEquals(BeatSnap.Half, vm.snap)
        // Rails need a Deluxe chart.
        assertEquals(EditTool.Select, vm.editTool)
        assertEquals(5.0, vm.editScale)
        assertEquals(3.0, vm.scrollScale)
        assertEquals(0.75, vm.rate)
        assertTrue(vm.metronome)
        assertTrue(vm.hitSounds)
        assertEquals(3.0, vm.songSeconds)
    }

    @Test
    fun aProjectWithoutItsMusicFileSaysSo() = viewModelTest {
        val dir = savedProject()
        fake.files.delete(fake.files.list(dir).getValue("music.mp3").ref)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir, direct = true)
        assertTrue(dir in fake.files.kept)
        assertNull(vm.audioUri)
        assertEquals("The project's music file is missing: pick it again", vm.message)
    }

    @Test
    fun anOlderProjectGetsASongId() = viewModelTest {
        val dir = savedProject(songId = null, withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        assertNotNull(vm.songId)
    }

    @Test
    fun aProjectNeedsAProjectsFolder() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.saveAsProject()
        assertNull(vm.projectError)
        with(songs) { vm.openTestChart() }
        vm.saveAsProject()
        assertEquals("Choose a projects folder first", vm.projectError)
        vm.ensureProject()
        assertNull(vm.projectUri)
    }

    @Test
    fun aNewChartsProjectIsNotCalledNewChart() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.chooseProjectsFolder(projectsFolder)
        vm.newChart()
        vm.saveAsProject()
        waitUntil { vm.projectUri != null && !vm.opening }
        vm.waitForSave()
        assertNotEquals("New chart", vm.projectName)
        assertTrue(vm.message!!.startsWith("Project ${vm.projectName} made"))
        assertNull(projects.open(vm.projectUri!!).settings.song.title)
    }

    @Test
    fun aProjectThatCannotBeMadeSaysWhy() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.chooseProjectsFolder(projectsFolder)
        // The projects folder was deleted since.
        fake.files.delete(projectsFolder)
        with(songs) { vm.openTestChart() }
        vm.saveAsProject()
        waitUntil { !vm.opening }
        assertTrue(vm.message!!.startsWith("Could not make the project:"), vm.message)
        assertNull(vm.projectUri)
    }

    @Test
    fun theSongDetailsAreTyped() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.changeSongDetails("  ", " ")
        assertEquals("Test Song", vm.song.title)
        assertNull(vm.song.artist)
        vm.changeSongDetails(" New ", " Band ")
        assertEquals("New", vm.song.title)
        assertEquals("Band", vm.song.artist)
        vm.changeSongId("42")
        assertEquals(42, vm.songId)
        vm.changeSongId("-3")
        vm.changeSongId("abc")
        assertEquals(42, vm.songId)
        vm.newSongId()
        assertNotEquals(42, vm.songId)
    }

    @Test
    fun coloursAreTakenFromAConfigFile() = viewModelTest {
        val good = fake.files.put("config.json", """{"SongTemplate": {"BaseColor": "#2060C0"}}""".encodeToByteArray())
        val bad = fake.files.put("bad.json", "{ nope".encodeToByteArray())
        val vm = make { PlayerViewModel(fake.services) }
        vm.importColours(bad)
        waitUntil { vm.message != null }
        assertEquals("No colours found in that file", vm.message)
        val colours = SongColours.parseConfig(fake.files.readText(good))
        vm.importColours(good)
        waitUntil { vm.songColours != null }
        assertEquals(colours, vm.songColours)
        vm.changeColours(null)
        assertNull(vm.songColours)
    }

    @Test
    fun noCoverMeansNoColoursFromIt() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        with(songs) { vm.openTestChart() }
        vm.changeCover(null)
        assertNull(vm.artworkUri)
        assertNull(vm.artworkName)
        // A picture that cannot be read gives no colours either.
        vm.changeCover(DocRef("mem:/missing.png"))
        assertNull(vm.artworkColour(DocRef("mem:/missing.png")))
        assertNull(vm.songColours)
    }

    @Test
    fun theFolderIsRenamedAfterTheTitle() = viewModelTest {
        val dir = savedProject()
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        vm.changeSongDetails("Renamed", "Band")
        vm.renameProjectFolder()
        // The list is read again last.
        waitUntil { vm.projectList.map { it.title } == listOf("Renamed") }
        val renamed = assertNotNull(vm.projectUri)
        assertNotEquals(dir, renamed)
        // The music and the cover are found again in the renamed folder.
        assertEquals(fake.files.list(renamed).getValue("music.mp3").ref, vm.audioSourceUri)
        assertEquals(fake.files.list(renamed).getValue("artwork.png").ref, vm.artworkUri)
        assertEquals(listOf("Renamed"), vm.projectList.map { it.title })
    }

    @Test
    fun hiddenProjectsAreListedOnlyWhenAsked() = viewModelTest {
        val a = savedProject("A", withMusic = false)
        savedProject("B", withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.refreshProjects()
        waitUntil { !vm.projectListLoading && vm.projectList.size == 2 }
        // B was made last.
        assertEquals("B", vm.lastProject?.title)
        val entry = vm.projectList.first { it.uri == a }
        vm.setProjectHidden(entry, true)
        assertTrue(vm.projectList.first { it.uri == a }.hidden)
        vm.toggleHiddenProjects()
        assertTrue(vm.showHiddenProjects)
        // Nothing hidden any more: the switch goes off by itself.
        vm.setProjectHidden(entry, false)
        assertFalse(vm.showHiddenProjects)
    }

    @Test
    fun aNamedVersionIsKeptAndCanBeRestored() = viewModelTest {
        val dir = savedProject(withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        vm.startPlayer()
        vm.saveVersion("  Before edits ")
        waitUntil { vm.message == "Version kept" && vm.versions.size == 2 }
        val named = vm.versions.first { it.info.kind == VersionKind.Named }
        assertEquals("Before edits", named.label)
        vm.selectTool(EditTool.Tap)
        vm.editTap(2.0, vm.playfield!!.positionOfBeat(6.0, vm.songSeconds))
        assertEquals(5, vm.playfield!!.chart.notes.size)
        var restored = false
        vm.play()
        vm.restoreVersion(named) { restored = true }
        waitUntil { restored && !vm.restoring && !vm.projectSaving && !vm.versionsLoading }
        assertFalse(vm.isPlaying)
        assertEquals(4, vm.playfield!!.chart.notes.size)
        assertEquals("Version restored. The one before is in the history.", vm.message)
        assertTrue(vm.versions.any { it.info.kind == VersionKind.BeforeRestore })
        vm.deleteVersion(named)
        assertTrue(vm.versions.none { it.info == named.info })
        waitUntil { !vm.versionsLoading && projects.versions(dir).none { it.info == named.info } }
    }

    @Test
    fun withoutAProjectThereIsNoHistory() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        vm.saveVersion("x")
        vm.refreshVersions()
        assertFalse(vm.versionsLoading)
        assertNull(vm.message)
    }

    @Test
    fun theAutosaveWritesChangesWhileTheAppIsOnScreen() = viewModelTest {
        val dir = savedProject(withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        vm.startPlayer()
        vm.setStarted(true)
        vm.changeSongDifficulty(Difficulty.Hard)
        scope.testScheduler.advanceTimeBy(3_500)
        waitUntil { !vm.projectSaving && projects.open(dir).settings.song.difficulty == Difficulty.Hard }
        vm.setStarted(false)
        vm.changeUseDefaultTimelines(false)
        assertFalse(vm.exportsDefaultTimelines)
        vm.waitForSave()
        assertEquals(false, projects.open(dir).settings.useDefaultTimelines)
    }

    @Test
    fun openingAnotherChartSavesTheProjectFirst() = viewModelTest {
        val dir = savedProject(withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        vm.changeSongDetails("Changed", "Band")
        vm.newChart()
        assertNull(vm.projectUri)
        waitUntil { projects.open(dir).settings.song.title == "Changed" }
    }

    @Test
    fun theDefaultTablesFollowTheChart() = viewModelTest {
        val vm = make { PlayerViewModel(fake.services) }
        assertFalse(vm.exportsDefaultTimelines)
        with(songs) { vm.openTestChart() }
        assertTrue(vm.exportsDefaultTimelines)
    }

    @Test
    fun storageFailuresAreReported() = viewModelTest {
        val dir = savedProject(withMusic = false)
        val vm = make { PlayerViewModel(fake.services) }
        vm.openSaved(dir)
        val version = vm.versions.single()
        fake.files.broken = true
        suspend fun says(text: String, action: () -> Unit) {
            vm.message = null
            action()
            waitUntil { vm.message != null }
            assertEquals("$text: Storage unavailable", vm.message)
        }
        vm.saveProject(force = true)
        waitUntil { vm.projectError != null }
        assertEquals("Could not save the project: Storage unavailable", vm.projectError)
        says("Could not keep the version") { vm.saveVersion("x") }
        says("Could not read the history") { vm.refreshVersions() }
        vm.message = null
        vm.deleteVersion(version)
        assertTrue(vm.versions.isEmpty())
        // Then the list is read again, which fails too.
        waitUntil { vm.message == "Could not read the history: Storage unavailable" }
        says("Could not restore the version") { vm.restoreVersion(version) {} }
        vm.changeSongDetails("Renamed", "Band")
        says("Could not rename the project folder") { vm.renameProjectFolder() }
        vm.refreshProjects()
        waitUntil { !vm.projectListLoading }
        assertEquals("Could not read the projects folder: Storage unavailable", vm.error)
        assertTrue(vm.projectList.isEmpty())
    }
}
