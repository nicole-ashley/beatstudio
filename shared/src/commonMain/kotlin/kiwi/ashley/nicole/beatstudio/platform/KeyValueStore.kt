package kiwi.ashley.nicole.beatstudio.platform

/** Small settings kept between runs (SharedPreferences on Android). */
interface KeyValueStore {
    operator fun contains(key: String): Boolean

    fun getString(key: String): String?

    fun getStringSet(key: String): Set<String>?

    fun getBoolean(key: String, default: Boolean): Boolean

    fun getInt(key: String, default: Int): Int

    fun getLong(key: String, default: Long): Long

    fun getFloat(key: String, default: Float): Float

    /** Applies the changes made in [changes] together. */
    fun edit(changes: KeyValueEditor.() -> Unit)
}

/** Changes to a [KeyValueStore]. A null value removes the key. */
interface KeyValueEditor {
    fun putString(key: String, value: String?)

    fun putStringSet(key: String, value: Set<String>?)

    fun putBoolean(key: String, value: Boolean)

    fun putInt(key: String, value: Int)

    fun putLong(key: String, value: Long)

    fun putFloat(key: String, value: Float)

    fun remove(key: String)
}
