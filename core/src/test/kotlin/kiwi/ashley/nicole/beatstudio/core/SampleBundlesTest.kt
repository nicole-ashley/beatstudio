package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.bundle.BundleFormatException
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperWriter
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoLayout
import org.junit.jupiter.api.Assertions.assertEquals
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
            val original = chartBytesOrNull(file) ?: continue
            val magic = String(original, 0, minOf(4, original.size), Charsets.US_ASCII)
            if (magic == "BKHD" || magic == "RIFF") continue // audio bundle, see SampleAudioTest
            val chart = ChartProto.decode(original)
            val matches = ProtoLayout.entries.any { ChartProto.encode(chart, it).contentEquals(original) }
            assertTrue(matches, "${file.name} (${chart.notes.size} notes) did not re-encode identically")
            println("${file.name}: id ${chart.id}, ${chart.notes.size} notes, round trip OK")
        }
    }

    @Test
    fun `real charts survive a round trip through a written chart file`() {
        val dir = System.getenv("BEAT_COMPOSER_SAMPLES")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory, "BEAT_COMPOSER_SAMPLES not set")
        val files = dir!!.listFiles { f -> f.name.endsWith(".bundle") }.orEmpty().sortedBy { it.name }
        for (file in files) {
            val bytes = chartBytesOrNull(file) ?: continue
            val magic = String(bytes, 0, minOf(4, bytes.size), Charsets.US_ASCII)
            if (magic == "BKHD" || magic == "RIFF") continue
            val chart = ChartProto.decode(bytes)
            val text = MoonscraperWriter.write(chart, bpm = 120.0)
            val back = MoonscraperConverter.convert(text, ConversionOptions(defaultsFor = null)).chart
            val tick = 1.0 / 192
            assertEquals(chart.notes.size, back.notes.size, "${file.name}: note count")
            val a = chart.notes.sortedWith(compareBy({ it.startBeat }, { it.lane }))
            for ((x, y) in a.zip(back.notes)) {
                assertEquals(x.lane, y.lane, "${file.name}: lane at beat ${x.startBeat}")
                assertEquals(x.startBeat, y.startBeat, tick, "${file.name}: start at beat ${x.startBeat}")
                assertEquals(x.endBeat, y.endBeat, tick, "${file.name}: end at beat ${x.startBeat}")
                assertEquals(x.swipe, y.swipe, "${file.name}: swipe at beat ${x.startBeat}")
                assertEquals(x::class, y::class, "${file.name}: kind at beat ${x.startBeat}")
            }
            assertEquals(chart.sections.size, back.sections.size, "${file.name}: sections")
            println("${file.name}: .chart round trip OK")
        }
    }

    /** The TextAsset bytes, or null for bundles without one (artwork). */
    private fun chartBytesOrNull(file: File): ByteArray? = try {
        ChartBundle.extractChartBytes(file.readBytes())
    } catch (e: BundleFormatException) {
        println("${file.name}: skipped (${e.message})")
        null
    }
}
