package kiwi.ashley.nicole.beatstudio.core

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlin.math.ln
import kotlin.math.sqrt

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

/**
 * The generator `java.util.Random` documents (48-bit LCG, polar-method Gaussians), so seeded
 * tests see the same numbers on every platform as they did on the JVM.
 */
class SeededRandom(seed: Long) {
    private var state = (seed xor MULTIPLIER) and MASK
    private var nextNextGaussian = 0.0
    private var haveNextNextGaussian = false

    private fun next(bits: Int): Int {
        state = (state * MULTIPLIER + ADDEND) and MASK
        return (state ushr (48 - bits)).toInt()
    }

    fun nextDouble(): Double = ((next(26).toLong() shl 27) + next(27)) * DOUBLE_UNIT

    fun nextGaussian(): Double {
        if (haveNextNextGaussian) {
            haveNextNextGaussian = false
            return nextNextGaussian
        }
        var v1: Double
        var v2: Double
        var s: Double
        do {
            v1 = 2 * nextDouble() - 1
            v2 = 2 * nextDouble() - 1
            s = v1 * v1 + v2 * v2
        } while (s >= 1 || s == 0.0)
        val multiplier = sqrt(-2 * ln(s) / s)
        nextNextGaussian = v2 * multiplier
        haveNextNextGaussian = true
        return v1 * multiplier
    }

    private companion object {
        const val MULTIPLIER = 0x5DEECE66DL
        const val ADDEND = 0xBL
        const val MASK = (1L shl 48) - 1
        const val DOUBLE_UNIT = 1.0 / (1L shl 53)
    }
}
