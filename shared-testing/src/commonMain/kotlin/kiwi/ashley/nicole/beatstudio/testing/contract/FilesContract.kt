package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What every [Files] must do. A platform's test gives its [files] and an empty folder in them. */
abstract class FilesContract {
    protected abstract val files: Files

    /** A new, empty folder the test may change. */
    protected abstract fun emptyFolder(): DocRef

    private fun bytes(text: String) = text.encodeToByteArray()

    @Test
    fun writtenFilesAreListedAndRead() {
        val dir = emptyFolder()
        assertTrue(files.isFolder(dir))
        assertTrue(files.list(dir).isEmpty())
        val ref = files.write(dir, "song.chart", bytes("[Song]"))
        val entry = assertNotNull(files.list(dir)["song.chart"])
        assertFalse(entry.isDirectory)
        assertEquals("song.chart", files.displayName(ref))
        assertContentEquals(bytes("[Song]"), files.readBytes(entry.ref))
        assertEquals("[Song]", files.readText(ref))
        assertContentEquals(bytes("[So"), files.head(ref, 3))
        assertContentEquals(bytes("[Song]"), files.head(ref, 100))
        assertFalse(files.isFolder(ref))
    }

    @Test
    fun writingAgainReplacesTheFileAndLeavesNoPart() {
        val dir = emptyFolder()
        files.write(dir, "info.json", bytes("old contents"))
        val ref = files.write(dir, "info.json", bytes("new"))
        assertEquals("new", files.readText(ref))
        assertEquals(setOf("info.json"), files.list(dir).keys)
    }

    @Test
    fun foldersAreMadeOnce() {
        val dir = emptyFolder()
        val sub = files.makeFolder(dir, "Covers")
        assertTrue(files.isFolder(sub))
        assertEquals("Covers", files.folderName(sub))
        val again = files.makeFolder(dir, "Covers")
        assertEquals(files.list(dir)["Covers"]?.isDirectory, true)
        assertEquals(1, files.list(dir).size)
        files.write(again, "cover.png", bytes("png"))
        assertEquals(setOf("cover.png"), files.list(sub).keys)
    }

    @Test
    fun renamedFilesMoveAndDeletedFilesGo() {
        val dir = emptyFolder()
        val ref = files.write(dir, "a.txt", bytes("text"))
        val renamed = files.rename(ref, "b.txt")
        assertEquals(setOf("b.txt"), files.list(dir).keys)
        assertEquals("text", files.readText(renamed))
        assertTrue(files.delete(renamed))
        assertTrue(files.list(dir).isEmpty())
        assertNull(files.head(renamed, 4))
    }

    @Test
    fun overwriteReplacesAllTheContents() {
        val dir = emptyFolder()
        val ref = files.write(dir, "song.chart", bytes("a long first version"))
        files.overwrite(ref, bytes("short"))
        assertEquals("short", files.readText(ref))
    }

    @Test
    fun copiesAreSeparateFiles() {
        val dir = emptyFolder()
        val source = files.write(dir, "music.ogg", bytes("ogg data"))
        val copy = files.copy(source, files.makeFolder(dir, "Project"), "audio.ogg")
        assertEquals("ogg data", files.readText(copy))
        files.overwrite(source, bytes("changed"))
        assertEquals("ogg data", files.readText(copy))
    }

    @Test
    fun namesKeepUnicodeAndSpaces() {
        val dir = emptyFolder()
        val name = "Café — ünïcode ♪ song 1.chart"
        val ref = files.write(dir, name, bytes("x"))
        assertEquals(setOf(name), files.list(dir).keys)
        assertEquals(name, files.displayName(ref))
        val folder = files.makeFolder(dir, "Projets été")
        assertEquals("Projets été", files.folderName(folder))
    }

    @Test
    fun recoverFinishesAStoppedWrite() {
        val dir = emptyFolder()
        files.write(dir, "project.json" + Files.PART, bytes("complete"))
        val listing = files.recover(dir, listOf("project.json"))
        assertEquals(setOf("project.json"), listing.keys)
        assertEquals("complete", files.readText(listing.getValue("project.json").ref))
    }

    @Test
    fun recoverKeepsAFinishedFile() {
        val dir = emptyFolder()
        files.write(dir, "project.json", bytes("kept"))
        files.write(dir, "project.json" + Files.PART, bytes("half"))
        val listing = files.recover(dir, listOf("project.json"))
        assertEquals("kept", files.readText(listing.getValue("project.json").ref))
    }
}
