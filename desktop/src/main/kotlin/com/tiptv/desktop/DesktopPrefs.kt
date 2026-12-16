package com.tiptv.desktop

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Where Slate keeps its data on Windows: %APPDATA%\Slate. */
object AppDirs {
    val root: File by lazy {
        val base = System.getenv("APPDATA")?.let(::File) ?: File(System.getProperty("user.home"), ".slate")
        File(base, "Slate").apply { mkdirs() }
    }
    val prefs: File by lazy { File(root, "prefs").apply { mkdirs() } }
    val cache: File by lazy { File(root, "cache").apply { mkdirs() } }
}

/**
 * Settings stores for the shared data layer (Android's SharedPreferences on Windows): one JSON
 * file per store, written in the background after each change.
 */
object DesktopPrefs {
    private val stores = HashMap<String, FilePrefs>()
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "slate-prefs").apply { isDaemon = true } }

    @Synchronized
    fun get(name: String): SharedPreferences = stores.getOrPut(name) { FilePrefs(File(AppDirs.prefs, "$name.json")) }

    /** Writes everything still pending (called when the app closes). */
    fun flush() {
        synchronized(this) { stores.values.toList() }.forEach { it.writeNow() }
    }

    private class FilePrefs(private val file: File) : SharedPreferences {
        private val values = LinkedHashMap<String, Any>()
        private val listeners = CopyOnWriteArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

        init {
            runCatching {
                if (file.exists()) {
                    val o = JSONObject(file.readText())
                    for (k in o.keys()) {
                        val e = o.optJSONObject(k) ?: continue
                        val v: Any? = when (e.optString("t")) {
                            "s" -> e.optString("v")
                            "i" -> e.optInt("v")
                            "l" -> e.optLong("v")
                            "f" -> e.optDouble("v").toFloat()
                            "b" -> e.optBoolean("v")
                            "set" -> e.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
                            else -> null
                        }
                        if (v != null) values[k] = v
                    }
                }
            }
        }

        @Synchronized
        fun writeNow() {
            val o = JSONObject()
            for ((k, v) in values) {
                val e = JSONObject()
                when (v) {
                    is String -> e.put("t", "s").put("v", v)
                    is Int -> e.put("t", "i").put("v", v)
                    is Long -> e.put("t", "l").put("v", v)
                    is Float -> e.put("t", "f").put("v", v.toDouble())
                    is Boolean -> e.put("t", "b").put("v", v)
                    is Set<*> -> e.put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                    else -> continue
                }
                o.put(k, e)
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }

        override val all: Map<String, *> get() = synchronized(this) { HashMap(values) }

        @Synchronized override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        @Synchronized override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            (values[key] as? Set<String>)?.toSet() ?: defValues

        @Synchronized override fun getInt(key: String, defValue: Int): Int = (values[key] as? Number)?.toInt() ?: defValue
        @Synchronized override fun getLong(key: String, defValue: Long): Long = (values[key] as? Number)?.toLong() ?: defValue
        @Synchronized override fun getFloat(key: String, defValue: Float): Float = (values[key] as? Number)?.toFloat() ?: defValue
        @Synchronized override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        @Synchronized override fun contains(key: String): Boolean = key in values

        override fun edit(): SharedPreferences.Editor = EditorImpl()

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
            listeners.addIfAbsent(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
            listeners.remove(listener)
        }

        private inner class EditorImpl : SharedPreferences.Editor {
            private val changes = LinkedHashMap<String, Any?>() // null = remove
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor { changes[key] = value; return this }
            override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor { changes[key] = values?.toSet(); return this }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor { changes[key] = value; return this }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor { changes[key] = value; return this }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor { changes[key] = value; return this }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor { changes[key] = value; return this }
            override fun remove(key: String): SharedPreferences.Editor { changes[key] = null; return this }
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }

            private fun applyInMemory(): List<String> {
                val changed = ArrayList<String>()
                synchronized(this@FilePrefs) {
                    if (clearAll) {
                        changed += values.keys
                        values.clear()
                    }
                    for ((k, v) in changes) {
                        if (v == null) {
                            if (values.remove(k) != null) changed += k
                        } else if (values[k] != v) {
                            values[k] = v
                            changed += k
                        }
                    }
                }
                changed.distinct().forEach { k -> listeners.forEach { it.onSharedPreferenceChanged(this@FilePrefs, k) } }
                return changed
            }

            override fun commit(): Boolean {
                applyInMemory()
                return runCatching { writeNow() }.isSuccess
            }

            override fun apply() {
                applyInMemory()
                writer.execute { runCatching { writeNow() } }
            }
        }
    }
}
