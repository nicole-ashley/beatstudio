package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kiwi.ashley.nicole.beatstudio.player.Buzzer
import kiwi.ashley.nicole.beatstudio.testing.contract.AudioDecoderContract
import kiwi.ashley.nicole.beatstudio.testing.contract.HapticsContract
import kiwi.ashley.nicole.beatstudio.testing.contract.SongPlayerContract
import kiwi.ashley.nicole.beatstudio.testing.contract.VorbisEncoderContract
import org.junit.runner.RunWith
import java.io.File

// The Android adapters that need a real device or emulator: codecs, playback and the vibrator.
// Run with ./gradlew :androidApp:connectedDebugAndroidTest (see .github/workflows/device-tests.yml).

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

/** [bytes] saved as [name] in the app's cache, as a file: reference. */
private fun cacheFile(name: String, bytes: ByteArray): DocRef {
    val file = File(File(context.cacheDir, "contract").apply { mkdirs() }, name)
    file.writeBytes(bytes)
    return Uri.fromFile(file).toDocRef()
}

@RunWith(AndroidJUnit4::class)
class MediaCodecDecoderContractTest : AudioDecoderContract() {
    override val decoder = MediaCodecDecoder(context)

    override fun file(name: String, bytes: ByteArray) = cacheFile(name, bytes)
}

@RunWith(AndroidJUnit4::class)
class LibVorbisEncoderContractTest : VorbisEncoderContract() {
    override val encoder = LibVorbisEncoder
    override val decoder = MediaCodecDecoder(context)

    override fun file(name: String, bytes: ByteArray) = cacheFile(name, bytes)
}

@RunWith(AndroidJUnit4::class)
class ExoSongPlayerContractTest : SongPlayerContract() {
    override val factory = ExoSongPlayer.Factory(context)

    override fun file(name: String, bytes: ByteArray) = cacheFile(name, bytes)

    override fun <T> onPlayerThread(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    override fun sleep(ms: Long) = Thread.sleep(ms)
}

@RunWith(AndroidJUnit4::class)
class BuzzerContractTest : HapticsContract() {
    override fun open() = Buzzer(context)

    override fun nanoTime() = System.nanoTime()
}
