package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.abs

/**
 * Wwise ADPCM .wem files, written and read from 16-bit PCM.
 *
 * - [Codec.Platinum] (format 0x8311): the ADPCM of Wwise 2019.1 and later. Each channel block is 0x104
 *   bytes: two header samples (older first), a table index, then 511 nibbles (low nibble first). A
 *   nibble picks a step and the next index from a 12 x 16 table; the sample is step + 2 * h1 - h2.
 * - [Codec.Ima] (format 0x0002): Wwise's older IMA ADPCM. Each channel block is 0x24 bytes: a header
 *   sample, the step index and a reserved byte, then 63 used nibbles (the last one is skipped), so a
 *   block holds 64 samples.
 *
 * A frame is one block per channel, channel after channel. The layouts and the Platinum table follow
 * the public description of these formats in vgmstream (reverse engineered there); the encoders are
 * our own (greedy: each nibble is the one whose decoded sample is closest).
 */
object AdpcmWem {
    enum class Codec(val formatTag: Int, val blockSize: Int, val samplesPerBlock: Int) {
        Platinum(0x8311, 0x104, 512),
        Ima(0x0002, 0x24, 64),
    }

    /** @param pcm interleaved signed 16-bit little-endian samples */
    fun build(codec: Codec, pcm: ByteArray, channels: Int, sampleRate: Int, onProgress: (Float) -> Unit = {}): ByteArray {
        require(channels in 1..8) { "Unsupported channel count $channels" }
        val frames = pcm.size / (2 * channels)
        val blocks = (frames + codec.samplesPerBlock - 1) / codec.samplesPerBlock
        val data = ByteArray(blocks * codec.blockSize * channels)
        val samples = IntArray(codec.samplesPerBlock)
        for (c in 0 until channels) {
            var index = 0
            for (b in 0 until blocks) {
                for (i in 0 until codec.samplesPerBlock) {
                    val f = b * codec.samplesPerBlock + i
                    samples[i] = if (f < frames) sample(pcm, f * channels + c) else 0
                }
                val at = (b * channels + c) * codec.blockSize
                index = when (codec) {
                    Codec.Platinum -> encodePlatinum(samples, index, data, at)
                    Codec.Ima -> encodeIma(samples, index, data, at)
                }
                if (b and 0xff == 0) onProgress((c + b.toFloat() / blocks) / channels)
            }
        }
        val blockAlign = codec.blockSize * channels
        val fmt = WemRiff.Writer()
            .u16(codec.formatTag).u16(channels).u32(sampleRate)
            .u32((sampleRate.toLong() * blockAlign / codec.samplesPerBlock).toInt())
            .u16(blockAlign).u16(4)
            .u16(6).u16(codec.samplesPerBlock).u32(WemRiff.channelConfig(channels))
            .bytes()
        return WemRiff.write(listOf("fmt " to fmt, "data" to data))
    }

    /** The codec of an ADPCM .wem, or null if it is not one we decode. */
    fun codecOf(wem: ByteArray): Codec? {
        val fmt = WemRiff.chunks(wem)?.firstOrNull { it.first == "fmt " } ?: return null
        if (fmt.third < 16) return null
        val tag = le16(wem, fmt.second)
        val channels = le16(wem, fmt.second + 2)
        val blockAlign = le16(wem, fmt.second + 12)
        val bits = le16(wem, fmt.second + 14)
        if (bits != 4 || channels < 1) return null
        return Codec.entries.firstOrNull { it.formatTag == tag && blockAlign == it.blockSize * channels }
    }

    /** Decodes an ADPCM .wem to interleaved 16-bit PCM; returns (pcm, channels, sampleRate). */
    fun decode(wem: ByteArray): Triple<ByteArray, Int, Int> {
        val codec = requireNotNull(codecOf(wem)) { "Not a Wwise ADPCM .wem" }
        val chunks = WemRiff.chunks(wem)!!
        val fmt = chunks.first { it.first == "fmt " }
        val channels = le16(wem, fmt.second + 2)
        val rate = le32(wem, fmt.second + 4)
        val (_, start, length) = requireNotNull(chunks.firstOrNull { it.first == "data" }) { "No data chunk" }
        val blocks = length / (codec.blockSize * channels)
        val out = ByteArray(blocks * codec.samplesPerBlock * channels * 2)
        val samples = IntArray(codec.samplesPerBlock)
        for (b in 0 until blocks) for (c in 0 until channels) {
            val at = start + (b * channels + c) * codec.blockSize
            when (codec) {
                Codec.Platinum -> decodePlatinum(wem, at, samples)
                Codec.Ima -> decodeIma(wem, at, samples)
            }
            for (i in samples.indices) {
                val o = ((b * codec.samplesPerBlock + i) * channels + c) * 2
                out[o] = samples[i].toByte()
                out[o + 1] = (samples[i] shr 8).toByte()
            }
        }
        return Triple(out, channels, rate)
    }

    // --- Platinum ---

    /** [step, next index] for each index (0..11) and nibble. */
    private val PT_STEP = arrayOf(
        intArrayOf(-14, -10, -7, -5, -3, -2, -1, 0, 0, 1, 2, 3, 5, 7, 10, 14),
        intArrayOf(-28, -20, -14, -10, -7, -5, -3, -1, 1, 3, 5, 7, 10, 14, 20, 28),
        intArrayOf(-56, -40, -28, -20, -14, -10, -6, -2, 2, 6, 10, 14, 20, 28, 40, 56),
        intArrayOf(-112, -80, -56, -40, -28, -20, -12, -4, 4, 12, 20, 28, 40, 56, 80, 112),
        intArrayOf(-224, -160, -112, -80, -56, -40, -24, -8, 8, 24, 40, 56, 80, 112, 160, 224),
        intArrayOf(-448, -320, -224, -160, -112, -80, -48, -16, 16, 48, 80, 112, 160, 224, 320, 448),
        intArrayOf(-896, -640, -448, -320, -224, -160, -96, -32, 32, 96, 160, 224, 320, 448, 640, 896),
        intArrayOf(-1792, -1280, -896, -640, -448, -320, -192, -64, 64, 192, 320, 448, 640, 896, 1280, 1792),
        intArrayOf(-3584, -2560, -1792, -1280, -896, -640, -384, -128, 128, 384, 640, 896, 1280, 1792, 2560, 3584),
        intArrayOf(-7168, -5120, -3584, -2560, -1792, -1280, -768, -256, 256, 768, 1280, 1792, 2560, 3584, 5120, 7168),
        intArrayOf(-14336, -10240, -7168, -5120, -3584, -2560, -1536, -512, 512, 1536, 2560, 3584, 5120, 7168, 10240, 14336),
        intArrayOf(-28672, -20480, -14336, -10240, -7168, -5120, -3072, -1024, 1024, 3072, 5120, 7168, 10240, 14336, 20480, 28672),
    )
    private val PT_NEXT = arrayOf(
        intArrayOf(2, 2, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2),
        intArrayOf(3, 3, 2, 2, 1, 1, 1, 0, 0, 1, 1, 1, 2, 2, 3, 3),
        intArrayOf(4, 4, 3, 3, 2, 2, 2, 1, 1, 2, 2, 2, 3, 3, 4, 4),
        intArrayOf(5, 5, 4, 4, 3, 3, 3, 2, 2, 3, 3, 3, 4, 4, 5, 5),
        intArrayOf(6, 6, 5, 5, 4, 4, 4, 3, 3, 4, 4, 4, 5, 5, 6, 6),
        intArrayOf(7, 7, 6, 6, 5, 5, 5, 4, 4, 5, 5, 5, 6, 6, 7, 7),
        intArrayOf(8, 8, 7, 7, 6, 6, 6, 5, 5, 6, 6, 6, 7, 7, 8, 8),
        intArrayOf(9, 9, 8, 8, 7, 7, 7, 6, 6, 7, 7, 7, 8, 8, 9, 9),
        intArrayOf(10, 10, 9, 9, 8, 8, 8, 7, 7, 8, 8, 8, 9, 9, 10, 10),
        intArrayOf(11, 11, 10, 10, 9, 9, 9, 8, 8, 9, 9, 9, 10, 10, 11, 11),
        intArrayOf(11, 11, 11, 11, 10, 10, 10, 9, 9, 10, 10, 10, 11, 11, 11, 11),
        intArrayOf(11, 11, 11, 11, 11, 11, 11, 10, 10, 11, 11, 11, 11, 11, 11, 11),
    )

    private fun encodePlatinum(s: IntArray, startIndex: Int, out: ByteArray, at: Int): Int {
        var h2 = s[0]
        var h1 = s[1]
        var index = startIndex
        put16(out, at, h2)
        put16(out, at + 2, h1)
        out[at + 4] = index.toByte()
        for (i in 2 until s.size) {
            var best = 0
            var bestErr = Int.MAX_VALUE
            for (n in 0 until 16) {
                val v = clamp16(PT_STEP[index][n] + 2 * h1 - h2)
                val err = abs(v - s[i])
                if (err < bestErr) { bestErr = err; best = n }
            }
            val v = clamp16(PT_STEP[index][best] + 2 * h1 - h2)
            index = PT_NEXT[index][best]
            h2 = h1
            h1 = v
            val j = i - 2
            val p = at + 5 + j / 2
            out[p] = if (j and 1 == 0) best.toByte() else (out[p].toInt() or (best shl 4)).toByte()
        }
        return index
    }

    private fun decodePlatinum(d: ByteArray, at: Int, s: IntArray) {
        var h2 = signed16(d, at)
        var h1 = signed16(d, at + 2)
        var index = (d[at + 4].toInt() and 0xff).coerceAtMost(11)
        s[0] = h2
        s[1] = h1
        for (j in 0 until s.size - 2) {
            val b = d[at + 5 + j / 2].toInt() and 0xff
            val n = if (j and 1 == 0) b and 0xf else b shr 4
            val v = clamp16(PT_STEP[index][n] + 2 * h1 - h2)
            index = PT_NEXT[index][n]
            h2 = h1
            h1 = v
            s[j + 2] = v
        }
    }

    // --- IMA ---

    private val IMA_STEPS = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88,
        97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658,
        724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660,
        4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818,
        18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )
    private val IMA_INDEX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)

    private fun imaExpand(n: Int, hist: Int, index: Int): Pair<Int, Int> {
        // The multiplying form ((2 * code + 1) * step / 8), as Wwise decodes it.
        val diff = ((n and 7) * 2 + 1) * IMA_STEPS[index] shr 3
        val v = clamp16(if (n and 8 != 0) hist - diff else hist + diff)
        return v to (index + IMA_INDEX[n]).coerceIn(0, 88)
    }

    private fun encodeIma(s: IntArray, startIndex: Int, out: ByteArray, at: Int): Int {
        var hist = s[0]
        var index = startIndex
        put16(out, at, hist)
        out[at + 2] = index.toByte()
        out[at + 3] = 0
        for (i in 1 until s.size) {
            var best = 0
            var bestErr = Int.MAX_VALUE
            for (n in 0 until 16) {
                val err = abs(imaExpand(n, hist, index).first - s[i])
                if (err < bestErr) { bestErr = err; best = n }
            }
            val (v, next) = imaExpand(best, hist, index)
            hist = v
            index = next
            val j = i - 1
            val p = at + 4 + j / 2
            out[p] = if (j and 1 == 0) best.toByte() else (out[p].toInt() or (best shl 4)).toByte()
        }
        return index
    }

    private fun decodeIma(d: ByteArray, at: Int, s: IntArray) {
        var hist = signed16(d, at)
        var index = (d[at + 2].toInt()).coerceIn(0, 88)
        s[0] = hist
        for (j in 0 until s.size - 1) {
            val b = d[at + 4 + j / 2].toInt() and 0xff
            val n = if (j and 1 == 0) b and 0xf else b shr 4
            val (v, next) = imaExpand(n, hist, index)
            hist = v
            index = next
            s[j + 1] = v
        }
    }

    // --- helpers ---

    private fun sample(pcm: ByteArray, i: Int) = (pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)
    private fun signed16(d: ByteArray, p: Int) = (d[p].toInt() and 0xff) or (d[p + 1].toInt() shl 8)
    private fun clamp16(v: Int) = v.coerceIn(-32768, 32767)
    private fun put16(d: ByteArray, p: Int, v: Int) { d[p] = v.toByte(); d[p + 1] = (v shr 8).toByte() }
}
