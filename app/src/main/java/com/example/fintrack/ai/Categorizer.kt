package com.example.fintrack.ai

import android.content.Context
import com.example.fintrack.data.Cats
import com.example.fintrack.data.AppDao
import com.example.fintrack.data.Rule
import com.example.fintrack.util.Prefs

data class Cat(val name: String, val conf: Float, val sources: List<String> = emptyList()) { val evidence: String get() = if (sources.isEmpty()) "" else "Online merchant research: " + sources.joinToString(" | ") }

/** Swap AI providers by implementing this interface. */
interface Categorizer {
    suspend fun categorize(merchant: String, amount: Double): Cat?
}

fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

suspend fun learn(d: AppDao, merchant: String, cat: String) {
    val n = norm(merchant)
    if (n.length >= 2) d.putRule(Rule(n, cat))
}

suspend fun learnTx(d: AppDao, t: com.example.fintrack.data.Tx, cat: String) {
    if (t.merchant.isNotBlank() && !t.merchant.equals(t.app, true)) learn(d, t.merchant, cat)
}

class LocalCategorizer(private val d: AppDao) : Categorizer {
    private val kw = linkedMapOf(
        "Food" to listOf("kfc", "mcdonald", "starbucks", "restoran", "restaurant", "cafe", "kopi", "mamak", "nasi", "grabfood", "foodpanda", "shopeefood", "pizza", "domino", "subway", "texas chicken", "secret recipe", "zus", "tealive", "gong cha", "chagee", "mydin", "tesco", "lotus", "aeon big", "giant", "jaya grocer", "village grocer", "99 speedmart", "bakery", "burger", "sushi", "warung", "kedai makan", "bubble tea"),
        "Health" to listOf("pharmacy", "farmasi", "watsons", "guardian", "klinik", "clinic", "hospital", "dental", "caring", "kpj", "pantai", "medic"),
        "Education" to listOf("universiti", "university", "sekolah", "school", "tuition", "kolej", "college", "udemy", "coursera", "yuran", "tadika"),
        "Entertainment" to listOf("netflix", "spotify", "disney", "tgv", "gsc", "cinema", "steam", "youtube", "playstation", "hbo", "viu", "karaoke", "bowling"),
        "Bills" to listOf("tnb", "tenaga", "syabas", "air selangor", "indah water", "unifi", "maxis", "celcom", "digi", "u mobile", "astro", "cukai", "insurance", "takaful", "great eastern", "prudential", "allianz", "jompay", "telekom", "sewa"),
        "Shopping" to listOf("shopee", "lazada", "zalora", "uniqlo", "h m", "ikea", "mr diy", "popular", "tiktok shop", "decathlon", "miniso", "padini", "amazon"),
        "Transport" to listOf("grab", "petronas", "shell", "petron", "caltex", "bhp", "touch n go", "toll", "rapidkl", "mrt", "lrt", "ktm", "parking", "mybas", "maxim", "indrive", "airasia", "ktmb", "taxi")
    )

    private val whole = setOf("digi", "steam", "shell", "giant", "lotus", "popular", "caring", "grab", "zus", "viu", "hbo", "mrt", "lrt", "ktm", "toll", "taxi", "sewa", "bhp", "gsc", "tgv", "tnb")

    override suspend fun categorize(merchant: String, amount: Double): Cat? {
        val n = norm(merchant)
        if (n.isBlank()) return null
        d.rulesNow().firstOrNull { it.merchant == n || (it.merchant.length >= 5 && Regex("\\b" + Regex.escape(it.merchant) + "\\b").containsMatchIn(n)) }
            ?.let { return Cat(it.category, 0.97f) }
        for ((c, words) in kw) if (words.any { w -> Regex("\\b" + Regex.escape(w) + (if (w in whole) "\\b" else "")).containsMatchIn(n) }) return Cat(c, 0.92f)
        return null
    }
}

class HybridCategorizer(ctx: Context, d: AppDao) : Categorizer {
    private val prefs = Prefs(ctx)
    private val local = LocalCategorizer(d)
    private val research = MerchantResearch(ctx, prefs)
    override suspend fun categorize(merchant: String, amount: Double): Cat? = categorize(merchant, amount, true)
    suspend fun categorize(merchant: String, amount: Double, allowOnline: Boolean): Cat? {
        val l = local.categorize(merchant, amount)
        if (l != null && l.conf >= 0.85f) return l
        val ai = if (allowOnline && prefs.aiReady) research.lookup(merchant) else null
        return ai ?: l ?: Cat("Others", 0f)
    }
}
