package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** [AudioDecoder] with Android's MediaExtractor and MediaCodec: any audio file Android can play. */
class MediaCodecDecoder(private val context: Context) : AudioDecoder {
    override suspend fun decode(ref: DocRef, onChunk: (PcmChunk) -> Unit) {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, Uri.parse(ref.value), null)
        try {
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio track in this file")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalArgumentException("Unknown audio format")
            val durationSeconds = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var bytes = ByteArray(0)
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    currentCoroutineContext().ensureActive()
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
                            // Android is little-endian, as PcmChunk is.
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            if (bytes.size < info.size) bytes = ByteArray(info.size)
                            buffer.get(bytes, 0, info.size)
                            onChunk(PcmChunk(bytes, info.size, pcmEncoding(encoding), channels, sampleRate, info.presentationTimeUs / 1e6, durationSeconds))
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                try {
                    codec.stop()
                } catch (e: IllegalStateException) {
                    // already stopped
                }
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun pcmEncoding(encoding: Int) = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> PcmEncoding.Pcm8
        AudioFormat.ENCODING_PCM_16BIT -> PcmEncoding.Pcm16
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> PcmEncoding.Pcm24
        AudioFormat.ENCODING_PCM_32BIT -> PcmEncoding.Pcm32
        AudioFormat.ENCODING_PCM_FLOAT -> PcmEncoding.Float
        else -> throw IllegalArgumentException("Unsupported audio sample format $encoding")
    }
}
