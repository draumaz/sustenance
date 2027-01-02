package xyz.draumaz.sustenance.data

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalorieFastingTest {
    private val trigger = Instant.parse("2026-03-08T02:00:00Z") // Saturday 18:00 in Los Angeles
    private val zone = ZoneId.of("America/Los_Angeles")
    private var now = trigger
    private val rules = MutableStateFlow(CalorieFastRule(1800, 16f))
    private val changes = MutableSharedFlow<Unit>()
    private val meals = mutableListOf<MealEnergy>()

    private fun gate() = CalorieFasting(rules, changes, { start, end ->
        meals.filter { it.time >= start && it.time < end }
    }, { now }, { zone })

    private val today = trigger.atZone(zone).toLocalDate()
    private val burns = mutableMapOf(today to 2000.0)
    private fun dynamicGate() = CalorieFasting(
        rules, changes, { _, _ -> meals }, { now }, { zone },
        readBurn = { _, _ -> burns },
    )

    @Test fun `only a fixed enabled cutoff overrides todays Food card`() {
        val fixed = CalorieFastRule(1600, 16f, enabled = true, balanceGoal = 300f)
        assertEquals(1600f, fixed.foodCardGoal(0, 2200f))
        assertEquals(1600f, fixed.foodCardGoal(0, null))
        assertEquals(2200f, fixed.foodCardGoal(1, 2200f))
        assertEquals(2200f, fixed.copy(enabled = false).foodCardGoal(0, 2200f))
        assertEquals(2200f, fixed.copy(kcal = 0).foodCardGoal(0, 2200f))
        assertEquals(2200f, fixed.copy(hours = 0f).foodCardGoal(0, 2200f))
    }

    @Test fun `allowance counts all portions including later entries and never rounds up`() = runBlocking {
        val gate = gate()
        assertEquals(1800, gate.snapshot.first().remainingKcal)
        meals += MealEnergy(trigger.minusSeconds(86400), 400.0)
        meals += MealEnergy(trigger, 1400.25)
        meals += MealEnergy(trigger.plusSeconds(60), 100.0)
        assertEquals(299, gate.snapshot.first().remainingKcal)
        meals += MealEnergy(trigger, 500.0)
        assertEquals(0, gate.snapshot.first().remainingKcal)
        now = trigger.plusSeconds(8 * 3600)
        assertEquals(0, gate.snapshot.first().remainingKcal)
        now = trigger.plusSeconds(16 * 3600)
        assertEquals(0, gate.snapshot.first().remainingKcal)
        // The later portion became a qualifying meal one minute after the cutoff.
        now = now.plusSeconds(60)
        assertEquals(1800, gate.snapshot.first().remainingKcal)
        rules.value = rules.value.copy(enabled = false)
        assertEquals(null, gate.snapshot.first().remainingKcal)
    }

    @Test fun `automatic allowance follows burn and hides missing data`() = runBlocking {
        val gate = dynamicGate()
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f)
        meals += MealEnergy(now, 1660.0)
        assertEquals(40, gate.snapshot.first().remainingKcal)
        burns[today] = 2100.0
        assertEquals(140, gate.snapshot.first().remainingKcal)
        burns.clear()
        assertEquals(null, gate.snapshot.first().remainingKcal)
    }

    @Test fun `live burn and signed goals change the limit until manually overridden`() = runBlocking {
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f)
        withTimeout(5000) {
            val states = dynamicGate().snapshot.produceIn(this)
            assertEquals(1700, states.receive().automaticLimit)
            burns[today] = 2150.0
            changes.emit(Unit)
            assertEquals(1850, states.receive().automaticLimit)
            rules.value = rules.value.copy(balanceGoal = -200f)
            assertEquals(2350, states.receive().automaticLimit)
            rules.value = rules.value.copy(kcal = 1750)
            assertEquals(1750, states.receive().remainingKcal)
            meals += MealEnergy(now, 1750.0)
            changes.emit(Unit)
            assertTrue(states.receive().status is CalorieFast.Active)
            rules.value = rules.value.copy(enabled = false)
            assertEquals(CalorieFastSnapshot(CalorieFast.Open), states.receive())
            states.cancel()
        }
    }

    @Test fun `save rechecks burn and further activity can reopen logging`() = runBlocking {
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f)
        meals += MealEnergy(now, 1660.0)
        val gate = dynamicGate()
        val meal = MealEnergy(now, 100.0)
        assertEquals(CalorieFast.OverLimit(40.0), gate.logIfAllowed(meal) { error("saved") })
        burns[today] = 2060.0
        assertEquals(CalorieFast.Open, gate.logIfAllowed(meal) { meals += meal })
        assertTrue(gate.status.first() is CalorieFast.Active)
        burns[today] = 2100.0
        assertEquals(CalorieFast.Open, gate.status.first())
    }

    @Test fun `midnight uses the prior days own burn for an ongoing fast`() = runBlocking {
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f)
        now = trigger.plusSeconds(8 * 3600)
        burns[today.plusDays(1)] = 400.0
        meals += MealEnergy(trigger, 1650.0)
        assertEquals(CalorieFast.Open, dynamicGate().status.first())
        meals += MealEnergy(trigger, 50.0)
        assertTrue(dynamicGate().status.first() is CalorieFast.Active)
    }

    @Test fun `zero available calories differs from missing burn or no goal`() = runBlocking {
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f)
        val gate = dynamicGate()
        burns[today] = 100.0
        assertEquals(0, gate.snapshot.first().automaticLimit)
        assertEquals(CalorieFast.OverLimit(0.0),
            gate.logIfAllowed(MealEnergy(now, 1.0)) { error("saved") })
        burns.clear()
        assertEquals(CalorieFast.Unavailable, gate.status.first())
        rules.value = rules.value.copy(balanceGoal = 0f)
        assertEquals(CalorieFast.Open, gate.status.first())
        rules.value = rules.value.copy(kcal = 1500, balanceGoal = 300f)
        assertEquals(CalorieFast.OverLimit(1500.0),
            gate.logIfAllowed(MealEnergy(now, 1501.0)) { error("saved") })
    }

    @Test fun `fractional goal matches the general fasting clock`() {
        assertEquals(4680L, CalorieFastRule(1800, 1.3f).duration.seconds)
    }

    @Test fun `overshoot leaves the fast open and a corrected portion can save`() = runBlocking {
        meals += MealEnergy(now.minusSeconds(60), 1760.0)
        val gate = gate()
        assertEquals(CalorieFast.OverLimit(40.0),
            gate.logIfAllowed(MealEnergy(now, 100.0)) { error("overshoot saved") })
        assertEquals(CalorieFast.Open, gate.status.first())
        val corrected = MealEnergy(now, 40.0)
        assertEquals(CalorieFast.Open, gate.logIfAllowed(corrected) { meals += corrected })
        assertEquals(CalorieFast.Active(now, now.plusSeconds(16 * 3600)), gate.status.first())
    }

    @Test fun `later meals count toward the limit without starting an early fast`() = runBlocking {
        meals += MealEnergy(now.plusSeconds(60), 1799.75)
        val gate = gate()
        assertEquals(CalorieFast.OverLimit(0.25),
            gate.logIfAllowed(MealEnergy(now, 0.5)) { error("overshoot saved") })
        assertEquals(CalorieFast.Open, gate.status.first())
    }

    @Test fun `threshold meal saves and blocks subsequent writes through midnight and DST`() = runBlocking {
        meals += MealEnergy(trigger.minusSeconds(9 * 3600), 1200.0)
        val gate = gate()
        assertEquals(CalorieFast.Open, gate.status.first())
        assertEquals(CalorieFast.Open, gate.logIfAllowed(MealEnergy(trigger, 600.0)) { meals += MealEnergy(trigger, 600.0) })
        val until = Instant.parse("2026-03-08T18:00:00Z")
        val fast = CalorieFast.Active(trigger, until)
        assertEquals(fast, gate.logIfAllowed(MealEnergy(now, 100.0)) { error("second meal saved") })
        now = until.minusMillis(1)
        assertEquals(fast, gate().status.first())
        now = until
        var logged = false
        assertEquals(CalorieFast.Open, gate().logIfAllowed(MealEnergy(now, 100.0)) { logged = true })
        assertTrue(logged)
    }

    @Test fun `local days are separate and future or missing meals cannot start a fast`() = runBlocking {
        meals += MealEnergy(Instant.parse("2026-03-07T07:59:59Z"), 1700.0)
        meals += MealEnergy(trigger, 1799.75)
        meals += MealEnergy(trigger, Double.NaN)
        meals += MealEnergy(trigger.plusSeconds(5), 100.0)
        assertEquals(CalorieFast.Open, gate().status.first())
        now = now.plusSeconds(5)
        assertEquals(CalorieFast.Active(now, now.plusSeconds(16 * 3600)), gate().status.first())
    }

    @Test fun `latest qualifying meal restarts the timer and lock but a completed fast stays open`() = runBlocking {
        rules.value = CalorieFastRule(1800, 1.5f, fastBreakingCalories = 100)
        val later = trigger.plusSeconds(1200)
        val unlock = later.plusSeconds(5400)
        meals += MealEnergy(later, 100.0)
        meals += MealEnergy(trigger, 800.0)
        meals += MealEnergy(trigger.minusSeconds(7200), 1000.0)
        meals += MealEnergy(later.plusSeconds(60), 99.9)
        meals += MealEnergy(later.plusSeconds(120), 0.0)
        meals += MealEnergy(unlock, 2000.0)
        now = trigger
        assertEquals(CalorieFast.Active(trigger, trigger.plusSeconds(5400)), gate().status.first())
        now = later.plusSeconds(180)
        val restarted = CalorieFast.Active(later, unlock)
        assertEquals(restarted, gate().status.first())
        now = trigger.plusSeconds(5400)
        assertEquals(restarted, gate().logIfAllowed(MealEnergy(now, 10.0)) { error("unlocked early") })
        now = unlock
        assertEquals(CalorieFast.Open, gate().status.first())
    }

    @Test fun `automatic cutoff follows the later meal even after the original unlock`() = runBlocking {
        rules.value = CalorieFastRule(0, 16f, enabled = true, balanceGoal = 300f, fastBreakingCalories = 50)
        burns[today] = 1800.0
        val midnight = today.atStartOfDay(zone).toInstant()
        val cutoff = midnight.plusSeconds(30 * 60)
        val lastMeal = midnight.plusSeconds(10 * 3600)
        meals += MealEnergy(cutoff, 1550.0)
        meals += MealEnergy(lastMeal, 400.0)
        meals += MealEnergy(lastMeal.plusSeconds(3 * 3600), 5.0)
        now = lastMeal.plusSeconds(4 * 3600)
        val expected = CalorieFast.Active(lastMeal, lastMeal.plusSeconds(16 * 3600))
        assertEquals(expected, dynamicGate().status.first())
        now = cutoff.plusSeconds(16 * 3600)
        assertEquals(expected, dynamicGate().status.first())
        meals.removeAt(1)
        assertEquals(CalorieFast.Open, dynamicGate().status.first())
    }

    @Test fun `chain of restarts crosses midnight and survives the original days leaving the goal window`() = runBlocking {
        val duration = rules.value.duration
        meals += MealEnergy(trigger, 1800.0)
        val second = trigger.plusSeconds(15 * 3600)
        val third = second.plusSeconds(15 * 3600)
        meals += MealEnergy(second, 150.0)
        meals += MealEnergy(third, 100.0)
        now = third.plusSeconds(12 * 3600)
        assertEquals(CalorieFast.Active(third, third.plus(duration)), gate().status.first())
        rules.value = rules.value.copy(fastBreakingCalories = 101)
        assertEquals(CalorieFast.Open, gate().status.first())
        rules.value = rules.value.copy(fastBreakingCalories = 0)
        meals.removeAt(1)
        assertEquals(CalorieFast.Open, gate().status.first())
    }

    @Test fun `sync deletion and a goal change refresh the live lock`() = runBlocking {
        withTimeout(5000) {
            val states = gate().status.produceIn(this)
            assertEquals(CalorieFast.Open, states.receive())
            meals += MealEnergy(trigger, 1801.0)
            changes.emit(Unit)
            assertEquals(CalorieFast.Active(trigger, trigger.plusSeconds(16 * 3600)), states.receive())
            rules.value = CalorieFastRule(1800, 12f)
            assertEquals(CalorieFast.Active(trigger, trigger.plusSeconds(12 * 3600)), states.receive())
            meals.clear()
            changes.emit(Unit)
            assertEquals(CalorieFast.Open, states.receive())
            states.cancel()
        }
    }

    @Test fun `concurrent saves serialize the read and write`() = runBlocking {
        val gate = gate()
        val attempts = List(2) {
            async { gate.logIfAllowed(MealEnergy(trigger, 1000.0)) { yield(); meals += MealEnergy(trigger, 1000.0) } }
        }
        assertEquals(1, attempts.map { it.await() }.count { it == CalorieFast.Open })
        assertEquals(1, meals.size)
    }

    @Test fun `disabled mode needs no nutrition read and missing access does not bypass a lock`() = runBlocking {
        val gate = CalorieFasting(rules, changes, { _, _ -> throw SecurityException() })
        var written = false
        assertEquals(CalorieFast.Unavailable, gate.logIfAllowed(MealEnergy(now, 100.0)) { written = true })
        assertFalse(written)
        rules.value = CalorieFastRule(0, 16f)
        assertEquals(CalorieFast.Open, gate.logIfAllowed(MealEnergy(now, 100.0)) { written = true })
        assertTrue(written)
        rules.value = CalorieFastRule(100, 0f)
        assertEquals(CalorieFast.Open, gate.status.first())
    }

    @Test(expected = CancellationException::class)
    fun `cancelled reads propagate`() {
        runBlocking {
            CalorieFasting(rules, changes, { _, _ -> throw CancellationException() }).logIfAllowed(MealEnergy(now, 100.0)) { error("saved") }
        }
    }
}
