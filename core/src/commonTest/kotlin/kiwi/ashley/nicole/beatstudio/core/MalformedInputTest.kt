package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.bundle.ChartBundle
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleEntry
import kiwi.ashley.nicole.beatstudio.core.bundle.BundleFormatException
import kiwi.ashley.nicole.beatstudio.core.bundle.Lz4
import kiwi.ashley.nicole.beatstudio.core.bundle.SerializedFile
import kiwi.ashley.nicole.beatstudio.core.bundle.UnityBundle
import kiwi.ashley.nicole.beatstudio.core.project.Json
import kiwi.ashley.nicole.beatstudio.core.proto.ChartProto
import kiwi.ashley.nicole.beatstudio.core.proto.ProtoFormatException
import kotlin.test.assertFailsWith
import kotlin.test.Test

/** Damaged or crafted files must fail with a format error: no hang, no huge allocation, no stack overflow. */
class MalformedInputTest {
    @Test
    fun `a negative field length does not loop`() {
        // Field 99 (length-delimited), then a length of -12: before the fix the cursor went back to the tag.
        val minus12 = ByteArray(10) { 0xFF.toByte() }.also { it[0] = 0xF4.toByte(); it[9] = 0x01 }
        // A loop here would hang the test run (kotlin.test has no timeout; CI's job timeout stops it).
        assertFailsWith<ProtoFormatException> { ChartProto.decode(byteArrayOf(0x9A.toByte(), 0x06) + minus12) }
    }

    @Test
    fun `a field length past the end is refused`() {
        // Field 2 (interactions id) claiming 2^31 - 1 bytes.
        val bytes = byteArrayOf(0x12, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07, 'x'.code.toByte())
        assertFailsWith<ProtoFormatException> { ChartProto.decode(bytes) }
    }

    @Test
    fun `LZ4 sizes are checked before allocating`() {
        assertFailsWith<BundleFormatException> { Lz4.decompress(byteArrayOf(0x10, 'a'.code.toByte()), Int.MAX_VALUE) }
        assertFailsWith<BundleFormatException> { Lz4.decompress(byteArrayOf(0xF0.toByte()), 100) }
        // A match longer than the output.
        assertFailsWith<BundleFormatException> { Lz4.decompress(byteArrayOf(0x1F, 'a'.code.toByte(), 1, 0, 50), 10) }
    }

    @Test
    fun `a bundle header claiming gigabytes is refused`() {
        val header = ByteArrayOutput().apply {
            write("UnityFS\u0000".encodeToByteArray())
            write(byteArrayOf(0, 0, 0, 6))
            write("5.x.x\u00002019.4.23f1\u0000".encodeToByteArray())
            write(ByteArray(8)) // total size
            write(byteArrayOf(0, 0, 0, 4)) // compressed info size
            write(byteArrayOf(0x70, 0, 0, 0)) // uncompressed info size: 1.8 GB
            write(byteArrayOf(0, 0, 0, 2)) // LZ4
            write(ByteArray(4))
        }.toByteArray()
        assertFailsWith<BundleFormatException> { UnityBundle.read(header) }
    }

    @Test
    fun `a serialized file with a huge type count is refused`() {
        val file = ByteArrayOutput().apply {
            write(ByteArray(8))
            write(byteArrayOf(0, 0, 0, 17)) // version
            write(ByteArray(4)) // data offset
            write(byteArrayOf(1, 0, 0, 0)) // little endian + reserved
            write("2019.4.23f1\u0000".encodeToByteArray())
            write(ByteArray(4)) // platform
            write(0) // no type trees
            write(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x7F)) // type count
        }.toByteArray()
        assertFailsWith<BundleFormatException> { SerializedFile.read(file) }
    }

    @Test
    fun `deeply nested JSON is refused`() {
        assertFailsWith<IllegalArgumentException> { Json.parse("[".repeat(100_000)) }
        assertFailsWith<IllegalArgumentException> { Json.parse("\"\\u+123\"") }
    }

    private fun headerWithCompression(compression: Int) = ByteArrayOutput().apply {
        write("UnityFS\u0000".encodeToByteArray())
        write(byteArrayOf(0, 0, 0, 6))
        write("5.x.x\u00002019.4.23f1\u0000".encodeToByteArray())
        write(ByteArray(8)) // total size
        write(byteArrayOf(0, 0, 0, 4)) // compressed info size
        write(byteArrayOf(0, 0, 0, 4)) // uncompressed info size
        write(byteArrayOf(0, 0, 0, compression.toByte()))
        write(ByteArray(4))
    }.toByteArray()

    @Test
    fun `LZMA and unknown compression are refused`() {
        assertFailsWith<BundleFormatException> { UnityBundle.read(headerWithCompression(1)) }
        assertFailsWith<BundleFormatException> { UnityBundle.read(headerWithCompression(5)) }
    }

    @Test
    fun `blocks longer than the bundle are refused`() {
        val bundle = TestBundles.uncompressedBundle(ByteArray(64))
        assertFailsWith<BundleFormatException> { UnityBundle.read(bundle.copyOf(bundle.size - 4)) }
    }

    @Test
    fun `an LZ4 length running past the output is refused`() {
        assertFailsWith<BundleFormatException> { Lz4.decompress(byteArrayOf(0xF0.toByte(), 0xFF.toByte(), 0xFF.toByte()), 100) }
    }

    @Test
    fun `a bundle without a TextAsset has no chart`() {
        val bundle = UnityBundle.write(listOf(BundleEntry("CAB-0.resS", 0, ByteArray(4))))
        assertFailsWith<BundleFormatException> { ChartBundle.extractChartBytes(bundle) }
    }
}
