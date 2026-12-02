package kiwi.ashley.nicole.beatstudio.core.audio

/** Little-endian reads and writes in place, for the RIFF and Ogg code (streams use [kiwi.ashley.nicole.beatstudio.core.bundle.BinaryWriter]). */
internal fun le16(d: ByteArray, p: Int): Int = (d[p].toInt() and 0xff) or ((d[p + 1].toInt() and 0xff) shl 8)

internal fun le32(d: ByteArray, p: Int): Int = le16(d, p) or (le16(d, p + 2) shl 16)

internal fun putLe32(d: ByteArray, p: Int, v: Int) {
    for (i in 0 until 4) d[p + i] = (v ushr (8 * i)).toByte()
}

/** A little-endian [kiwi.ashley.nicole.beatstudio.core.bundle.BinaryWriter]. */
internal fun leWriter() = kiwi.ashley.nicole.beatstudio.core.bundle.BinaryWriter(bigEndian = false)
