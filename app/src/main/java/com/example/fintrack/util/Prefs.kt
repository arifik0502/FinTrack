package com.example.fintrack.util

import android.content.Context
import android.util.Base64
import com.example.fintrack.BuildConfig
import com.example.fintrack.parser.Parsers
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class Prefs(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply() // 0 sys,1 light,2 dark
    var threshold: Float get() = p.getFloat("thr", 0.75f); set(v) = p.edit().putFloat("thr", v).apply()
    var warnPct: Int get() = p.getInt("warn", 80); set(v) = p.edit().putInt("warn", v).apply()

    // --- AI: key and proxy token are encrypted with the Android Keystore ---
    var userKey: String
        get() {
            p.getString("gkey_enc", null)?.let { return Vault.dec(it) ?: "" }
            val legacy = p.getString("gkey", "") ?: ""
            if (legacy.isNotEmpty()) { userKey = legacy; p.edit().remove("gkey").apply() }
            return legacy
        }
        set(v) = putSecret("gkey_enc", v.trim()).also { p.edit().remove("gkey").apply() }
    val geminiKey: String get() = userKey
    var proxyUrl: String
        get() = p.getString("proxy", null) ?: BuildConfig.PROXY_URL
        set(v) = p.edit().putString("proxy", v.trim()).apply()
    var proxyToken: String
        get() = p.getString("ptok_enc", null)?.let { Vault.dec(it) } ?: ""
        set(v) = putSecret("ptok_enc", v.trim())
    val aiReady: Boolean get() = proxyUrl.startsWith("https://") || geminiKey.isNotBlank()
    var geminiModel: String get() = p.getString("gmodel", "gemini-flash-latest")?.ifBlank { "gemini-flash-latest" } ?: "gemini-flash-latest"; set(v) = p.edit().putString("gmodel", v.trim()).apply()

    private fun putSecret(k: String, v: String) {
        try { p.edit().apply { if (v.isEmpty()) remove(k) else putString(k, Vault.enc(v)) }.apply() } catch (e: Exception) { android.util.Log.w("Prefs", "secret save failed", e) }
    }

    // --- Lock ---
    var lockOn: Boolean get() = p.getBoolean("lock", false); set(v) = p.edit().putBoolean("lock", v).apply()
    var bioOn: Boolean get() = p.getBoolean("bio", false); set(v) = p.edit().putBoolean("bio", v).apply()
    var lockDelay: Int get() = p.getInt("lockdelay", 30); set(v) = p.edit().putInt("lockdelay", v).apply() // seconds in background before re-lock
    var secure: Boolean get() = p.getBoolean("secure", true); set(v) = p.edit().putBoolean("secure", v).apply() // FLAG_SECURE
    var defAccount: Long get() = p.getLong("defacc", 2L); set(v) = p.edit().putLong("defacc", v).apply()

    fun hasPin() = !p.getString("pin", "").isNullOrEmpty()

    private fun pbkdf2(pin: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256)).encoded
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iter = 120_000
        p.edit().putString("pin", "v2:$iter:${b64(salt)}:${b64(pbkdf2(pin, salt, iter))}")
            .remove("fails").remove("lockuntil").apply()
    }

    /** Milliseconds left in the brute-force lockout (0 = not locked out). */
    fun lockedMs(): Long = maxOf(0L, p.getLong("lockuntil", 0L) - System.currentTimeMillis())

    fun checkPin(pin: String): Boolean {
        if (lockedMs() > 0) return false
        val s = p.getString("pin", "") ?: return false
        val ok = try {
            val parts = s.split(":")
            if (parts[0] == "v2") MessageDigest.isEqual(pbkdf2(pin, unb64(parts[2]), parts[1].toInt()), unb64(parts[3]))
            else MessageDigest.isEqual(sha(parts.getOrElse(0) { "" } + pin).toByteArray(), parts.getOrElse(1) { "" }.toByteArray()) // legacy
        } catch (e: Exception) { false }
        if (ok) {
            p.edit().remove("fails").remove("lockuntil").apply()
            if (!s.startsWith("v2:")) setPin(pin) // upgrade legacy hash
        } else {
            val f = p.getInt("fails", 0) + 1
            val e = p.edit().putInt("fails", f)
            if (f >= 5) e.putLong("lockuntil", System.currentTimeMillis() + minOf(30_000L shl minOf(f - 5, 7), 3_600_000L))
            e.apply()
        }
        return ok
    }

    // --- Notification sender allowlist ---
    var onlyFinance: Boolean get() = p.getBoolean("onlyfin", true); set(v) = p.edit().putBoolean("onlyfin", v).apply()
    private fun lines(k: String): List<String> = (p.getString(k, "") ?: "").split("\n").filter { it.isNotBlank() }
    fun extraAllowed(): List<String> = lines("allow")
    fun isAllowed(pkg: String) = !onlyFinance || pkg in Parsers.appNames.keys || pkg in extraAllowed()
    fun allowPkg(pkg: String) {
        p.edit().putString("allow", (extraAllowed() + pkg).distinct().joinToString("\n"))
            .putString("seen", lines("seen").filterNot { it.substringBefore("|") == pkg }.joinToString("\n")).apply()
    }
    fun removeAllowed(pkg: String) = p.edit().putString("allow", extraAllowed().filterNot { it == pkg }.joinToString("\n")).apply()
    fun noteSeen(pkg: String, label: String) {
        val cur = lines("seen")
        if (cur.any { it.substringBefore("|") == pkg }) return
        p.edit().putString("seen", (cur + "$pkg|${label.replace("\n", " ")}").takeLast(15).joinToString("\n")).apply()
    }
    fun seen(): List<Pair<String, String>> = lines("seen").map { it.substringBefore("|") to it.substringAfter("|") }
}
