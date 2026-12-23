package com.tiptv.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps sources, favorites, settings, subtitle picks/timings and watch progress the same on
 * every device in a sync group, through Firebase ([Cloud]).
 *
 * - Each part ("section") is one encrypted document; the most recently changed copy wins.
 * - Watch progress is merged entry by entry (newest position wins), so two devices watching
 *   different things never overwrite each other.
 * - Devices join a group with a short pairing code shown on a device that's already in it.
 */
object CloudSync {

    private const val PAIR_MINUTES = 10
    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private val SECTIONS: Map<String, List<String>> = mapOf(
        "playlists" to listOf("playlists"),
        "favorites" to listOf("favorites"),
        "settings" to listOf(
            "tmdbKey", "syncProgress", "subtitlesOn", "subLang", "subSize", "subStyle",
            "osApiKey", "osUser", "osPassword", "osAuto", "autoSyncSubs", "liveFormat", "userAgent", "omdbKey", "tvdbKey", "tvdbPin",
            "stremioAddons", "stremioList",
        ),
        "subChoices" to listOf("subChoices"),
        "subTimings" to listOf("subTimings"),
    )
    private val SECTION_OF: Map<String, String> =
        SECTIONS.flatMap { (s, keys) -> keys.map { it to s } }.toMap() + ("watch" to "watch")

    private lateinit var app: Context
    private lateinit var store: SharedPreferences
    private lateinit var meta: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lock = Mutex()
    private var applying = false
    private var soonJob: Job? = null
    private var loopJob: Job? = null

    var groupId by mutableStateOf<String?>(null); private set
    var lastSync by mutableLongStateOf(0L); private set
    var busy by mutableStateOf(false); private set
    /** Last problem, shown in Settings; null when the last sync worked. */
    var error by mutableStateOf<String?>(null); private set

    val enabled: Boolean get() = Cloud.configured && groupId != null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (applying || key == null) return@OnSharedPreferenceChangeListener
        val s = SECTION_OF[key] ?: return@OnSharedPreferenceChangeListener
        meta.edit().putLong("mod_$s", System.currentTimeMillis()).apply()
        // Progress changes every few seconds while watching: send it less eagerly.
        syncSoon(if (s == "watch") 60_000 else 4_000)
    }

    fun init(context: Context) {
        app = context.applicationContext
        store = app.getSharedPreferences("tiptv", Context.MODE_PRIVATE)
        meta = app.getSharedPreferences("tiptv_sync", Context.MODE_PRIVATE)
        groupId = meta.getString("group", null)
        account = meta.getString("account", null)
        accountSkipped = meta.getBoolean("accountSkipped", false)
        lastSync = meta.getLong("lastSync", 0L)
        store.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun groupKey(): ByteArray? = meta.getString("key", null)?.let { Cloud.unb64(it) }

    // ---------------------------------------------------------------- scheduling

    /** App came to the foreground: sync now and every few minutes while it stays open. */
    fun onForeground() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                if (enabled) syncNow()
                delay(3 * 60_000L)
            }
        }
    }

    /** App went to the background: one last sync so the other devices get the latest. */
    fun onBackground() {
        loopJob?.cancel()
        loopJob = null
        if (enabled) scope.launch { syncNow() }
    }

    private fun syncSoon(delayMs: Long) {
        if (!enabled) return
        if (soonJob?.isActive == true && delayMs >= 60_000) return
        soonJob?.cancel()
        soonJob = scope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    // ---------------------------------------------------------------- group management

    /** Starts a new sync group with this device's data. */
    suspend fun createGroup() {
        Cloud.check()
        val gid = Cloud.b64(Cloud.randomBytes(24))
        val key = Cloud.randomBytes(32)
        val now = System.currentTimeMillis()
        meta.edit().apply {
            putString("group", gid)
            putString("key", Cloud.b64(key))
            SECTIONS.keys.forEach { putLong("mod_$it", now) }
        }.commit()
        groupId = gid
        syncNow(throwErrors = true)
    }

    /**
     * Makes a pairing code (valid [PAIR_MINUTES] minutes) another device can type to join.
     * The cloud only sees a hash of the code and the group key encrypted with the code.
     */
    suspend fun pairingCode(): String {
        val gid = groupId ?: throw IllegalStateException("Not in a sync group")
        val key = groupKey() ?: throw IllegalStateException("Missing sync key")
        val code = (1..8).map { CODE_CHARS[Cloud.randomBytes(1)[0].toInt().and(0xFF) % CODE_CHARS.length] }.joinToString("")
        val docId = Cloud.sha256Hex("tiptv-pair:$code")
        val payload = JSONObject().put("g", gid).put("k", Cloud.b64(key)).toString()
        val expires = System.currentTimeMillis() + PAIR_MINUTES * 60_000L
        // Expiry is enforced by readers (see join) and by Firestore's TTL on "expireAt" -- not by a timer
        // in this app, which wouldn't survive the app closing.
        Cloud.write("pairing/$docId", Cloud.keyFromCode(code, docId), payload, expires, ifVersion = "", expireAt = expires)
        return code.chunked(4).joinToString("-")
    }

    /** Joins the group behind [code]. The group's data replaces this device's, except sources are merged. */
    suspend fun join(code: String) {
        val clean = code.uppercase().filter { it in CODE_CHARS }
        if (clean.length != 8) throw IllegalArgumentException("The code has 8 letters and numbers, like ABCD-1234")
        val docId = Cloud.sha256Hex("tiptv-pair:$clean")
        val found: Cloud.Doc? = try {
            Cloud.read("pairing/$docId", Cloud.keyFromCode(clean, docId))
        } catch (e: javax.crypto.AEADBadTagException) {
            null
        }
        val doc = found ?: throw IllegalArgumentException("That code wasn't found. Check it, or make a new one.")
        if (doc.updated < System.currentTimeMillis()) throw IllegalArgumentException("That code has expired. Make a new one.")
        val o = JSONObject(doc.text)
        adoptGroup(o.getString("g"), o.getString("k"))
    }

    /** Switches this device to group [gid]: the group's data replaces this device's, except sources are merged. */
    private suspend fun adoptGroup(gid: String, key: String) {
        val localPlaylists = store.getString("playlists", "[]") ?: "[]"
        meta.edit().apply {
            putString("group", gid)
            putString("key", key)
            SECTIONS.keys.forEach { putLong("mod_$it", 0L) } // the group's copy wins
        }.commit()
        groupId = gid
        syncNow(throwErrors = true)
        // Keep any sources this device had that the group doesn't.
        val merged = JSONArray(store.getString("playlists", "[]") ?: "[]")
        val ids = (0 until merged.length()).mapNotNull { merged.optJSONObject(it)?.optString("id") }.toSet()
        val mine = JSONArray(localPlaylists)
        var added = false
        for (i in 0 until mine.length()) {
            val p = mine.optJSONObject(i) ?: continue
            if (p.optString("id") !in ids) {
                merged.put(p)
                added = true
            }
        }
        if (added) {
            store.edit().putString("playlists", merged.toString()).commit() // marks it changed
            reloadStore()
            syncNow(throwErrors = true)
        }
    }

    /** Stops syncing on this device. Its data and the other devices are left as they are. */
    fun leave() {
        soonJob?.cancel()
        meta.edit().remove("group").remove("key").remove("account").commit()
        groupId = null
        account = null
        error = null
    }

    // ---------------------------------------------------------------- accounts

    /*
     * A Slate account (Firebase email + password) holds its owner's sync group in users/{uid}:
     * the group id and key. That document is tied to the account itself, not the password:
     * Firestore rules let only that signed-in account read it, so changing or resetting the
     * password never loses anything. The synced data itself stays encrypted with the group key.
     */

    /** Email of the account this device is signed in to, or null. */
    var account by mutableStateOf<String?>(null); private set

    /** The person chose "Continue without an account" on the welcome screen. */
    var accountSkipped by mutableStateOf(false); private set

    private fun accountDocKey(uid: String): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest("slate-account:v2:$uid".toByteArray())

    /** Accounts made with 1.0.28 locked this document with the password; read those once and convert. */
    private suspend fun legacyKey(uid: String, password: String) = Cloud.keyFromCode(password, "slate-account:$uid")

    private suspend fun saveGroupTo(uid: String, onlyIfNew: Boolean) {
        if (groupId == null) createGroup()
        val payload = JSONObject().put("g", groupId).put("k", meta.getString("key", null)).toString()
        Cloud.write("users/$uid", accountDocKey(uid), payload, System.currentTimeMillis(), ifVersion = if (onlyIfNew) "" else null)
    }

    private fun rememberAccount(email: String) {
        meta.edit().putString("account", email).putBoolean("accountSkipped", false).commit()
        account = email
        accountSkipped = false
    }

    fun skipAccount() {
        meta.edit().putBoolean("accountSkipped", true).commit()
        accountSkipped = true
    }

    private fun checkInput(email: String, password: String) {
        if (!email.contains('@') || email.length < 5) throw IllegalArgumentException("Enter your email address.")
        if (password.length < 8) throw IllegalArgumentException("Use a password of at least 8 characters.")
    }

    /** Makes a new account. Whatever this device has (or its current sync group) becomes the account's data. */
    suspend fun createAccount(email: String, password: String) {
        val mail = email.trim()
        checkInput(mail, password)
        val uid = Cloud.signInWithEmail(mail, password, create = true)
        saveGroupTo(uid, onlyIfNew = true)
        // Sync first, so the welcome screen moves straight on to the account's sources.
        syncNow()
        rememberAccount(mail)
    }

    /** Signs in and joins the account's data (sources are merged; everything else comes from the account). */
    suspend fun signIn(email: String, password: String) {
        val mail = email.trim()
        checkInput(mail, password)
        val uid = Cloud.signInWithEmail(mail, password, create = false)
        val doc = try {
            Cloud.read("users/$uid", accountDocKey(uid))
        } catch (e: javax.crypto.AEADBadTagException) {
            // Older format: unlock with the password once, then store it in the account-tied format.
            val old = try {
                Cloud.read("users/$uid", legacyKey(uid, password))
            } catch (e2: javax.crypto.AEADBadTagException) {
                null
            }
            if (old != null) {
                Cloud.write("users/$uid", accountDocKey(uid), old.text, System.currentTimeMillis())
            } else {
                // Locked with a password that's since been reset (old format only): start the account over from this device.
                saveGroupTo(uid, onlyIfNew = false)
            }
            old
        }
        if (doc == null) {
            // Account with nothing saved yet: this device's data becomes the account's.
            if (Cloud.read("users/$uid", accountDocKey(uid)) == null) saveGroupTo(uid, onlyIfNew = true)
        } else {
            val o = JSONObject(doc.text)
            if (o.getString("g") != groupId) adoptGroup(o.getString("g"), o.getString("k"))
        }
        syncNow()
        rememberAccount(mail)
    }

    suspend fun changePassword(newPassword: String) {
        if (account == null) throw IllegalStateException("Not signed in")
        if (newPassword.length < 8) throw IllegalArgumentException("Use a password of at least 8 characters.")
        Cloud.changePassword(newPassword)
    }

    suspend fun resetPassword(email: String) {
        val mail = email.trim()
        if (!mail.contains('@')) throw IllegalArgumentException("Enter your email address first.")
        Cloud.sendPasswordReset(mail)
    }

    /** Signs out of the account and stops syncing here. This device keeps its data. */
    suspend fun signOut() {
        leave()
        Cloud.signOut()
    }

    // ---------------------------------------------------------------- sync

    suspend fun syncNow(throwErrors: Boolean = false) {
        lock.withLock {
            val gid = groupId ?: return
            val key = groupKey() ?: return
            busy = true
            try {
                var changed = false
                for ((s, keys) in SECTIONS) changed = syncSection(gid, key, s, keys) || changed
                changed = syncWatch(gid, key) || changed
                if (changed) reloadStore()
                lastSync = System.currentTimeMillis()
                meta.edit().putLong("lastSync", lastSync).apply()
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Sync failed"
                if (throwErrors) throw e
            } finally {
                busy = false
            }
        }
    }

    /** Returns true if this device's copy was replaced. */
    private suspend fun syncSection(gid: String, key: ByteArray, s: String, keys: List<String>): Boolean {
        // Writes are conditional on the version just read; if another device wrote in between, read again.
        repeat(3) {
            try {
                return syncSectionOnce(gid, key, s, keys)
            } catch (e: Cloud.Conflict) {
                // retry with the newer copy
            }
        }
        return false
    }

    private suspend fun syncSectionOnce(gid: String, key: ByteArray, s: String, keys: List<String>): Boolean {
        val path = "groups/$gid/sections/$s"
        val local = meta.getLong("mod_$s", 0L)
        val remote = Cloud.read(path, key)
        return when {
            remote != null && remote.updated > local -> {
                applyValues(keys, JSONObject(remote.text))
                meta.edit().putLong("mod_$s", remote.updated).apply()
                true
            }
            remote == null || local > remote.updated -> {
                val stamp = if (local > 0) local else System.currentTimeMillis()
                Cloud.write(path, key, exportValues(keys).toString(), stamp, ifVersion = remote?.version ?: "")
                meta.edit().putLong("mod_$s", stamp).apply()
                false
            }
            else -> false
        }
    }

    /** Merges watch progress entry by entry; returns true if this device's copy changed. */
    private suspend fun syncWatch(gid: String, key: ByteArray): Boolean {
        val path = "groups/$gid/sections/watch"
        repeat(4) {
            val remote = Cloud.read(path, key)
            val localArr = JSONArray(store.getString("watch", "[]") ?: "[]")
            val remoteArr = remote?.let { runCatching { JSONArray(it.text) }.getOrNull() } ?: JSONArray()
            // Everything syncs, including files on a drive (their ids come from the file path, so the
            // same drive on another device matches up).
            val local = byKey(localArr)
            val theirs = byKey(remoteArr)
            val merged = HashMap(local)
            for ((k, e) in theirs) {
                val mine = merged[k]
                if (mine == null || e.optLong("updated") > mine.optLong("updated")) merged[k] = e
            }
            val kept = merged.values.sortedByDescending { it.optLong("updated") }.take(400)
            val out = JSONArray().apply { kept.forEach { put(it) } }
            val stamps = kept.associate { it.optString("key") to it.optLong("updated") }
            val localChanged = stamps != local.mapValues { it.value.optLong("updated") }
            val remoteChanged = stamps != theirs.mapValues { it.value.optLong("updated") }
            if (remoteChanged) {
                try {
                    Cloud.write(path, key, out.toString(), System.currentTimeMillis(), ifVersion = remote?.version ?: "")
                } catch (e: Cloud.Conflict) {
                    return@repeat // another device wrote meanwhile: merge again
                }
            }
            if (localChanged) {
                applying = true
                try {
                    store.edit().putString("watch", out.toString()).commit()
                } finally {
                    applying = false
                }
            }
            return localChanged
        }
        return false
    }

    private fun byKey(a: JSONArray): Map<String, JSONObject> {
        val m = HashMap<String, JSONObject>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val k = o.optString("key")
            if (k.isNotBlank()) m[k] = o
        }
        return m
    }

    // ---------------------------------------------------------------- raw preference values

    private fun exportValues(keys: List<String>): JSONObject {
        val all = store.all
        val o = JSONObject()
        for (k in keys) {
            when (val v = all[k]) {
                is String -> o.put(k, JSONObject().put("s", v))
                is Boolean -> o.put(k, JSONObject().put("b", v))
                is Int -> o.put(k, JSONObject().put("i", v))
                is Long -> o.put(k, JSONObject().put("l", v))
                is Float -> o.put(k, JSONObject().put("f", v.toDouble()))
                is Set<*> -> o.put(k, JSONObject().put("set", JSONArray(v.map { it.toString() })))
                else -> Unit
            }
        }
        return o
    }

    private fun applyValues(keys: List<String>, o: JSONObject) {
        applying = true
        try {
            val e = store.edit()
            for (k in keys) {
                val v = o.optJSONObject(k)
                when {
                    v == null -> e.remove(k)
                    v.has("s") -> e.putString(k, v.getString("s"))
                    v.has("b") -> e.putBoolean(k, v.getBoolean("b"))
                    v.has("i") -> e.putInt(k, v.getInt("i"))
                    v.has("l") -> e.putLong(k, v.getLong("l"))
                    v.has("f") -> e.putFloat(k, v.getDouble("f").toFloat())
                    v.has("set") -> {
                        val a = v.getJSONArray("set")
                        e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                    }
                }
            }
            e.commit()
        } finally {
            applying = false
        }
    }

    /** Re-reads everything into [Store]; reloads the library if the active source itself changed. */
    private fun reloadStore() {
        val before = Store.active
        Store.init(app)
        val after = Store.active
        if (before != after && after != null) Repo.reload()
    }
}
