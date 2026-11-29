package kiwi.ashley.nicole.beatstudio.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudioBuilder
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kiwi.ashley.nicole.beatstudio.core.audio.WaveformBuilder
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** What [WaveformReader] makes from one decoding of a song. */
class SongOutline(val waveform: Waveform, val scrubAudio: ScrubAudio)

/**
 * Decodes a song once, chunk by chunk, into a [Waveform] for the scrub bar and a low-rate mono
 * copy for the sound of scrubbing ([ScrubAudio]). [onScrubAudio] gets that copy as soon as the
 * first samples are decoded (on the decoding thread), so scrubbing sounds while the rest is read.
 */
object WaveformReader {
    suspend fun read(context: Context, uri: Uri, onScrubAudio: (ScrubAudio) -> Unit = {}): SongOutline {
        val builder = WaveformBuilder()
        val scrub = ScrubAudioBuilder()
        var announced = false
        fun announce() {
            if (announced) return
            val audio = scrub.audio ?: return
            announced = true
            onScrubAudio(audio)
        }
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        try {
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio track in this file")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalArgumentException("Unknown audio format")
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var chunk = ByteArray(0)
                var floats = FloatArray(0)
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    coroutineContext.ensureActive()
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)
                            val size = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val fb = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                val n = fb.remaining()
                                if (floats.size < n) floats = FloatArray(n)
                                fb.get(floats, 0, n)
                                builder.addFloat(floats, n, channels, sampleRate)
                                scrub.addFloat(floats, n, channels, sampleRate)
                                announce()
                            } else {
                                if (chunk.size < info.size) chunk = ByteArray(info.size)
                                buffer.get(chunk, 0, info.size)
                                builder.addPcm16(chunk, 0, info.size, channels, sampleRate)
                                scrub.addPcm16(chunk, 0, info.size, channels, sampleRate)
                                announce()
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                try { codec.stop() } catch (e: IllegalStateException) {
                    // already stopped
                }
                codec.release()
            }
        } finally {
            extractor.release()
        }
        return SongOutline(builder.build(), scrub.build())
    }
}
