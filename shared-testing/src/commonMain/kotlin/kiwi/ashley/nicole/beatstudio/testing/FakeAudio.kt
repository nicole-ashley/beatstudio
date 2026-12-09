package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kiwi.ashley.nicole.beatstudio.core.play.ClickOutput
import kiwi.ashley.nicole.beatstudio.core.play.HapticKind
import kiwi.ashley.nicole.beatstudio.platform.AudioDecoder
import kiwi.ashley.nicole.beatstudio.platform.AudioDevice
import kiwi.ashley.nicole.beatstudio.platform.AudioRoute
import kiwi.ashley.nicole.beatstudio.platform.AudioTagReader
import kiwi.ashley.nicole.beatstudio.platform.AudioTags
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Haptics
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmOut
import kiwi.ashley.nicole.beatstudio.platform.PcmOutFactory
import kiwi.ashley.nicole.beatstudio.platform.PcmSource
import kiwi.ashley.nicole.beatstudio.platform.PcmSpec
import kiwi.ashley.nicole.beatstudio.platform.SongPlayer
import kiwi.ashley.nicole.beatstudio.platform.SongPlayerFactory
import kiwi.ashley.nicole.beatstudio.platform.VorbisEncoder
import kiwi.ashley.nicole.beatstudio.platform.VorbisStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.ensureActive

/** [AudioDecoder] that plays back the chunks given for each file. */
class FakeAudioDecoder : AudioDecoder {
    val songs = mutableMapOf<DocRef, List<PcmChunk>>()
    /** When set, decoding waits for it, so a test can see the app while it decodes. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun decode(ref: DocRef, onChunk: (PcmChunk) -> Unit) {
        gate?.await()
        val chunks = songs[ref] ?: throw IllegalArgumentException("No audio track in this file")
        for (chunk in chunks) {
            currentCoroutineContext().ensureActive()
            onChunk(chunk)
        }
    }
}

/**
 * [VorbisEncoder] that writes a readable log instead of Ogg: `H` for the headers, `W<frames>:` and
 * the samples' low bytes for each write, `F` at the end.
 */
class FakeVorbisEncoder(override val available: Boolean = true) : VorbisEncoder {
    /** Streams started, as (channels, rate, quality). */
    val started = mutableListOf<Triple<Int, Int, Float>>()
    var released = 0
    /** Throws on this write (counting from 0), to test cleanup. */
    var failOnWrite: Int? = null

    override fun start(channels: Int, rate: Int, quality: Float): VorbisStream {
        started += Triple(channels, rate, quality)
        var writes = 0
        return object : VorbisStream {
            override fun headers() = "H".encodeToByteArray()

            override fun write(pcm: ShortArray, frames: Int): ByteArray {
                if (writes++ == failOnWrite) error("Encoder failed")
                return "W$frames:".encodeToByteArray() + ByteArray(frames * channels) { pcm[it].toByte() }
            }

            override fun finish() = "F".encodeToByteArray()

            override fun release() {
                released++
            }
        }
    }
}

/** [PcmOutFactory] whose outputs play only when the test calls [FakePcmOut.pump]. */
class FakePcmOutFactory : PcmOutFactory {
    val opened = mutableListOf<FakePcmOut>()

    override fun open(spec: PcmSpec, source: PcmSource) = FakePcmOut(spec, source).also { opened += it }
}

class FakePcmOut(val spec: PcmSpec, private val source: PcmSource) : PcmOut {
    var wakes = 0
    var released = false
    /** Time the next chunk is heard, for timed outputs. */
    var heardAtNanos = 0L

    /** Renders [chunks] chunks (skipping idle ones, as a sleeping output does) and returns their samples. */
    fun pump(chunks: Int): ShortArray {
        val out = ShortArray(chunks * spec.chunkFrames)
        val chunk = ShortArray(spec.chunkFrames)
        for (c in 0 until chunks) {
            if (source.idle && spec.keepRunningChunks != null) continue
            source.render(chunk, if (spec.timed) heardAtNanos else 0L)
            chunk.copyInto(out, c * spec.chunkFrames)
            heardAtNanos += spec.chunkFrames * 1_000_000_000L / spec.sampleRate
        }
        return out
    }

    override fun wake() {
        wakes++
    }

    override fun release() {
        released = true
    }
}

/** [ClickOutput] that records what is scheduled. */
class FakeClickOutput : ClickOutput {
    val scheduled = mutableListOf<Pair<Long, ClickSound>>()

    override fun schedule(atNanos: Long, sound: ClickSound) {
        scheduled += atNanos to sound
    }

    override fun cancelScheduled() = scheduled.clear()
}

/** [Haptics] that records what is scheduled; [now] records at time 0. */
class FakeHaptics : Haptics {
    val scheduled = mutableListOf<Triple<Long, HapticKind, Any?>>()

    override fun schedule(atNanos: Long, kind: HapticKind, tag: Any?) {
        scheduled += Triple(atNanos, kind, tag)
    }

    override fun cancel(tag: Any) {
        scheduled.removeAll { it.third === tag }
    }

    override fun cancelScheduled() = scheduled.clear()

    override fun now(kind: HapticKind) = schedule(0L, kind)

    var released = false

    override fun release() {
        released = true
    }
}

/** [AudioRoute] the test switches with [switchTo]. */
class FakeAudioRoute(private val onChange: (AudioDevice) -> Unit) : AudioRoute {
    override var current = SPEAKER
        private set
    var released = false

    fun switchTo(device: AudioDevice) {
        current = device
        onChange(device)
    }

    override fun refresh() {}

    override fun release() {
        released = true
    }

    companion object {
        val SPEAKER = AudioDevice("speaker", "Phone speaker", bluetooth = false)
    }
}

/** [AudioTagReader] with the tags given for each file. */
class FakeAudioTags : AudioTagReader {
    val tags = mutableMapOf<DocRef, AudioTags>()
    /** When set, reading tags waits for it, so a test can see the app while it reads them. */
    var gate: CompletableDeferred<Unit>? = null

    override fun readTags(ref: DocRef): AudioTags {
        gate?.let { runBlocking { it.await() } }
        return tags[ref] ?: AudioTags.NONE
    }
}

/** [SongPlayerFactory] whose players move only when the test sets [FakeSongPlayer.positionMs]. */
class FakeSongPlayerFactory : SongPlayerFactory {
    val opened = mutableListOf<FakeSongPlayer>()
    /** The length the next players report, or null for unknown. */
    var durationMs: Long? = null

    override fun open(ref: DocRef, onBuffering: () -> Unit) = FakeSongPlayer(ref, durationMs, onBuffering).also { opened += it }
}

class FakeSongPlayer(val ref: DocRef, override val durationMs: Long?, val onBuffering: () -> Unit) : SongPlayer {
    override var positionMs = 0L
    var playing = false
        private set
    var rate = 1.0
        private set
    var released = false
        private set
    val seeks = mutableListOf<Long>()

    override fun play() {
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun seekTo(ms: Long) {
        seeks += ms
        positionMs = ms
    }

    override fun setRate(rate: Double) {
        this.rate = rate
    }

    override fun release() {
        released = true
        playing = false
    }
}
