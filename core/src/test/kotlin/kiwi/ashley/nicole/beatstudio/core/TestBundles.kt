package kiwi.ashley.nicole.beatstudio.core

import java.io.ByteArrayOutputStream

/**
 * Builds small synthetic Unity bundles for tests, so no game or community bundle has to be
 * committed. They follow the same layouts as real chart bundles: UnityFS v7 uncompressed with
 * the block info after the header, or UnityFS v8 LZ4 with the block info at the end.
 */
object TestBundles {
    data class Built(val bytes: ByteArray, val scriptOffsetInFile: Int)

    fun serializedFile(version: Int, name: String, script: ByteArray, pathId: Long = 4242L): Built {
        val meta = Le()
        meta.cString("2019.4.23f1")
        meta.i32(13) // platform
        meta.u8(0) // no type trees
        meta.i32(1) // one type
        meta.i32(49) // TextAsset
        meta.u8(0)
        meta.i16(-1)
        meta.raw(ByteArray(16))
        meta.i32(1) // one object
        val headerSize = if (version >= 22) 48 else 20
        meta.alignFrom(headerSize, 4)
        meta.i64(pathId)
        val obj = Le().apply {
            i32(name.length); raw(name.encodeToByteArray()); align(4)
            i32(script.size)
        }
        val scriptStartInObject = obj.size
        obj.raw(script)
        obj.align(4)
        if (version >= 22) meta.i64(0) else meta.i32(0)
        meta.i32(obj.size)
        meta.i32(0) // type index
        meta.i32(0) // script types
        meta.i32(0) // externals
        meta.i32(0) // ref types
        meta.cString("")
        val metaBytes = meta.bytes()
        val dataOffset = (headerSize + metaBytes.size + 15) / 16 * 16
        val fileSize = dataOffset + obj.size

        val out = Be()
        if (version >= 22) {
            out.i32(0); out.i32(0); out.i32(version); out.i32(0)
            out.u8(0); out.raw(ByteArray(3))
            out.i32(metaBytes.size); out.i64(fileSize.toLong()); out.i64(dataOffset.toLong()); out.i64(0)
        } else {
            out.i32(metaBytes.size); out.i32(fileSize); out.i32(version); out.i32(dataOffset)
            out.u8(0); out.raw(ByteArray(3))
        }
        out.raw(metaBytes)
        while (out.size < dataOffset) out.u8(0)
        out.raw(obj.bytes())
        return Built(out.bytes(), dataOffset + scriptStartInObject)
    }

    fun uncompressedBundle(file: ByteArray, cab: String = "CAB-test"): ByteArray {
        val info = blockInfo(file.size, file.size, 0x40, file.size.toLong(), cab)
        val header = header(7, "2019.4.23f1", info.size, info.size, 0x40)
        val total = header.size + info.size + file.size
        return header(7, "2019.4.23f1", info.size, info.size, 0x40, total.toLong()) + info + file
    }

    fun lz4Bundle(file: ByteArray, cab: String = "CAB-test"): ByteArray {
        val compressed = lz4Compress(file)
        val info = blockInfo(file.size, compressed.size, 2, file.size.toLong(), cab)
        val provisional = header(8, "0.0.0", info.size, info.size, 0xc0)
        val total = provisional.size + compressed.size + info.size
        return header(8, "0.0.0", info.size, info.size, 0xc0, total.toLong()) + compressed + info
    }

    private fun header(version: Int, revision: String, cInfo: Int, uInfo: Int, flags: Int, total: Long = 0): ByteArray {
        val h = Be()
        h.cString("UnityFS"); h.i32(version); h.cString("5.x.x"); h.cString(revision)
        h.i64(total); h.i32(cInfo); h.i32(uInfo); h.i32(flags)
        if (version >= 7) h.align(16)
        return h.bytes()
    }

    private fun blockInfo(uSize: Int, cSize: Int, blockFlags: Int, nodeSize: Long, cab: String): ByteArray {
        val b = Be()
        b.raw(ByteArray(16))
        b.i32(1); b.i32(uSize); b.i32(cSize); b.u16(blockFlags)
        b.i32(1); b.i64(0); b.i64(nodeSize); b.i32(4); b.cString(cab)
        return b.bytes()
    }

    /** A small greedy LZ4 block compressor (test only). */
    fun lz4Compress(src: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val table = HashMap<Int, Int>()
        fun key(i: Int) = (src[i].toInt() and 0xff) or ((src[i + 1].toInt() and 0xff) shl 8) or
            ((src[i + 2].toInt() and 0xff) shl 16) or ((src[i + 3].toInt() and 0xff) shl 24)
        fun writeLength(n: Int) { var r = n; while (r >= 255) { out.write(255); r -= 255 }; out.write(r) }
        var anchor = 0
        var i = 0
        val limit = src.size - 12 // the format wants the last bytes as literals
        while (i < limit) {
            val k = key(i)
            val candidate = table.put(k, i)
            if (candidate != null && i - candidate <= 0xffff && key(candidate) == k) {
                var len = 4
                while (i + len < src.size - 5 && src[candidate + len] == src[i + len]) len++
                val lit = i - anchor
                val ml = len - 4
                out.write((minOf(lit, 15) shl 4) or minOf(ml, 15))
                if (lit >= 15) writeLength(lit - 15)
                out.write(src, anchor, lit)
                val off = i - candidate
                out.write(off and 0xff); out.write(off ushr 8)
                if (ml >= 15) writeLength(ml - 15)
                i += len
                anchor = i
            } else i++
        }
        val lit = src.size - anchor
        out.write(minOf(lit, 15) shl 4)
        if (lit >= 15) writeLength(lit - 15)
        out.write(src, anchor, lit)
        return out.toByteArray()
    }

    private open class Writer(val bigEndian: Boolean) {
        private val out = ByteArrayOutputStream()
        val size get() = out.size()
        fun bytes(): ByteArray = out.toByteArray()
        fun u8(v: Int) = out.write(v)
        fun raw(b: ByteArray) = out.write(b)
        fun cString(s: String) { out.write(s.encodeToByteArray()); out.write(0) }
        private fun n(v: Long, count: Int) {
            for (i in 0 until count) {
                val shift = if (bigEndian) 8 * (count - 1 - i) else 8 * i
                out.write(((v ushr shift) and 0xff).toInt())
            }
        }
        fun u16(v: Int) = n(v.toLong(), 2)
        fun i16(v: Int) = n(v.toLong(), 2)
        fun i32(v: Int) = n(v.toLong(), 4)
        fun i64(v: Long) = n(v, 8)
        fun align(a: Int) { while (size % a != 0) out.write(0) }
        fun alignFrom(base: Int, a: Int) { while ((base + size) % a != 0) out.write(0) }
    }

    private class Le : Writer(false)
    private class Be : Writer(true)
}
