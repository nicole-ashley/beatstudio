package app.beatcomposer.core

import app.beatcomposer.core.bundle.ChartBundle
import app.beatcomposer.core.proto.ChartProto
import app.beatcomposer.core.proto.ProtoLayout
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Optional check against real chart bundles kept OUTSIDE the repository (game and community
 * bundles must not be committed). Set BEAT_COMPOSER_SAMPLES to a folder of `.bundle` files;
 * without it this test is skipped.
 *
 * Each chart must decode and re-encode byte for byte in one of the two layouts.
 */
class SampleBundlesTest {
    @Test
    fun `real bundles re-encode byte for byte`() {
        val dir = System.getenv("BEAT_COMPOSER_SAMPLES")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory, "BEAT_COMPOSER_SAMPLES not set")
        val files = dir!!.listFiles { f -> f.name.endsWith(".bundle") }.orEmpty().sortedBy { it.name }
        assumeTrue(files.isNotEmpty(), "No .bundle files in $dir")
        for (file in files) {
            val original = ChartBundle.extractChartBytes(file.readBytes())
            val magic = String(original, 0, minOf(4, original.size), Charsets.US_ASCII)
            if (magic == "BKHD" || magic == "RIFF") continue // audio bundle, see SampleAudioTest
            val chart = ChartProto.decode(original)
            val matches = ProtoLayout.entries.any { ChartProto.encode(chart, it).contentEquals(original) }
            assertTrue(matches, "${file.name} (${chart.notes.size} notes) did not re-encode identically")
            println("${file.name}: id ${chart.id}, ${chart.notes.size} notes, round trip OK")
        }
    }
}
