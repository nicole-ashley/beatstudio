package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Optional check against real audio bundles kept OUTSIDE the repository
 * (BEAT_COMPOSER_SAMPLES, see SampleBundlesTest). Each audio bundle must convert to Ogg Vorbis.
 * The Ogg files are written to build/sample-ogg/ for listening.
 */
class SampleAudioTest {
    private fun isAudioBundle(bytes: ByteArray): Boolean = runCatching {
        UnityBundle.read(bytes).entries.any { e ->
            runCatching { SerializedFile.read(e.data).textAssets().any { it.script.size >= 4 && String(it.script, 0, 4) == "BKHD" } }.getOrDefault(false)
        }
    }.getOrDefault(false)

    @Test
    fun `real audio bundles convert to Ogg Vorbis`() {
        val dir = System.getenv("BEAT_COMPOSER_SAMPLES")?.takeIf { it.isNotEmpty() }?.let(::File)
        assumeTrue(dir != null && dir.isDirectory, "BEAT_COMPOSER_SAMPLES not set")
        val audio = dir!!.listFiles().orEmpty().filter { it.isFile && isAudioBundle(it.readBytes()) }.sortedBy { it.name }
        assumeTrue(audio.isNotEmpty(), "No audio bundles in $dir")
        val outDir = File("build/sample-ogg").apply { mkdirs() }
        for (file in audio) {
            val wem = SoundBank.extractWem(file.readBytes())
            val converter = WwiseVorbis(wem)
            val ogg = converter.toOgg()
            assertEquals("OggS", String(ogg, 0, 4))
            assertTrue(ogg.size > wem.size / 2)
            File(outDir, file.nameWithoutExtension + ".ogg").writeBytes(ogg)
            println("${file.name}: ${converter.info.channels} ch, ${converter.info.sampleRate} Hz, " +
                "%.1f s -> %d bytes of Ogg".format(converter.info.durationSeconds, ogg.size))
        }
    }
}
