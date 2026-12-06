package kiwi.ashley.nicole.beatstudio.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ByteArrayOutputTest {
    @Test
    fun `grows and keeps every byte in order`() {
        val out = ByteArrayOutput(1)
        out.write(0x1FF) // only the low 8 bits
        out.write(byteArrayOf(1, 2, 3))
        out.write(ByteArray(1000) { it.toByte() }, 998, 2)
        assertEquals(6, out.size())
        assertContentEquals(byteArrayOf(-1, 1, 2, 3, 998.toByte(), 999.toByte()), out.toByteArray())
        out.reset()
        assertEquals(0, out.toByteArray().size)
    }

    @Test
    fun `a range outside the array is refused`() {
        assertFailsWith<IllegalArgumentException> { ByteArrayOutput().write(ByteArray(2), 1, 2) }
    }
}
