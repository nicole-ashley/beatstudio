package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.PcmChunk
import kiwi.ashley.nicole.beatstudio.platform.PcmEncoding
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kiwi.ashley.nicole.beatstudio.testing.waitUntil
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Shared setup for the [PlayerViewModel] tests. */
class PlayerTestSongs(val fake: FakePlatform = FakePlatform()) {
    val chart = fake.files.put("Charts/song.chart", TestCharts.BASIC.encodeToByteArray())
    val music = fake.files.put("Music/song.mp3", "ID3 music".encodeToByteArray())

    /** Gives [music] a click track: a short click on every beat of [bpm], the first at [offsetSeconds]. */
    fun clickTrack(bpm: Double = 120.0, offsetSeconds: Double = 0.0, seconds: Double = 30.0, ref: DocRef = music) {
        fake.decoder.songs[ref] = clicks(bpm, offsetSeconds, seconds)
    }

    suspend fun PlayerViewModel.openTestChart() {
        openChart(chart)
        waitUntil { loaded != null && !opening }
    }

    suspend fun PlayerViewModel.openTestMusic() {
        openAudio(music)
        waitUntil { !audioConverting && !waveformLoading }
    }

    /** Opens the test chart and music and starts the player. */
    suspend fun PlayerViewModel.openAndStart(withMusic: Boolean = true) {
        openTestChart()
        if (withMusic) openTestMusic()
        startPlayer()
    }

    companion object {
        const val RATE = 11025

        /** Mono 16-bit chunks of one second: a decaying 1 kHz click on every beat, silence between. */
        fun clicks(bpm: Double, offsetSeconds: Double, seconds: Double): List<PcmChunk> {
            val total = (seconds * RATE).toInt()
            val beat = 60.0 / bpm
            val samples = ShortArray(total) { i ->
                val t = i.toDouble() / RATE
                val since = if (t < offsetSeconds) -1.0 else (t - offsetSeconds) % beat
                if (since in 0.0..0.03) (sin(2 * PI * 1000 * since) * exp(-since * 150) * 30000).toInt().toShort() else 0
            }
            return samples.toList().chunked(RATE).mapIndexed { n, part ->
                val bytes = ByteArray(part.size * 2)
                part.forEachIndexed { i, s ->
                    bytes[2 * i] = s.toInt().toByte()
                    bytes[2 * i + 1] = (s.toInt() shr 8).toByte()
                }
                PcmChunk(bytes, bytes.size, PcmEncoding.Pcm16, 1, RATE, n.toDouble(), seconds)
            }
        }
    }
}
