package app.beatcomposer.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MediaExtractorCompat
import app.beatcomposer.core.audio.Waveform
import app.beatcomposer.core.audio.WaveformBuilder
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Decodes a song once, chunk by chunk, into a [Waveform] for the scrub bar.
 *
 * It reads the file with the player's own extractors (not Android's MediaExtractor) and times
 * the samples as the player does, so the waveform lines up with what plays: Android's Ogg
 * extractor gives other timestamps for Beatstar audio than the player's.
 */
object WaveformReader {
    /** The player keeps counting samples unless a buffer's time is further off than this. */
    private const val RESYNC_US = 200_000L

    @OptIn(UnstableApi::class)
    suspend fun read(context: Context, uri: Uri): Waveform {
        val builder = WaveformBuilder()
        val extractor = MediaExtractorCompat(context)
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
                // Song time (µs) the next decoded sample plays at, as the player counts it.
                var expectedUs: Long? = null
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
                            // Like the player: buffers before the start are not played; the first one
                            // sets the time, then samples are counted (unless the time jumps).
                            val pts = info.presentationTimeUs
                            val expected = expectedUs
                            val skip = pts < 0
                            if (!skip && (expected == null || kotlin.math.abs(pts - expected) > RESYNC_US)) {
                                builder.moveTo(pts / 1e6, sampleRate)
                                expectedUs = pts
                            }
                            val bytesPerFrame = channels * (if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2)
                            if (!skip) expectedUs = (expectedUs ?: 0L) + info.size / bytesPerFrame.coerceAtLeast(1) * 1_000_000L / sampleRate
                        }
                        if (buffer != null && info.size > 0 && info.presentationTimeUs >= 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val fb = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                val n = fb.remaining()
                                if (floats.size < n) floats = FloatArray(n)
                                fb.get(floats, 0, n)
                                builder.addFloat(floats, n, channels, sampleRate)
                            } else {
                                if (chunk.size < info.size) chunk = ByteArray(info.size)
                                buffer.get(chunk, 0, info.size)
                                builder.addPcm16(chunk, 0, info.size, channels, sampleRate)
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
        return builder.build()
    }
}
