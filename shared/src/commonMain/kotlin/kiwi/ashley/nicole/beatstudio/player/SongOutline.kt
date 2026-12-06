package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudioBuilder
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kiwi.ashley.nicole.beatstudio.core.audio.WaveformBuilder
import kiwi.ashley.nicole.beatstudio.export.int32At
import kiwi.ashley.nicole.beatstudio.export.pcm16At
import kiwi.ashley.nicole.beatstudio.platform.AudioDecoder
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding

/** What [readOutline] makes from one decoding of a song. */
class SongOutline(val waveform: Waveform, val scrubAudio: ScrubAudio)

/**
 * Decodes [ref] once, chunk by chunk, into a [Waveform] for the scrub bar and a low-rate mono copy
 * for the sound of scrubbing ([ScrubAudio]). [onScrubAudio] gets that copy as soon as the first
 * samples are decoded (on the decoding thread), so scrubbing sounds while the rest is read.
 */
suspend fun AudioDecoder.readOutline(ref: DocRef, onScrubAudio: (ScrubAudio) -> Unit = {}): SongOutline {
    val builder = WaveformBuilder()
    val scrub = ScrubAudioBuilder()
    var announced = false
    var floats = FloatArray(0)
    var pcm16 = ByteArray(0)
    decode(ref) { chunk ->
        when (chunk.encoding) {
            PcmEncoding.Float -> {
                val n = chunk.size / 4
                if (floats.size < n) floats = FloatArray(n)
                for (i in 0 until n) floats[i] = Float.fromBits(int32At(chunk.bytes, i * 4))
                builder.addFloat(floats, n, chunk.channels, chunk.sampleRate)
                scrub.addFloat(floats, n, chunk.channels, chunk.sampleRate)
            }
            PcmEncoding.Pcm16 -> {
                builder.addPcm16(chunk.bytes, 0, chunk.size, chunk.channels, chunk.sampleRate)
                scrub.addPcm16(chunk.bytes, 0, chunk.size, chunk.channels, chunk.sampleRate)
            }
            else -> {
                val bytesPerSample = chunk.encoding.bytesPerSample
                val n = chunk.size / bytesPerSample
                if (pcm16.size < n * 2) pcm16 = ByteArray(n * 2)
                for (i in 0 until n) {
                    val v = pcm16At(chunk.bytes, i * bytesPerSample, chunk.encoding)
                    pcm16[i * 2] = v.toByte()
                    pcm16[i * 2 + 1] = (v shr 8).toByte()
                }
                builder.addPcm16(pcm16, 0, n * 2, chunk.channels, chunk.sampleRate)
                scrub.addPcm16(pcm16, 0, n * 2, chunk.channels, chunk.sampleRate)
            }
        }
        if (!announced) {
            scrub.audio?.let {
                announced = true
                onScrubAudio(it)
            }
        }
    }
    return SongOutline(builder.build(), scrub.build())
}
