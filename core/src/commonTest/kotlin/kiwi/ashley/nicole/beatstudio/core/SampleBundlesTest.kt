package kiwi.ashley.nicole.beatstudio.core

import kotlinx.io.files.Path
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleFormatException
import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.moonscraper.ConversionOptions
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperWriter
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoLayout
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * Optional check against real chart bundles kept OUTSIDE the repository (game and community
 * bundles must not be committed). Set BEATSTUDIO_SAMPLES to a folder of `.bundle` files;
 * without it this test is skipped.
 *
 * Each chart must decode and re-encode byte for byte in one of the two layouts.
 */
class SampleBundlesTest {
    @Test
    fun `real bundles re-encode byte for byte`() {
        val dir = samplesDir ?: return println("BEATSTUDIO_SAMPLES not set: skipped")
        val files = filesIn(dir, ".bundle")
        if (files.isEmpty()) return println("No .bundle files in $dir: skipped")
        for (file in files) {
            val original = chartBytesOrNull(file) ?: continue
            val magic = original.decodeToString(0, minOf(4, original.size))
            if (magic == "BKHD" || magic == "RIFF") continue // audio bundle, see SampleAudioTest
            val chart = ChartProto.decode(original)
            val matches = ProtoLayout.entries.any { ChartProto.encode(chart, it).contentEquals(original) }
            assertTrue(matches, "${file.name} (${chart.notes.size} notes) did not re-encode identically")
            println("${file.name}: id ${chart.id}, ${chart.notes.size} notes, round trip OK")
        }
    }

    @Test
    fun `real charts survive a round trip through a written chart file`() {
        val dir = samplesDir ?: return println("BEATSTUDIO_SAMPLES not set: skipped")
        val files = filesIn(dir, ".bundle")
        for (file in files) {
            val bytes = chartBytesOrNull(file) ?: continue
            val magic = bytes.decodeToString(0, minOf(4, bytes.size))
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
    private fun chartBytesOrNull(file: Path): ByteArray? = try {
        ChartBundle.extractChartBytes(readFile(file))
    } catch (e: BundleFormatException) {
        println("${file.name}: skipped (${e.message})")
        null
    }
}
