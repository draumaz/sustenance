package xyz.draumaz.sustenance.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import xyz.draumaz.sustenance.BuildConfig
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import xyz.draumaz.sustenance.util.runCatchingCancellable
import java.time.Instant
import java.util.UUID

internal data class CaffeineLog(
    val id: UUID,
    val food: String,
    val mg: Double,
    val time: Instant,
    val estimated: Boolean,
) {
    companion object {
        fun from(id: UUID, food: FoodNutrients, servings: Double, time: Instant): CaffeineLog? {
            val mg = food.totalCaffeineMg(servings) ?: return null
            val name = food.foodItem.trim().replace(Regex("""\s+"""), " ").take(120)
            if (name.isBlank()) return null
            return CaffeineLog(id, name, mg, time, food.source == FoodSource.AI)
        }
    }
}

/** The receiver checks our signature too. Never send meal details to a lookalike provider. */
internal class Tabletka(private val context: Context) {
    val target = if (BuildConfig.DEBUG) "xyz.draumaz.tabletka.debug" else "xyz.draumaz.tabletka"
    private val authority = "$target.caffeine"

    suspend fun available(): Boolean = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val pm = context.packageManager
            val provider = pm.resolveContentProvider(authority, 0)
            provider?.packageName == target && provider.exported &&
                pm.checkSignatures(context.packageName, target) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)
    }

    enum class Result { SAVED, NOTIFICATIONS_BLOCKED, FAILED }

    suspend fun send(log: CaffeineLog): Result = withContext(Dispatchers.IO) {
        if (!available()) return@withContext Result.FAILED
        runCatchingCancellable {
            val data = Bundle().apply {
                putString("food", log.food)
                putDouble("mg", log.mg)
                putLong("timeMs", log.time.toEpochMilli())
                putBoolean("estimated", log.estimated)
            }
            val reply = context.contentResolver.call(authority, "logCaffeineV1", log.id.toString(), data)
            when {
                reply?.getBoolean("saved") != true -> Result.FAILED
                reply.getBoolean("notificationsBlocked") -> Result.NOTIFICATIONS_BLOCKED
                else -> Result.SAVED
            }
        }.getOrDefault(Result.FAILED)
    }
}
