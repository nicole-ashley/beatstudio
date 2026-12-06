package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.platform.KeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What every [KeyValueStore] must do. */
abstract class KeyValueStoreContract {
    /**
     * Opens the store [name]: a new store for each test, and the same stored values when it is
     * opened again within the test (as after the app restarts).
     */
    protected abstract fun open(name: String): KeyValueStore

    @Test
    fun missingKeysGiveTheDefaults() {
        val store = open("empty")
        assertFalse("key" in store)
        assertNull(store.getString("key"))
        assertNull(store.getStringSet("key"))
        assertTrue(store.getBoolean("key", true))
        assertEquals(7, store.getInt("key", 7))
        assertEquals(7L, store.getLong("key", 7L))
        assertEquals(0.5f, store.getFloat("key", 0.5f))
    }

    @Test
    fun everyTypeIsKeptAfterOpeningAgain() {
        open("types").edit {
            putString("string", "Beatstudio ♪")
            putStringSet("set", setOf("a", "b"))
            putBoolean("boolean", true)
            putInt("int", -42)
            putLong("long", 1L shl 40)
            putFloat("float", 1.25f)
        }
        val store = open("types")
        assertTrue("string" in store)
        assertEquals("Beatstudio ♪", store.getString("string"))
        assertEquals(setOf("a", "b"), store.getStringSet("set"))
        assertTrue(store.getBoolean("boolean", false))
        assertEquals(-42, store.getInt("int", 0))
        assertEquals(1L shl 40, store.getLong("long", 0))
        assertEquals(1.25f, store.getFloat("float", 0f))
    }

    @Test
    fun nullAndRemoveDeleteKeys() {
        open("removed").edit {
            putString("a", "1")
            putStringSet("b", setOf("x"))
            putInt("c", 3)
        }
        open("removed").edit {
            putString("a", null)
            putStringSet("b", null)
            remove("c")
        }
        val store = open("removed")
        assertFalse("a" in store)
        assertFalse("b" in store)
        assertFalse("c" in store)
        assertEquals(9, store.getInt("c", 9))
    }

    @Test
    fun storesAreSeparate() {
        open("first").edit { putString("key", "first") }
        open("second").edit { putString("key", "second") }
        assertEquals("first", open("first").getString("key"))
        assertEquals("second", open("second").getString("key"))
    }
}
