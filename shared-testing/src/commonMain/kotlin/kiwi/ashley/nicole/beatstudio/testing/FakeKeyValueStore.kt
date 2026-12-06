package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.platform.KeyValueEditor
import kiwi.ashley.nicole.beatstudio.platform.KeyValueStore

/** In-memory [KeyValueStore]. */
class FakeKeyValueStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()

    override fun contains(key: String) = key in values

    override fun getString(key: String) = values[key] as? String

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String) = values[key] as? Set<String>

    override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default

    override fun getInt(key: String, default: Int) = values[key] as? Int ?: default

    override fun getLong(key: String, default: Long) = values[key] as? Long ?: default

    override fun getFloat(key: String, default: Float) = values[key] as? Float ?: default

    override fun edit(changes: KeyValueEditor.() -> Unit) {
        val pending = values.toMutableMap()
        object : KeyValueEditor {
            fun set(key: String, value: Any?) {
                if (value == null) pending.remove(key) else pending[key] = value
            }
            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, value: Set<String>?) = set(key, value?.toSet())
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun remove(key: String) = set(key, null)
        }.changes()
        values.clear()
        values.putAll(pending)
    }
}
