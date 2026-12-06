package kiwi.ashley.nicole.beatstudio.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * A low-latency mono 16-bit streaming [AudioTrack], as the click and scrub players use: its buffer
 * holds at least four chunks of [chunkFrames] (or the phone's minimum, when that is more).
 */
fun lowLatencyMonoTrack(sampleRate: Int, chunkFrames: Int, usage: Int, contentType: Int): AudioTrack =
    AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(contentType).build())
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .setBufferSizeInBytes(
            maxOf(
                AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
                chunkFrames * 2 * 4,
            ),
        )
        .build()
