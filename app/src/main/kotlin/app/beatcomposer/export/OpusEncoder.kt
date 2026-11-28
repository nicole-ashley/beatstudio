package app.beatcomposer.export

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

/** Raw Opus packets from the phone's encoder, with the decoder pre-skip. */
class OpusPackets(val packets: List<ByteArray>, val preSkip: Int)

/** Encodes 48 kHz 16-bit PCM to Opus with the phone's encoder (Android 10 and later). */
object OpusEncoder {
    private const val MIME = "audio/opus"
    private const val RATE = 48000

    fun isAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(MediaFormat.createAudioFormat(MIME, RATE, 2)) != null

    fun encode(pcm: ByteArray, channels: Int, bitrate: Int = 160_000, onProgress: (Float) -> Unit = {}): OpusPackets {
        require(isAvailable()) { "This phone has no Opus encoder (it needs Android 10 or later)" }
        val format = MediaFormat.createAudioFormat(MIME, RATE, channels).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        }
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format)
        val codec = MediaCodec.createByCodecName(name)
        val packets = mutableListOf<ByteArray>()
        var preSkip = 312
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val bytesPerFrame = 2 * channels
            var offset = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = requireNotNull(codec.getInputBuffer(index))
                        val n = minOf(buffer.remaining() / bytesPerFrame * bytesPerFrame, pcm.size - offset)
                        val timeUs = offset.toLong() / bytesPerFrame * 1_000_000L / RATE
                        if (n <= 0) {
                            codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buffer.put(pcm, offset, n)
                            codec.queueInputBuffer(index, 0, n, timeUs, 0)
                            offset += n
                            onProgress(offset.toFloat() / pcm.size)
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10_000)
                if (index >= 0) {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val bytes = ByteArray(info.size).also { buffer.get(it) }
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            // The config holds an OpusHead (pre-skip 10 bytes in), sometimes behind
                            // Android's own "AOPUSHDR" markers.
                            val at = String(bytes, Charsets.ISO_8859_1).indexOf("OpusHead")
                            if (at >= 0 && at + 12 <= bytes.size) {
                                preSkip = (bytes[at + 10].toInt() and 0xff) or ((bytes[at + 11].toInt() and 0xff) shl 8)
                            }
                        } else {
                            packets += bytes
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
        return OpusPackets(packets, preSkip)
    }
}
