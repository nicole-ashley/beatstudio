package kiwi.ashley.nicole.beatstudio.core.bundle

/** A file stored inside a UnityFS bundle (usually one serialized file named CAB-...). */
class BundleEntry(val name: String, val flags: Int, val data: ByteArray)

/**
 * Reader for UnityFS asset bundles (format versions 6 to 8) with no or LZ4 compression.
 *
 * Beatstar ships LZ4-compressed bundles; community-built ones are uncompressed.
 */
class UnityBundle private constructor(
    val formatVersion: Int,
    val unityVersion: String,
    val unityRevision: String,
    val flags: Int,
    val entries: List<BundleEntry>,
) {
    /** Compression type of the data blocks of the first block, 0 = none, 2 or 3 = LZ4. */
    var blockCompression: Int = 0
        private set

    companion object {
        private const val COMPRESSION_MASK = 0x3f
        private const val FLAG_BLOCKS_AND_DIRECTORY_COMBINED = 0x40
        private const val FLAG_BLOCKS_INFO_AT_END = 0x80
        private const val FLAG_BLOCK_INFO_PADDING = 0x200

        fun read(bytes: ByteArray): UnityBundle {
            val r = BinaryReader(bytes, bigEndian = true)
            val signature = r.cString()
            if (signature != "UnityFS") throw BundleFormatException("Not a UnityFS bundle (signature '$signature')")
            val version = r.i32()
            if (version !in 6..8) throw BundleFormatException("Unsupported UnityFS version $version")
            val unityVersion = r.cString()
            val unityRevision = r.cString()
            r.i64() // total size
            val compressedInfoSize = r.i32()
            val uncompressedInfoSize = r.i32()
            val flags = r.i32()
            if (version >= 7) r.align(16)

            val infoStart: Int
            var dataStart: Int
            if (flags and FLAG_BLOCKS_INFO_AT_END != 0) {
                infoStart = bytes.size - compressedInfoSize
                dataStart = r.pos
            } else {
                infoStart = r.pos
                dataStart = r.pos + compressedInfoSize
            }
            if (flags and FLAG_BLOCK_INFO_PADDING != 0) dataStart = (dataStart + 15) / 16 * 16

            val rawInfo = slice(bytes, infoStart.toLong(), compressedInfoSize.toLong())
            val info = decompress(rawInfo, uncompressedInfoSize, flags and COMPRESSION_MASK)

            val ir = BinaryReader(info, bigEndian = true)
            ir.bytes(16) // hash of uncompressed data
            data class Block(val uncompressed: Int, val compressed: Int, val flags: Int)
            val blocks = List(ir.count(10)) { Block(ir.i32(), ir.i32(), ir.u16()) }
            data class Node(val offset: Long, val size: Long, val flags: Int, val name: String)
            val nodes = List(ir.count(21)) { Node(ir.i64(), ir.i64(), ir.i32(), ir.cString()) }

            // Sizes come from the file: checked before anything is allocated from them.
            var total = 0L
            var compressedTotal = 0L
            for (b in blocks) {
                if (b.uncompressed < 0 || b.compressed < 0) throw BundleFormatException("Bad block size")
                total += b.uncompressed
                compressedTotal += b.compressed
            }
            if (compressedTotal > bytes.size - dataStart.toLong() || total > Int.MAX_VALUE - 8 ||
                total > compressedTotal * Lz4.MAX_RATIO + 16L * blocks.size
            ) {
                throw BundleFormatException("Block sizes do not fit the bundle")
            }
            val stream = ByteArray(total.toInt())
            var src = dataStart.toLong()
            var dst = 0
            for (block in blocks) {
                val raw = slice(bytes, src, block.compressed.toLong())
                val out = decompress(raw, block.uncompressed, block.flags and COMPRESSION_MASK)
                if (out.size != block.uncompressed) throw BundleFormatException("Block size mismatch")
                out.copyInto(stream, dst)
                src += block.compressed
                dst += block.uncompressed
            }

            val entries = nodes.map { n -> BundleEntry(n.name, n.flags, slice(stream, n.offset, n.size)) }
            return UnityBundle(version, unityVersion, unityRevision, flags, entries).also {
                it.blockCompression = blocks.firstOrNull()?.flags?.and(COMPRESSION_MASK) ?: 0
            }
        }

        /** Unity version written into new bundles (the one Beatstar's custom bundles use). */
        const val DEFAULT_REVISION = "2019.4.23f1"

        /**
         * Writes an uncompressed UnityFS (format 7) bundle holding [entries] in one data block,
         * with the block info right after the header, as community-built Beatstar bundles are.
         */
        fun write(entries: List<BundleEntry>, unityRevision: String = DEFAULT_REVISION): ByteArray {
            val dataSize = entries.sumOf { it.data.size.toLong() }
            require(dataSize <= Int.MAX_VALUE) { "Bundle too large" }
            val info = BinaryWriter(bigEndian = true)
            info.bytes(ByteArray(16)) // hash of the uncompressed data (unused)
            info.i32(1)
            info.i32(dataSize.toInt())
            info.i32(dataSize.toInt())
            info.u16(FLAG_BLOCKS_AND_DIRECTORY_COMBINED)
            info.i32(entries.size)
            var offset = 0L
            for (e in entries) {
                info.i64(offset)
                info.i64(e.data.size.toLong())
                info.i32(e.flags)
                info.cString(e.name)
                offset += e.data.size
            }
            val infoBytes = info.toByteArray()

            fun header(total: Long): ByteArray {
                val h = BinaryWriter(bigEndian = true)
                h.cString("UnityFS")
                h.i32(7)
                h.cString("5.x.x")
                h.cString(unityRevision)
                h.i64(total)
                h.i32(infoBytes.size)
                h.i32(infoBytes.size)
                h.i32(FLAG_BLOCKS_AND_DIRECTORY_COMBINED)
                h.align(16)
                return h.toByteArray()
            }
            val headerSize = header(0).size
            val out = BinaryWriter(bigEndian = true)
            out.bytes(header(headerSize + infoBytes.size + dataSize))
            out.bytes(infoBytes)
            for (e in entries) out.bytes(e.data)
            return out.toByteArray()
        }

        /** Bytes [start] to [start] + [size] of [data], or a format error when they are not all inside it. */
        private fun slice(data: ByteArray, start: Long, size: Long): ByteArray {
            if (start < 0 || size < 0 || start + size > data.size) throw BundleFormatException("Range $start+$size is outside the data")
            return data.copyOfRange(start.toInt(), (start + size).toInt())
        }

        private fun decompress(data: ByteArray, size: Int, compression: Int): ByteArray = when (compression) {
            0 -> data
            2, 3 -> Lz4.decompress(data, size)
            1 -> throw BundleFormatException("LZMA bundles are not supported")
            else -> throw BundleFormatException("Unknown compression type $compression")
        }
    }
}
