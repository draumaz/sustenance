package xyz.draumaz.sustenance.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CalorieFastRule(
    val kcal: Int,
    val hours: Float,
    val enabled: Boolean = kcal > 0,
    val balanceGoal: Float = 0f,
    val fastBreakingCalories: Int = 0,
) {
    val automatic get() = enabled && kcal == 0 && balanceGoal != 0f
    val configured get() = enabled && (kcal > 0 || automatic) && !duration.isZero

    // Only a fixed cutoff replaces the Food card's projected goal, and only for today.
    fun foodCardGoal(dateOffset: Int, defaultGoal: Float?): Float? =
        if (dateOffset == 0 && configured && kcal > 0) kcal.toFloat() else defaultGoal

    // Use the same conversion as FastingNotificationScheduler, including fractional hours.
    val duration: Duration = if (hours.isFinite() && hours > 0f) {
        Duration.ofSeconds((hours * 3600).toLong())
    } else Duration.ZERO
}

data class CalorieFastSnapshot(
    val status: CalorieFast,
    val automaticLimit: Int? = null,
    val remainingKcal: Int? = null,
)

data class MealEnergy(val time: Instant, val kcal: Double)

sealed interface CalorieFast {
    data object Open : CalorieFast
    data class OverLimit(val remainingKcal: Double) : CalorieFast
    data object Unavailable : CalorieFast
    data class Active(val start: Instant, val until: Instant) : CalorieFast
}

/**
 * Reconstruct the crossing from Health Connect instead of persisting a second clock.
 * Edits, deletions and restored meals then work the same way as a fresh local log.
 */
class CalorieFasting(
    private val rules: Flow<CalorieFastRule>,
    changes: Flow<Unit>,
    private val readMeals: suspend (Instant, Instant) -> List<MealEnergy>,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val readBurn: suspend (LocalDate, LocalDateTime) -> Map<LocalDate, Double> = { _, _ -> emptyMap() },
) {
    private val writes = Mutex()

    private suspend fun check(rule: CalorieFastRule, pending: MealEnergy? = null): CalorieFastSnapshot {
        if (!rule.configured) return CalorieFastSnapshot(CalorieFast.Open)
        val instant = now()
        val localZone = zone()
        return try {
            val localNow = instant.atZone(localZone).toLocalDateTime()
            val today = localNow.toLocalDate()
            val logDay = pending?.time?.atZone(localZone)?.toLocalDate() ?: today
            // A meal can restart an overnight fast whose original cutoff is now more
            // than one goal ago. Use the same history window as the regular timer.
            val history = maxOf(rule.duration, Duration.ofDays(30))
            val firstDay = minOf(instant.minus(history).atZone(localZone).toLocalDate(), logDay)
            val from = firstDay.atStartOfDay(localZone).toInstant()
            val logEnd = logDay.plusDays(1).atStartOfDay(localZone).toInstant()
            val meals = readMeals(from, maxOf(instant.plusMillis(1), logEnd))
                .filter { it.time >= from && it.kcal.isFinite() && it.kcal > 0 }
                .sortedBy { it.time }

            // Walk back only through uninterrupted qualifying meals. Earlier days
            // cannot affect this fast, so avoid aggregating their burn data.
            var earliest = instant.minus(rule.duration)
            for (meal in meals.asReversed()) {
                if (meal.time <= earliest) break
                if (meal.time <= instant && meal.kcal >= rule.fastBreakingCalories) {
                    earliest = meal.time.minus(rule.duration)
                }
            }
            val startDay = maxOf(firstDay, minOf(earliest.atZone(localZone).toLocalDate(), logDay))
            val burns = if (rule.automatic) readBurn(startDay, localNow) else emptyMap()
            // Re-evaluate each day's crossing against its own burn, so today's
            // activity can reopen logging without changing yesterday's cutoff.
            fun limitFor(date: LocalDate): Int? = if (!rule.automatic) rule.kcal else
                burns[date]?.let { (it - rule.balanceGoal).coerceAtLeast(0.0).roundToInt() }
            val todayLimit = limitFor(today)
            var logged = 0.0
            var day = startDay
            var crossed = false
            var total = 0.0
            var fast: CalorieFast.Active? = null
            for (meal in meals) {
                val date = meal.time.atZone(localZone).toLocalDate()
                if (date < startDay) continue
                // Reserve calories for future entries without starting their fast early.
                if (date == logDay) logged += meal.kcal
                if (meal.time > instant) continue
                if (date != day) {
                    day = date
                    total = 0.0
                    crossed = false
                }
                total += meal.kcal
                val crossing = !crossed && limitFor(date)?.let { total >= it } == true
                if (crossing) crossed = true
                // Test against the meal's time, even if the original fast has expired
                // by now. A synced or backdated meal can move both ends of the fast.
                val duringFast = fast?.let { meal.time < it.until } == true
                val startsFast = if (duringFast) meal.kcal >= rule.fastBreakingCalories else crossing
                if (startsFast) {
                    fast = CalorieFast.Active(meal.time, meal.time.plus(rule.duration))
                }
            }
            val logLimit = limitFor(logDay)
            val status = when {
                fast != null && fast.until > instant -> fast
                todayLimit == null || (pending != null && logLimit == null) -> CalorieFast.Unavailable
                // Once the fast has run its course, logging reopens as usual.
                day == logDay && crossed -> CalorieFast.Open
                pending != null && logLimit != null && logged + pending.kcal > logLimit ->
                    CalorieFast.OverLimit((logLimit - logged).coerceAtLeast(0.0))
                else -> CalorieFast.Open
            }
            // An overnight fast still blocks logging after the daily total resets.
            // Round down so a fractional remainder never suggests an oversized portion.
            val remaining = when {
                pending != null || todayLimit == null -> null
                status is CalorieFast.Active -> 0
                else -> (todayLimit - logged).coerceAtLeast(0.0).toInt()
            }
            CalorieFastSnapshot(status, todayLimit.takeIf { rule.automatic }, remaining)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A missing read grant is not evidence of an empty day.
            CalorieFastSnapshot(CalorieFast.Unavailable)
        }
    }

    // A second tap must see the first write even before the changes feed catches up.
    suspend fun logIfAllowed(pending: MealEnergy, write: suspend () -> Unit): CalorieFast = writes.withLock {
        val status = check(rules.first(), pending).status
        if (status == CalorieFast.Open) write()
        status
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val snapshot: Flow<CalorieFastSnapshot> = rules.distinctUntilChanged().flatMapLatest { rule ->
        if (!rule.configured) return@flatMapLatest flowOf(CalorieFastSnapshot(CalorieFast.Open))
        changes.onStart { emit(Unit) }.transformLatest<Unit, CalorieFastSnapshot> {
            while (true) {
                val state = check(rule)
                emit(state)
                // Also notice changes to the clock, time zone and future-dated records.
                val remaining = (state.status as? CalorieFast.Active)?.let { Duration.between(now(), it.until).toMillis() }
                delay(remaining?.coerceIn(1L, 60_000L) ?: 60_000L)
            }
        }
    }.distinctUntilChanged()

    val status = snapshot.map { it.status }.distinctUntilChanged()
}
