package xyz.draumaz.sustenance.scan

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import xyz.draumaz.sustenance.BuildConfig
import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import xyz.draumaz.sustenance.util.runCatchingCancellable
import java.net.HttpURLConnection
import java.net.URL

internal sealed interface ProductLookup {
    data class Match(val product: ScannedFood) : ProductLookup
    data object Missing : ProductLookup
    data object Unavailable : ProductLookup
}

private class RateLimited(val seconds: Long) : Exception()

internal class OpenFoodFactsClient(
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val fetch: suspend (String) -> ProductLookup = ::fetchProduct,
) {
    // Serialize lookup and cache access. A phone camera can see the same item hundreds of times.
    private val mutex = Mutex()
    private val cache = linkedMapOf<String, Pair<Long, ProductLookup>>()
    private var retryAfter = 0L

    suspend fun lookup(code: String): ProductLookup = mutex.withLock {
        if (!validGtin(code)) return ProductLookup.Missing
        val now = clock()
        cache[code]?.let { (until, result) -> if (now < until) return result }
        if (now < retryAfter) return ProductLookup.Unavailable
        val response = runCatchingCancellable { fetch(code) }
        val result = response.getOrNull() ?: ProductLookup.Unavailable
        if (result == ProductLookup.Unavailable) {
            val limit = response.exceptionOrNull() as? RateLimited
            retryAfter = clock() + (limit?.seconds ?: 5L) * 1000
        } else {
            if (cache.size >= 32) cache.remove(cache.keys.first())
            cache[code] = now + 300_000 to result
        }
        result
    }
}

private suspend fun fetchProduct(code: String): ProductLookup = withContext(Dispatchers.IO) {
    val fields = "product_name,brands,nutriments,serving_quantity,serving_quantity_unit,serving_size,product_quantity_unit"
    val url = URL("https://world.openfoodfacts.org/api/v2/product/$code.json?fields=$fields")
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.setRequestProperty("User-Agent", "Sustenance/${BuildConfig.VERSION_NAME} (https://github.com/draumaz/sustenance)")
        connection.connectTimeout = 4_000
        connection.readTimeout = 5_000
        when (connection.responseCode) {
            200 -> {
                val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                json.optJSONObject("product")?.let(::parseProduct)?.let { ProductLookup.Match(it) }
                    ?: ProductLookup.Missing
            }
            404 -> ProductLookup.Missing
            429 -> throw RateLimited(connection.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(5, 3600) ?: 60L)
            else -> ProductLookup.Unavailable
        }
    } finally {
        connection.disconnect()
    }
}

internal fun parseProduct(product: JSONObject): ScannedFood? {
    val title = product.optString("product_name").trim().takeUnless { it.isBlank() || it == "null" } ?: return null
    val brand = product.optString("brands").substringBefore(',').trim().takeUnless { it == "null" }.orEmpty()
    val name = if (title.startsWith(brand, ignoreCase = true)) title else "$brand $title"
    val fields = FoodDetails(name = if (name.startsWith("$brand ", ignoreCase = true)) name.drop(brand.length + 1) else title,
        brand = brand.takeUnless { it.equals(title, ignoreCase = true) }.orEmpty())
    val facts = product.optJSONObject("nutriments") ?: return null
    val size = product.optString("serving_size")
    val unit = product.optString("serving_quantity_unit").lowercase()
    val liquid = unit == "ml" || product.optString("product_quantity_unit").equals("ml", ignoreCase = true) ||
        Regex("""(?i)\d\s*ml\b""").containsMatchIn(size)
    val serving = product.optDouble("serving_quantity").takeIf { (unit == "g" || unit.isBlank()) && it in 1.0..10000.0 }
        ?: Regex("""(?i)(\d+(?:[.,]\d+)?)\s*g\b""").find(size)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()

    fun read(basis: String, quantity: Double, servingUnit: String = "g"): ScannedFood? {
        fun nutrient(key: String) = facts.optDouble("${key}_$basis").takeIf { it.isFinite() && it >= 0 }
        val kcal = nutrient("energy-kcal") ?: nutrient("energy-kj")?.div(4.184) ?: return null
        // OFF's normalized fields are in grams, including sodium, regardless of the label unit.
        val food = FoodNutrients(
            foodItem = name, servingSize = "$quantity$servingUnit", calories = kcal,
            protein = nutrient("proteins") ?: return null, fat = nutrient("fat") ?: return null,
            carbs = nutrient("carbohydrates-total") ?: nutrient("carbohydrates") ?: return null,
            sugar = nutrient("sugars"), fiber = nutrient("fiber"), saturatedFat = nutrient("saturated-fat"),
            sodium = nutrient("sodium")?.times(1000) ?: nutrient("salt")?.times(400),
            caffeineMg = nutrient("caffeine")?.times(1000)?.takeIf { it <= 10_000 },
            source = FoodSource.OPEN_FOOD_FACTS,
        )
        return ScannedFood(quantity, food, fields).takeIf { it.valid() }
    }
    // Only use explicit per-serving values for liquids. A 100 g basis cannot be
    // converted to ml without knowing the density.
    if (liquid) {
        val ml = product.optDouble("serving_quantity").takeIf { unit == "ml" && it in 1.0..10000.0 }
            ?: return null
        return read("serving", ml, "ml")
    }
    val base = read("100g", 100.0)
    if (serving == null) return base
    if (serving !in 1.0..10000.0) return null
    return read("serving", serving) ?: base?.scaledTo(serving)
}

/** Expand UPC-E before check-digit validation. Keep leading zeros for database lookup. */
internal fun expandUpce(code: String): String? {
    if (code.length != 8 || code.first() !in '0'..'1' || code.any { it !in '0'..'9' }) return null
    val n = code[6]
    return when (n) {
        in '0'..'2' -> code.take(3) + n + "0000" + code.substring(3, 6)
        '3' -> code.take(4) + "00000" + code.substring(4, 6)
        '4' -> code.take(5) + "00000" + code[5]
        else -> code.take(6) + "0000" + n
    } + code.last()
}

internal fun validGtin(code: String): Boolean {
    if (code.length !in setOf(8, 12, 13) || code.any { it !in '0'..'9' } || code.all { it == '0' }) return false
    return code.reversed().mapIndexed { i, digit -> digit.digitToInt() * if (i % 2 == 0) 1 else 3 }.sum() % 10 == 0
}

/** Suppress the same code until it actually leaves the viewfinder, including after dismissal. */
internal class StableBarcode {
    private var candidate: String? = null
    private var since = 0L
    private var lastSeen = 0L
    private var reported: String? = null

    fun accept(code: String?, now: Long): String? {
        if (now - lastSeen > 800) {
            reported = null
            candidate = null
        }
        if (code == null || !validGtin(code)) return null
        lastSeen = now
        if (candidate != code) {
            candidate = code
            since = now
        }
        if (now - since < 400 || reported == code) return null
        reported = code
        return code
    }
}
