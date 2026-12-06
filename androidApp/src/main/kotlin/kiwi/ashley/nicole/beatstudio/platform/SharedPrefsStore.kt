package kiwi.ashley.nicole.beatstudio.platform

import android.content.SharedPreferences

/** [KeyValueStore] on [SharedPreferences]. */
class SharedPrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun contains(key: String) = prefs.contains(key)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getStringSet(key: String): Set<String>? = prefs.getStringSet(key, null)?.toSet()

    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)

    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)

    override fun getLong(key: String, default: Long) = prefs.getLong(key, default)

    override fun getFloat(key: String, default: Float) = prefs.getFloat(key, default)

    override fun edit(changes: KeyValueEditor.() -> Unit) {
        val editor = prefs.edit()
        object : KeyValueEditor {
            override fun putString(key: String, value: String?) { editor.putString(key, value) }
            override fun putStringSet(key: String, value: Set<String>?) { editor.putStringSet(key, value) }
            override fun putBoolean(key: String, value: Boolean) { editor.putBoolean(key, value) }
            override fun putInt(key: String, value: Int) { editor.putInt(key, value) }
            override fun putLong(key: String, value: Long) { editor.putLong(key, value) }
            override fun putFloat(key: String, value: Float) { editor.putFloat(key, value) }
            override fun remove(key: String) { editor.remove(key) }
        }.changes()
        editor.apply()
    }
}
