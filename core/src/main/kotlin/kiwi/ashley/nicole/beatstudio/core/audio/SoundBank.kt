package kiwi.ashley.nicole.beatstudio.core.audio

import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle

/** One embedded media file (.wem) in a Wwise sound bank. */
class BankMedia(val id: Long, val data: ByteArray)

/**
 * Reader for Wwise sound banks (.bnk): reads the embedded media list (DIDX + DATA).
 */
object SoundBank {
    fun media(bank: ByteArray): List<BankMedia> {
        var p = 0
        val index = mutableListOf<Triple<Long, Int, Int>>()
        var dataStart = -1
        while (p + 8 <= bank.size) {
            val tag = String(bank, p, 4, Charsets.US_ASCII)
            val length = le32(bank, p + 4)
            when (tag) {
                "DIDX" -> for (i in 0 until length / 12) {
                    val e = p + 8 + i * 12
                    index += Triple(le32(bank, e).toLong() and 0xffffffffL, le32(bank, e + 4), le32(bank, e + 8))
                }
                "DATA" -> dataStart = p + 8
            }
            p += 8 + length
        }
        if (dataStart < 0) return emptyList()
        return index.map { (id, offset, size) -> BankMedia(id, bank.copyOfRange(dataStart + offset, dataStart + offset + size)) }
    }

    /**
     * Finds the song audio in a Beatstar audio bundle (or a game cache `__data` file):
     * a TextAsset holding a Wwise bank, or a raw .wem. Returns the largest media file.
     */
    fun extractWem(bundleBytes: ByteArray): ByteArray {
        val bundle = UnityBundle.read(bundleBytes)
        val candidates = mutableListOf<ByteArray>()
        for (entry in bundle.entries) {
            if (entry.name.endsWith(".resS") || entry.name.endsWith(".resource")) continue
            for (asset in SerializedFile.read(entry.data).textAssets()) {
                val s = asset.script
                when {
                    s.startsWith("BKHD") -> media(s).mapTo(candidates) { it.data }
                    s.startsWith("RIFF") -> candidates += s
                }
            }
        }
        return candidates.maxByOrNull { it.size } ?: throw WwiseFormatException("No Wwise audio found in this bundle")
    }

    /** Converts a Beatstar audio bundle straight to Ogg Vorbis. */
    fun bundleToOgg(bundleBytes: ByteArray): ByteArray = WwiseVorbis(extractWem(bundleBytes)).toOgg()

    private fun ByteArray.startsWith(tag: String) =
        size >= 4 && tag.indices.all { this[it] == tag[it].code.toByte() }
}
