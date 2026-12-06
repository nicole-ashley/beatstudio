package kiwi.ashley.nicole.beatstudio.core

import kotlinx.io.files.Path
import kiwi.ashley.nicole.beatstudio.core.audio.SoundBank
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseVorbis
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

/**
 * Optional check against real audio bundles kept OUTSIDE the repository
 * (BEATSTUDIO_SAMPLES, see SampleBundlesTest). Each audio bundle must convert to Ogg Vorbis.
 * The Ogg files are written to build/sample-ogg/ for listening.
 */
class SampleAudioTest {
    private fun isAudioBundle(bytes: ByteArray): Boolean = runCatching {
        UnityBundle.read(bytes).entries.any { e ->
            runCatching { SerializedFile.read(e.data).textAssets().any { it.script.size >= 4 && it.script.decodeToString(0, 4) == "BKHD" } }.getOrDefault(false)
        }
    }.getOrDefault(false)

    @Test
    fun `real audio bundles convert to Ogg Vorbis`() {
        val dir = samplesDir ?: return println("BEATSTUDIO_SAMPLES not set: skipped")
        val audio = filesIn(dir).filter { isAudioBundle(readFile(it)) }
        if (audio.isEmpty()) return println("No audio bundles in $dir: skipped")
        val outDir = Path(TestPaths.REPO_ROOT, "core/build/sample-ogg")
        for (file in audio) {
            val wem = SoundBank.extractWem(readFile(file))
            val converter = WwiseVorbis(wem)
            val ogg = converter.toOgg()
            assertEquals("OggS", ogg.decodeToString(0, 4))
            assertTrue(ogg.size > wem.size / 2)
            writeFile(Path(outDir, file.name.substringBeforeLast('.') + ".ogg"), ogg)
            println("${file.name}: ${converter.info.channels} ch, ${converter.info.sampleRate} Hz, " +
                "${fixed(converter.info.durationSeconds, 1)} s -> ${ogg.size} bytes of Ogg")
        }
    }
}
