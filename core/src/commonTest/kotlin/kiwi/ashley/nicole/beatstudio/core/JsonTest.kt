package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.project.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JsonTest {
    @Test
    fun `quote escapes quotes backslashes and control characters`() {
        assertEquals("\"a\\\"b\\\\c\\nd\\re\\tf\\u0001\"", Json.quote("a\"b\\c\nd\re\tf\u0001"))
    }

    @Test
    fun `written strings parse back unchanged`() {
        val s = "q\" b\\ n\n r\r t\t c\u0002 é"
        assertEquals(mapOf("s" to s), Json.parse(Json.write(mapOf("s" to s))))
    }

    @Test
    fun `every escape is read`() {
        assertEquals("\"\\/\b\u000c\n\r\tA\u00e9", Json.parse("\"\\\"\\\\\\/\\b\\f\\n\\r\\t\\u0041\\u00E9\""))
    }

    @Test
    fun `bad escapes are refused`() {
        for (text in listOf("\"\\x\"", "\"\\u12\"", "\"\\u12g4\"", "\"\\")) {
            assertFailsWith<IllegalArgumentException>(text) { Json.parse(text) }
        }
    }

    @Test
    fun `missing separators are refused`() {
        for (text in listOf("{\"a\":1 \"b\":2}", "[1 2]", "{\"a\" 1}", "{1:2}")) {
            assertFailsWith<IllegalArgumentException>(text) { Json.parse(text) }
        }
    }
}
