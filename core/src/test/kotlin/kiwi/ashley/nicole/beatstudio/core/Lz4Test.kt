package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.bundle.Lz4
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class Lz4Test {
    @Test
    fun `decodes literals and overlapping matches`() {
        // "abc" literals, then a match of length 9 at offset 3 (overlaps itself), then "!".
        val block = byteArrayOf(0x35, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 3, 0, 0x10, '!'.code.toByte())
        assertEquals("abcabcabcabc!", Lz4.decompress(block, 13).decodeToString())
    }
}
