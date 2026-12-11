package com.tiptv.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.tiptv.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Minimal Firebase client over REST: anonymous sign-in (Identity Toolkit) and Firestore
 * documents. Everything stored is encrypted on the device with AES-256-GCM first, so the
 * cloud only ever holds ciphertext.
 *
 * Configured at build time from the FIREBASE_API_KEY / FIREBASE_PROJECT_ID repository secrets.
 */
object Cloud {
    val apiKey: String = BuildConfig.FIREBASE_API_KEY
    val projectId: String = BuildConfig.FIREBASE_PROJECT_ID
    val configured: Boolean get() = apiKey.isNotBlank() && projectId.isNotBlank()

    private lateinit var prefs: SharedPreferences
    private val authLock = Mutex()
    private var idToken: String? = null
    private var idTokenExpires = 0L
    private val json = "application/json; charset=utf-8".toMediaType()
    private val random = SecureRandom()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tiptv_cloud", Context.MODE_PRIVATE)
    }

    // ---------------------------------------------------------------- auth

    private suspend fun token(): String = authLock.withLock { freshToken() }

    private suspend fun freshToken(): String {
        val now = System.currentTimeMillis()
        idToken?.let { if (now < idTokenExpires - 60_000) return it }
        val refresh = prefs.getString("refreshToken", null)
        val o = if (refresh != null) {
            runCatching {
                postForm(
                    "https://securetoken.googleapis.com/v1/token?key=$apiKey",
                    okhttp3.FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refresh).build(),
                )
            }.getOrNull()?.let {
                JSONObject().put("idToken", it.getString("id_token"))
                    .put("refreshToken", it.getString("refresh_token"))
                    .put("expiresIn", it.optString("expires_in", "3600"))
            }
        } else null
        val auth = o ?: postJson(
            "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey",
            JSONObject().put("returnSecureToken", true),
        )
        val t = auth.getString("idToken")
        prefs.edit().putString("refreshToken", auth.getString("refreshToken")).apply()
        idToken = t
        idTokenExpires = now + (auth.optString("expiresIn", "3600").toLongOrNull() ?: 3600) * 1000
        return t
    }

    /**
     * Signs in to (or with [create], makes) a Slate account with email and password, replacing
     * this device's anonymous sign-in. Returns the account's id.
     */
    suspend fun signInWithEmail(email: String, password: String, create: Boolean): String = authLock.withLock {
        val method = if (create) "accounts:signUp" else "accounts:signInWithPassword"
        val o = try {
            postJson(
                "https://identitytoolkit.googleapis.com/v1/$method?key=$apiKey",
                JSONObject().put("email", email).put("password", password).put("returnSecureToken", true),
            )
        } catch (e: IOException) {
            throw IOException(authMessage(e.message.orEmpty()))
        }
        idToken = o.getString("idToken")
        idTokenExpires = System.currentTimeMillis() + (o.optString("expiresIn", "3600").toLongOrNull() ?: 3600) * 1000
        prefs.edit().putString("refreshToken", o.getString("refreshToken")).commit()
        o.getString("localId")
    }

    /** Sets a new password for the signed-in account (the synced data is unaffected). */
    suspend fun changePassword(newPassword: String) {
        val current = token()
        val o = try {
            postJson(
                "https://identitytoolkit.googleapis.com/v1/accounts:update?key=$apiKey",
                JSONObject().put("idToken", current).put("password", newPassword).put("returnSecureToken", true),
            )
        } catch (e: IOException) {
            val raw = e.message.orEmpty()
            throw IOException(
                if ("CREDENTIAL_TOO_OLD" in raw || "TOKEN_EXPIRED" in raw) "For security, sign out and back in, then change the password."
                else authMessage(raw)
            )
        }
        authLock.withLock {
            o.optString("idToken").ifBlank { null }?.let {
                idToken = it
                idTokenExpires = System.currentTimeMillis() + (o.optString("expiresIn", "3600").toLongOrNull() ?: 3600) * 1000
            }
            o.optString("refreshToken").ifBlank { null }?.let { prefs.edit().putString("refreshToken", it).commit() }
        }
    }

    /** Emails a password-reset link for [email]. */
    suspend fun sendPasswordReset(email: String) {
        try {
            postJson(
                "https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key=$apiKey",
                JSONObject().put("requestType", "PASSWORD_RESET").put("email", email),
            )
        } catch (e: IOException) {
            throw IOException(authMessage(e.message.orEmpty()))
        }
    }

    /** Forgets the signed-in account on this device (it falls back to an anonymous sign-in). */
    suspend fun signOut() = authLock.withLock {
        idToken = null
        idTokenExpires = 0L
        prefs.edit().remove("refreshToken").commit()
    }

    private fun authMessage(raw: String): String = when {
        "EMAIL_EXISTS" in raw -> "There's already an account with that email. Sign in instead."
        "EMAIL_NOT_FOUND" in raw || "INVALID_PASSWORD" in raw || "INVALID_LOGIN_CREDENTIALS" in raw -> "Wrong email or password."
        "INVALID_EMAIL" in raw || "MISSING_EMAIL" in raw -> "That doesn't look like an email address."
        "WEAK_PASSWORD" in raw || "MISSING_PASSWORD" in raw -> "Use a password of at least 8 characters."
        "USER_DISABLED" in raw -> "This account has been turned off."
        "TOO_MANY_ATTEMPTS" in raw -> "Too many attempts. Wait a few minutes and try again."
        "OPERATION_NOT_ALLOWED" in raw || "ADMIN_ONLY_OPERATION" in raw ->
            "Email accounts aren't turned on in Firebase yet (Authentication → Sign-in method → Email/Password)."
        else -> raw.removePrefix("Firebase: ").ifBlank { "Couldn't reach the account service." }
    }

    private suspend fun postJson(url: String, body: JSONObject, bearer: String? = null): JSONObject =
        send(Request.Builder().url(url).post(body.toString().toRequestBody(json)), bearer)

    /** Form POST; FormBody encodes the values properly. */
    private suspend fun postForm(url: String, form: okhttp3.FormBody): JSONObject =
        send(Request.Builder().url(url).post(form), null)

    private suspend fun send(b: Request.Builder, bearer: String?): JSONObject = withContext(Dispatchers.IO) {
        if (bearer != null) b.header("Authorization", "Bearer $bearer")
        Http.client.newCall(b.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.code == 404) throw NotFound()
            if (r.code == 412 || r.code == 409) throw Conflict()
            // Firestore reports a failed precondition ("only if unchanged") as 400 FAILED_PRECONDITION.
            val status = runCatching { JSONObject(text).getJSONObject("error").optString("status") }.getOrNull()
            if (status == "FAILED_PRECONDITION" || status == "ALREADY_EXISTS" || status == "ABORTED") throw Conflict()
            if (status == "PERMISSION_DENIED") {
                throw IOException("Firebase refused access. Update the Firestore rules (README → Cloud sync).")
            }
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrNull()
                throw IOException("Firebase: ${msg ?: "HTTP ${r.code}"}")
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    class NotFound : IOException("Not found")
    class Conflict : IOException("Changed elsewhere")

    // ---------------------------------------------------------------- documents

    /** A stored blob: decrypted text, when it was written, and Firestore's version stamp. */
    data class Doc(val text: String, val updated: Long, val device: String, val version: String?)

    private fun docUrl(path: String) =
        "https://firestore.googleapis.com/v1/projects/$projectId/databases/(default)/documents/$path"

    /** Reads and decrypts [path], or null if it doesn't exist. */
    suspend fun read(path: String, key: ByteArray): Doc? {
        val o = try {
            send(Request.Builder().url(docUrl(path)).get(), token())
        } catch (e: NotFound) {
            return null
        }
        val f = o.optJSONObject("fields") ?: return null
        val data = f.optJSONObject("data")?.optString("stringValue") ?: return null
        return Doc(
            text = decrypt(data, key),
            updated = f.optJSONObject("updated")?.optString("integerValue")?.toLongOrNull() ?: 0L,
            device = f.optJSONObject("device")?.optString("stringValue").orEmpty(),
            version = o.optString("updateTime").ifBlank { null },
        )
    }

    /**
     * Encrypts and writes [text] to [path]. With [ifVersion] the write only succeeds if the
     * document hasn't changed since it was read ([Conflict] otherwise); "" means "must not exist yet".
     */
    suspend fun write(path: String, key: ByteArray, text: String, updated: Long, ifVersion: String? = null, expireAt: Long? = null) {
        val fields = JSONObject()
            .put("data", JSONObject().put("stringValue", encrypt(text, key)))
            .put("updated", JSONObject().put("integerValue", updated.toString()))
            .put("device", JSONObject().put("stringValue", Store.deviceId))
        // Firestore deletes the document by itself after this time when a TTL policy is set on "expireAt".
        if (expireAt != null) fields.put("expireAt", JSONObject().put("timestampValue", rfc3339(expireAt)))
        val body = JSONObject().put("fields", fields)
        var url = docUrl(path)
        when {
            ifVersion == "" -> url += "?currentDocument.exists=false"
            ifVersion != null -> url += "?currentDocument.updateTime=" + java.net.URLEncoder.encode(ifVersion, "UTF-8")
        }
        send(Request.Builder().url(url).patch(body.toString().toRequestBody(json)), token())
    }

    private fun rfc3339(ms: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    suspend fun delete(path: String) {
        runCatching { send(Request.Builder().url(docUrl(path)).delete(), token()) }
    }

    /** Signs in (creating the anonymous account if needed) to check the project is set up. */
    suspend fun check() {
        token()
    }

    // ---------------------------------------------------------------- crypto

    fun randomBytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)

    fun encrypt(text: String, key: ByteArray): String {
        val iv = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return b64(iv + c.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(data: String, key: ByteArray): String {
        val raw = unb64(data)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }

    fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Slow key derivation for short pairing codes. */
    suspend fun keyFromCode(code: String, salt: String): ByteArray = withContext(Dispatchers.Default) {
        val spec = PBEKeySpec(code.toCharArray(), salt.toByteArray(), 60_000, 256)
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
    }
}
