package com.yourfinanceapp.rules.notification

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** BR-NOT-010: the server and the phone give the same id to the same notification. */
class NotificationKeysTest {
    private val user = "5b1f7f3e-3b0f-4a5e-9c55-0d1c6a9f0a11"
    private val item = "0c6b7d52-93a5-4d0e-8f3c-2f4f3f3f9d10"
    private val day = LocalDate.of(2026, 4, 1)

    @Test
    fun `BR-NOT-010 the id depends on the user and the key alone`() {
        val key = NotificationKeys.planned(day, item)
        assertEquals("planned_payments:2026-04-01:$item", key)
        assertEquals(NotificationKeys.idOf(user, key), NotificationKeys.idOf(user, key))
        // Written out: an id that changed with a version of the app or of the server would show everything twice.
        assertEquals("de0b8fb7-c30a-32d0-a4d6-f7cec1e0107e", NotificationKeys.idOf(user, key))
        assertNotEquals(NotificationKeys.idOf(user, key), NotificationKeys.idOf(item, key))
        assertNotEquals(NotificationKeys.idOf(user, key), NotificationKeys.idOf(user, NotificationKeys.planned(day.plusDays(1), item)))
    }

    @Test
    fun `BR-NOT-010 each fact has its key, the same the server always used`() {
        assertEquals("planned_payments:share:2026-04-01:$item", NotificationKeys.share(day, item))
        assertEquals("debts:2026-04-01:$item", NotificationKeys.overdue(day, item))
        // The reminder of the due date itself is not the notice that the date passed.
        assertEquals("debts:due:2026-04-01:$item", NotificationKeys.debt(day, item))
        // The reminder of 30 days is the one there was before the user could choose (DEC-204): it keeps its key.
        assertEquals("warranties:2026-04-01:$item", NotificationKeys.warranty(day, item, 30))
        assertEquals("warranties:2026-04-01:$item:7", NotificationKeys.warranty(day, item, 7))
        assertEquals("usage_reminder:2026-04-01", NotificationKeys.usage(day))
        assertEquals("accounts:minimum:$item:c1", NotificationKeys.balance(AlertKind.MINIMUM, item, "c1"))
        assertEquals("accounts:maximum:$item:c1", NotificationKeys.balance(AlertKind.MAXIMUM, item, "c1"))
        assertEquals("budgets:exceeded:$item:c1", NotificationKeys.budget(true, item, "c1"))
        assertEquals("budgets:tendency:$item:c1", NotificationKeys.budget(false, item, "c1"))
        assertEquals("goals:$item:c1", NotificationKeys.goal(item, "c1"))
        assertEquals("goals:half:$item:c1", NotificationKeys.goalHalfway(item, "c1"))
        assertEquals("weekly_summary:2026-04-06", NotificationKeys.week(LocalDate.of(2026, 4, 6)))
    }
}
