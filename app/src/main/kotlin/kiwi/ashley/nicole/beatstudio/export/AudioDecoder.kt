package kiwi.ashley.nicole.beatstudio.export

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoded audio: interleaved signed 16-bit little-endian samples. */
class DecodedAudio(val pcm: ByteArray, val channels: Int, val sampleRate: Int) {
    val seconds: Double get() = pcm.size / (2.0 * channels * sampleRate)
}

/** Decodes any audio file Android can play (MP3, OGG, FLAC, WAV...) to 16-bit PCM, mono or stereo. */
object AudioDecoder {
    fun decode(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}): DecodedAudio {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        try {
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio track in this file")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalArgumentException("Unknown audio format")
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var encoding = AudioFormat.ENCODING_PCM_16BIT

            val codec = MediaCodec.createDecoderByType(mime)
            // Sized from the duration up front, so the song is not copied each time the buffer grows.
            val out = Pcm16Buffer(durationUs * sampleRate / 1_000_000 * 2 * minOf(channels, 2))
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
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
                            out.append(buffer.slice().order(ByteOrder.nativeOrder()), encoding, channels)
                            if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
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
            return DecodedAudio(out.toByteArray(), minOf(channels, 2), sampleRate)
        } finally {
            extractor.release()
        }
    }

    /**
     * Collects decoded audio as 16-bit samples, keeping the front left and right channels of a
     * multichannel stream. Takes every PCM encoding Android decoders output.
     */
    private class Pcm16Buffer(expectedBytes: Long) {
        private var data = ByteArray(expectedBytes.coerceIn(0L, Int.MAX_VALUE - 8L).toInt())
        private var size = 0

        fun append(src: ByteBuffer, encoding: Int, channels: Int) {
            val bytesPerSample = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> 1
                AudioFormat.ENCODING_PCM_16BIT -> 2
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
                else -> throw IllegalArgumentException("Unsupported audio sample format $encoding")
            }
            val frames = src.remaining() / (bytesPerSample * channels)
            val keep = minOf(channels, 2)
            ensure(frames * keep * 2)
            for (f in 0 until frames) {
                val frame = src.position() + f * bytesPerSample * channels
                for (c in 0 until keep) {
                    val at = frame + c * bytesPerSample
                    val v = when (encoding) {
                        AudioFormat.ENCODING_PCM_8BIT -> ((src.get(at).toInt() and 0xFF) - 128) shl 8
                        AudioFormat.ENCODING_PCM_16BIT -> src.getShort(at).toInt()
                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                            // Little-endian 24-bit: keep the top 16 bits.
                            (src.get(at + 1).toInt() and 0xFF) or (src.get(at + 2).toInt() shl 8)
                        }
                        AudioFormat.ENCODING_PCM_32BIT -> src.getInt(at) shr 16
                        else -> (src.getFloat(at).coerceIn(-1f, 1f) * 32767f).toInt()
                    }
                    data[size++] = v.toByte()
                    data[size++] = (v shr 8).toByte()
                }
            }
        }

        private fun ensure(extra: Int) {
            if (size + extra <= data.size) return
            data = data.copyOf(maxOf(size + extra, data.size + data.size / 2, 1 shl 16))
        }

        fun toByteArray(): ByteArray = if (size == data.size) data else data.copyOf(size)
    }
}
