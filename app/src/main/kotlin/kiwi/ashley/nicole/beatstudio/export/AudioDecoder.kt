package kiwi.ashley.nicole.beatstudio.export

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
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
            val out = ByteArrayOutputStream()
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
                            val chunk = ByteArray(info.size)
                            buffer.get(chunk)
                            out.write(to16Bit(chunk, encoding))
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
            val pcm = out.toByteArray()
            return if (channels > 2) DecodedAudio(firstTwoChannels(pcm, channels), 2, sampleRate) else DecodedAudio(pcm, channels, sampleRate)
        } finally {
            extractor.release()
        }
    }

    private fun to16Bit(chunk: ByteArray, encoding: Int): ByteArray {
        if (encoding != AudioFormat.ENCODING_PCM_FLOAT) return chunk
        val floats = java.nio.ByteBuffer.wrap(chunk).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val out = ByteArray(floats.remaining() * 2)
        var p = 0
        while (floats.hasRemaining()) {
            val v = (floats.get().coerceIn(-1f, 1f) * 32767f).toInt()
            out[p++] = v.toByte()
            out[p++] = (v shr 8).toByte()
        }
        return out
    }

    /** Keeps the front left and right channels of a multichannel stream. */
    private fun firstTwoChannels(pcm: ByteArray, channels: Int): ByteArray {
        val frames = pcm.size / (2 * channels)
        val out = ByteArray(frames * 4)
        for (f in 0 until frames) System.arraycopy(pcm, f * channels * 2, out, f * 4, 4)
        return out
    }
}
