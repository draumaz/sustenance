package xyz.draumaz.sustenance.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.draumaz.sustenance.notifications.CaloricBalanceNotificationScheduler.Decision

class CaloricBalanceNotificationTest {

    private val today = "2026-12-25"
    private val yesterday = "2026-12-24"

    @Test
    fun disabledOrZeroGoalAlwaysCancels() {
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = false,
                todayBalance = 600f,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 600f,
                todayFood = 1200f,
                balanceGoal = 0f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertFalse(CaloricBalanceNotificationScheduler.isGoalMet(todayBalance = 500f, todayFood = 1200f, balanceGoal = 0f))
    }

    @Test
    fun deficitGoalRequiresFoodLoggedToday() {
        // Morning BMR before breakfast must not trigger the deficit notification.
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 600f,
                todayFood = 0f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertFalse(CaloricBalanceNotificationScheduler.isGoalMet(todayBalance = 600f, todayFood = 0f, balanceGoal = 500f))
    }

    @Test
    fun deficitGoalTriggersAtOrAboveTargetOnceFoodIsLogged() {
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 499f,
                todayFood = 300f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.NOTIFY,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 500f,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.NOTIFY,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 650f,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        // Surplus while targeting deficit does not trigger.
        assertFalse(CaloricBalanceNotificationScheduler.isGoalMet(todayBalance = -200f, todayFood = 2000f, balanceGoal = 500f))
    }

    @Test
    fun surplusGoalTriggersAtOrBelowNegativeTarget() {
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = -499f,
                todayFood = 2500f,
                balanceGoal = -500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.NOTIFY,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = -500f,
                todayFood = 2500f,
                balanceGoal = -500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.NOTIFY,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = -700f,
                todayFood = 2700f,
                balanceGoal = -500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        // Deficit while targeting surplus does not trigger.
        assertFalse(CaloricBalanceNotificationScheduler.isGoalMet(todayBalance = 300f, todayFood = 1500f, balanceGoal = -500f))
        assertTrue(CaloricBalanceNotificationScheduler.isGoalMet(todayBalance = -500f, todayFood = 2500f, balanceGoal = -500f))
    }

    @Test
    fun notifiesAtMostOncePerDayAndResetsNextDay() {
        assertEquals(
            Decision.CANCEL,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 600f,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = today,
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.NOTIFY,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 600f,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = yesterday,
                todayDate = today,
            ),
        )
    }

    @Test
    fun unknownReadingsKeepExistingWork() {
        assertEquals(
            Decision.KEEP,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = null,
                todayFood = 1200f,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
        assertEquals(
            Decision.KEEP,
            CaloricBalanceNotificationScheduler.decide(
                enabled = true,
                todayBalance = 600f,
                todayFood = null,
                balanceGoal = 500f,
                lastNotifiedDate = "",
                todayDate = today,
            ),
        )
    }
}
