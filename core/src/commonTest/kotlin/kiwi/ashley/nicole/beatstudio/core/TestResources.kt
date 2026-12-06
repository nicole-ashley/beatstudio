package kiwi.ashley.nicole.beatstudio.core

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/** Test fixtures from core/src/commonTest/resources, read the same way on every platform. */
object TestResources {
    fun bytes(path: String): ByteArray = readFile(Path(TestPaths.RESOURCES, path))

    fun text(path: String): String = bytes(path).decodeToString()
}

fun readFile(path: Path): ByteArray {
    require(SystemFileSystem.exists(path)) { "Missing file $path" }
    return SystemFileSystem.source(path).buffered().use { it.readByteArray() }
}

fun writeFile(path: Path, bytes: ByteArray) {
    path.parent?.let { SystemFileSystem.createDirectories(it) }
    SystemFileSystem.sink(path).buffered().use { it.write(bytes) }
}

/**
 * The folder of real game and community bundles named by BEATSTUDIO_SAMPLES, or null when it is
 * not set. Tests that need it pass without checking anything when it is null: the bundles are
 * kept outside the repository.
 */
val samplesDir: Path? = TestPaths.SAMPLES.takeIf { it.isNotEmpty() }?.let(::Path)
    ?.takeIf { SystemFileSystem.metadataOrNull(it)?.isDirectory == true }

/** The files directly in [dir] whose names end with [suffix], sorted by name. */
fun filesIn(dir: Path, suffix: String = ""): List<Path> =
    SystemFileSystem.list(dir).filter { it.name.endsWith(suffix) && SystemFileSystem.metadataOrNull(it)?.isRegularFile == true }
        .sortedBy { it.name }

/** Reads [bytes] as ISO 8859-1: one character per byte. */
fun latin1(bytes: ByteArray): String = buildString(bytes.size) { bytes.forEach { append((it.toInt() and 0xFF).toChar()) } }
