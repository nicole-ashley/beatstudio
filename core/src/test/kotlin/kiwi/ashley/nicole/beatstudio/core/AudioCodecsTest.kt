package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.AdpcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.OpusWem
import kiwi.ashley.nicole.beatstudio.core.audio.PcmWem
import kiwi.ashley.nicole.beatstudio.core.audio.Resampler
import kiwi.ashley.nicole.beatstudio.core.audio.WemAudio
import kiwi.ashley.nicole.beatstudio.core.audio.WwiseBank
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class AudioCodecsTest {
    /** Stereo test music: a few tones, a moving one and some noise. */
    private fun music(frames: Int, rate: Int): ByteArray {
        val rnd = java.util.Random(1)
        val out = ByteArray(frames * 4)
        for (f in 0 until frames) {
            val t = f.toDouble() / rate
            for (c in 0 until 2) {
                val v = 6000 * sin(2 * PI * 220 * t) + 4000 * sin(2 * PI * (880 + 200 * c) * t) +
                    3000 * sin(2 * PI * (300 + 2000 * t) * t) + 800 * rnd.nextGaussian()
                val s = v.toInt().coerceIn(-32768, 32767)
                out[(f * 2 + c) * 2] = s.toByte()
                out[(f * 2 + c) * 2 + 1] = (s shr 8).toByte()
            }
        }
        return out
    }

    private fun s16(b: ByteArray, i: Int) = (b[2 * i].toInt() and 0xff) or (b[2 * i + 1].toInt() shl 8)

    private fun snr(original: ByteArray, decoded: ByteArray): Double {
        val n = minOf(original.size, decoded.size) / 2
        var signal = 0.0
        var noise = 0.0
        for (i in 0 until n) {
            val a = s16(original, i).toDouble()
            val d = a - s16(decoded, i)
            signal += a * a
            noise += d * d
        }
        return 10 * log10(signal / noise)
    }

    @Test
    fun `ADPCM wems decode back close to the original`() {
        val pcm = music(48000, 48000)
        for (codec in AdpcmWem.Codec.entries) {
            val wem = AdpcmWem.build(codec, pcm, 2, 48000)
            assertEquals(codec, AdpcmWem.codecOf(wem))
            val (decoded, channels, rate) = AdpcmWem.decode(wem)
            assertEquals(2, channels)
            assertEquals(48000, rate)
            assertTrue(decoded.size >= pcm.size)
            val ratio = pcm.size.toDouble() / wem.size
            val quality = snr(pcm, decoded)
            println("$codec: SNR %.1f dB, %.1fx smaller".format(quality, ratio))
            assertTrue(quality > 20, "$codec SNR $quality")
            assertTrue(ratio > 3.5, "$codec ratio $ratio")
            assertEquals("wav", WemAudio.toPlayable(wem)!!.first)
        }
        assertEquals("Platinum ADPCM", WwiseBank.codecName(AdpcmWem.build(AdpcmWem.Codec.Platinum, pcm, 2, 48000)))
    }

    @Test
    fun `resampling keeps the pitch and the level`() {
        val inRate = 44100
        val frames = inRate
        val tone = ByteArray(frames * 2)
        for (f in 0 until frames) {
            val s = (10000 * sin(2 * PI * 1000 * f / inRate)).toInt()
            tone[2 * f] = s.toByte(); tone[2 * f + 1] = (s shr 8).toByte()
        }
        val out = Resampler.resample(tone, 1, inRate, 48000)
        assertEquals(48000, out.size / 2)
        var crossings = 0
        var energy = 0.0
        for (i in 1000 until 47000) {
            val a = s16(out, i - 1)
            val b = s16(out, i)
            if (a < 0 && b >= 0) crossings++
            energy += b.toDouble() * b
        }
        val rms = sqrt(energy / 46000)
        assertTrue(crossings in 956..960, "crossings $crossings") // 1 kHz over 46000 samples at 48 kHz
        assertTrue(rms in 6900.0..7250.0, "rms $rms") // 10000 / sqrt(2)
        // Compare with the ideal 48 kHz tone.
        val ideal = ByteArray(48000 * 2)
        for (f in 0 until 48000) {
            val s = (10000 * sin(2 * PI * 1000 * f / 48000)).toInt()
            ideal[2 * f] = s.toByte(); ideal[2 * f + 1] = (s shr 8).toByte()
        }
        val q = snr(ideal.copyOfRange(2000, 94000), out.copyOfRange(2000, 94000))
        assertTrue(q > 60, "resampler SNR $q")
    }

    @Test
    fun `Opus wems carry the packets and rewrap as Ogg Opus`() {
        val packets = List(100) { i -> ByteArray(40 + i % 7) { (it + i).toByte() }.also { it[0] = 0xFC.toByte() } } // CELT 20 ms
        val wem = OpusWem.build(packets, 2, sampleCount = 100 * 960L - 312, preSkip = 312)
        assertTrue(OpusWem.isOpus(wem))
        assertEquals("Opus", WwiseBank.codecName(wem))
        val ogg = OpusWem.toOgg(wem)
        assertEquals("OggS", String(ogg, 0, 4, Charsets.US_ASCII))
        assertEquals("OpusHead", String(ogg, 28, 8, Charsets.US_ASCII))
        var p = 0
        var lastGranule = -1L
        var pages = 0
        var payload = 0
        while (p < ogg.size) {
            assertEquals("OggS", String(ogg, p, 4, Charsets.US_ASCII))
            val granule = (0 until 8).fold(0L) { acc, k -> acc or ((ogg[p + 6 + k].toLong() and 0xff) shl (8 * k)) }
            val segs = ogg[p + 26].toInt() and 0xff
            val size = (0 until segs).sumOf { ogg[p + 27 + it].toInt() and 0xff }
            if (pages >= 2) payload += size
            lastGranule = granule
            p += 27 + segs + size
            pages++
        }
        assertEquals(ogg.size, p)
        assertEquals(packets.sumOf { it.size }, payload)
        assertEquals(312 + 100 * 960L - 312, lastGranule)
    }

    @Test
    fun `resampling a whole song is quick`() {
        val frames = 44100 * 210 // 3.5 minutes, stereo
        val pcm = ByteArray(frames * 4) { (it * 31).toByte() }
        val start = System.nanoTime()
        val out = Resampler.resample(pcm, 2, 44100, 48000)
        val seconds = (System.nanoTime() - start) / 1e9
        println("Resampled 3.5 min of stereo in %.2f s".format(seconds))
        assertEquals(48000 * 210 * 4, out.size)
        assertTrue(seconds < 20, "took $seconds s")
        for (codec in AdpcmWem.Codec.entries) {
            val t = System.nanoTime()
            AdpcmWem.build(codec, out, 2, 48000)
            println("Encoded 3.5 min as $codec in %.2f s".format((System.nanoTime() - t) / 1e9))
        }
    }

    @Test
    fun `Wwise audio is kept for the game and other audio is converted`() {
        val pcm = music(4800, 48000)
        val adpcm = AdpcmWem.build(AdpcmWem.Codec.Platinum, pcm, 2, 48000)
        assertArrayEquals(adpcm, WemAudio.forGame(adpcm))
        val pcmWem = PcmWem.build(pcm, 2, 48000)
        assertArrayEquals(pcmWem, WemAudio.forGame(pcmWem))
        // A plain 48 kHz WAV is rewritten with Wwise's fmt chunk; at 44.1 kHz it has to be converted.
        assertArrayEquals(pcmWem, WemAudio.forGame(WemAudio.wav(pcm, 2, 48000)))
        assertNull(WemAudio.forGame(WemAudio.wav(pcm, 2, 44100)))
        assertNull(WemAudio.forGame("ID3 not a wave file".toByteArray()))
    }
}
