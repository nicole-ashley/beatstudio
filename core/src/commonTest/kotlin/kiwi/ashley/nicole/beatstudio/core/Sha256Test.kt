package kiwi.ashley.nicole.beatstudio.core

import kotlin.test.Test
import kotlin.test.assertEquals

class Sha256Test {
    private fun hexOf(text: String) = sha256(text.encodeToByteArray()).joinToString("") { hex(it.toInt() and 0xFF, 2) }

    @Test
    fun knownDigests() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hexOf(""))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hexOf("abc"))
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            hexOf("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
        )
    }
}
