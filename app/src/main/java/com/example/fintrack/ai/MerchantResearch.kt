package com.example.fintrack.ai

import android.content.Context
import com.example.fintrack.data.Cats
import com.example.fintrack.util.Prefs
import com.example.fintrack.util.Vault
import com.example.fintrack.util.sha
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Conservative privacy filter: unclear recipients remain manual review. */
object MerchantPrivacy {
    private val business = Regex("""\b(sdn\s*\.?\s*bhd|berhad|bhd|enterprise|trading|services|restaurant|restoran|cafe|kedai|store|mart|shop|market|pharmacy|farmasi|clinic|klinik|hotel|bakery|station|retail|supermarket|resources|industries|holdings|limited|ltd|llc|motor|workshop|dental|management)\b""", RegexOption.IGNORE_CASE)
    private val sensitive = Regex("""@|\b(?:otp|tac|pin|password|account|reference|ref|transfer|duitnow|recipient|bin|binti|a/c|mykad|nr ic)\b|\d{3,}""", RegexOption.IGNORE_CASE)
    private val allowed = Regex("""[a-zA-Z0-9 &.'()-]+""")
    fun clean(raw: String): String? {
        if (raw.length !in 3..100 || sensitive.containsMatchIn(raw) || !business.containsMatchIn(raw) || !allowed.matches(raw)) return null
        return raw.trim().replace(Regex("\\s+"), " ").takeIf { it.length >= 3 }
    }
}

class MerchantResearch(private val ctx: Context, private val prefs: Prefs) {
    private val cache = ctx.applicationContext.getSharedPreferences("merchant_research_cache", Context.MODE_PRIVATE)
    fun clear() { cache.edit().clear().apply() }
    private fun decode(j: JSONObject): Cat? {
        val category = j.optString("category")
        val confidence = j.optDouble("confidence", 0.0)
        if (category !in Cats.all || category == "Others" || !confidence.isFinite() || confidence !in 0.85..1.0) return null
        val a = j.optJSONArray("sources") ?: return null
        val urls = (0 until minOf(a.length(), 4)).map { a.optString(it) }
            .filter { it.startsWith("https://") && it.length <= 300 }.distinct()
        return if (urls.isEmpty()) null else Cat(category, confidence.toFloat(), urls)
    }

    suspend fun lookup(raw: String): Cat? = withContext(Dispatchers.IO) {
        val merchant = MerchantPrivacy.clean(raw) ?: return@withContext null
        if (!prefs.aiReady) return@withContext null
        val key = sha(norm(merchant))
        val old = runCatching { cache.getString(key, null)?.let { Vault.dec(it) }?.let { JSONObject(it) } }.getOrNull()
        if (old != null && System.currentTimeMillis() - old.optLong("cachedAt") in 0L..2_592_000_000L) {
            decode(old)?.let { return@withContext it }
        }
        var c: HttpURLConnection? = null
        try {
            c = URL(prefs.researchUrl).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 30000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-app-token", prefs.researchToken)
            c.outputStream.use { it.write(JSONObject().put("merchant", merchant).toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode != 200) return@withContext null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            if (body.length > 8192) return@withContext null
            val j = JSONObject(body)
            val cat = decode(j) ?: return@withContext null
            runCatching {
                val safe = JSONObject().put("category",cat.name).put("confidence",cat.conf.toDouble())
                    .put("sources",JSONArray(cat.sources)).put("cachedAt",System.currentTimeMillis())
                if(cache.all.size >= 1000 && !cache.contains(key)) cache.edit().clear().apply()
                cache.edit().putString(key,Vault.enc(safe.toString())).apply()
            }
            cat
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        finally { c?.disconnect() }
    }
}
