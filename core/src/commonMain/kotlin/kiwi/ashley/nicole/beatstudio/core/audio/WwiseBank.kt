package kiwi.ashley.nicole.beatstudio.core.audio

import kiwi.ashley.nicole.beatstudio.core.hex
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.TextAssetBundleSpec
import kiwi.ashley.nicole.beatstudio.core.ByteArrayOutput

/**
 * Writes the song audio bank and audio.bundle for the mod.
 *
 * The mod plays every custom song through the same Wwise switch (bank id [BANK_ID]). The game's own
 * banks describe that sound and point it at media [MEDIA_ID], so a custom bank only has to carry the
 * media itself: a header (BKHD), a media index (DIDX) and the media data (DATA). The ids and header
 * values are those of the community converter's bank.
 *
 * The sound the game describes is Wwise Vorbis. Other codecs (such as PCM from [PcmWem]) may not
 * play; that has to be tried on a device.
 */
object WwiseBank {
    const val BANK_ID = 542719590L
    const val MEDIA_ID = 20676623L
    private const val BANK_VERSION = 134 // Wwise 2019.2
    private const val LANGUAGE_ID = 0x17705D3EL
    private const val PROJECT_ID = 0x1604

    fun build(wem: ByteArray): ByteArray {
        val out = ByteArrayOutput(wem.size + 64)
        fun put32(v: Long) {
            for (i in 0 until 4) out.write(((v ushr (8 * i)) and 0xff).toInt())
        }
        fun chunk(tag: String, length: Int) {
            out.write(tag.encodeToByteArray())
            put32(length.toLong())
        }
        chunk("BKHD", 28)
        put32(BANK_VERSION.toLong())
        put32(BANK_ID)
        put32(LANGUAGE_ID)
        put32(0) // alt values
        put32(PROJECT_ID.toLong())
        put32(0)
        put32(0)
        chunk("DIDX", 12)
        put32(MEDIA_ID)
        put32(0) // offset in DATA
        put32(wem.size.toLong())
        chunk("DATA", wem.size)
        out.write(wem)
        return out.toByteArray()
    }

    /** Where the mod looks for the audio: `Assets/Audio/Banks/TST00026.bytes` in audio.bundle. */
    fun bundleSpec(cabName: String = TextAssetBundleSpec.randomCabName()) = TextAssetBundleSpec(
        cabName = cabName,
        assetName = "TST00026",
        containerPath = "assets/audio/banks/tst00026.bytes",
        bundleName = "77_audiobank_tst00026",
        assetPathId = 1876350298846281901L,
    )

    /** Writes an audio.bundle holding [wem] (a Wwise .wem file). */
    fun writeBundle(wem: ByteArray, cabName: String = TextAssetBundleSpec.randomCabName()): ByteArray {
        require(isWem(wem)) { "Not a Wwise .wem file (no RIFF/WAVE header)" }
        return TextAssetBundle.write(bundleSpec(cabName), build(wem))
    }

    /** True for a RIFF WAVE file, which is what every .wem is. */
    fun isWem(bytes: ByteArray): Boolean =
        bytes.size >= 12 && bytes.decodeToString(0, 4) == "RIFF" && bytes.decodeToString(8, 8 + 4) == "WAVE"

    /** The codec of a .wem, from its fmt chunk, for display. */
    fun codecName(wem: ByteArray): String {
        if (!isWem(wem)) return "unknown"
        var p = 12
        while (p + 8 <= wem.size) {
            val tag = wem.decodeToString(p, p + 4)
            val len = le32(wem, p + 4)
            if (tag == "fmt " && p + 10 <= wem.size) {
                return when (val format = (wem[p + 8].toInt() and 0xff) or ((wem[p + 9].toInt() and 0xff) shl 8)) {
                    0xFFFF -> "Wwise Vorbis"
                    0x0001, 0xFFFE -> "PCM"
                    0x0002 -> "IMA ADPCM"
                    0x8311 -> "Platinum ADPCM"
                    0x3041, 0x3040 -> "Opus"
                    else -> "codec 0x" + hex(format, 4)
                }
            }
            p += 8 + len + (len and 1)
        }
        return "unknown"
    }
}
