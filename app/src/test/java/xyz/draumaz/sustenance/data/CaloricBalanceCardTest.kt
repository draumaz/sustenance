package xyz.draumaz.sustenance.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS")
class CaloricBalanceCardTest {
    private fun card(goal: Float, burned: Float = 1375f): String {
        val manager = HealthConnectManager(RuntimeEnvironment.getApplication())
        val food = MetricSummary(Metric.FOOD, "1,655kcal", null, true, true, listOf(1655f), goal = 1169f)
        val balance = MetricSummary(
            Metric.CALORIC_BALANCE, "+280kcal", null, true, true,
            listOf(burned - 1655f), goal = goal,
        )
        return manager.withFoodLeftOnBalance(listOf(food, balance)).last().value
    }

    @Test fun deficitUsesLiveBalanceInsteadOfProjectedFoodBudget() {
        assertEquals("+280kcal (1,280 kcal over)", card(1000f))
    }

    @Test fun surplusAllowsMoreFood() {
        assertEquals("+280kcal (220 kcal left to eat)", card(-500f))
    }

    @Test fun noBalanceGoalKeepsTheFoodBudget() {
        assertEquals("+280kcal (486 kcal over)", card(0f))
    }
}
