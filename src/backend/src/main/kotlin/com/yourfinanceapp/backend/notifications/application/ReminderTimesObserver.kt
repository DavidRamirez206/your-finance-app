package com.yourfinanceapp.backend.notifications.application

import com.yourfinanceapp.backend.common.commands.CommandContext
import com.yourfinanceapp.backend.common.commands.CommandObserver
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/** What decides when the next reminder comes may have changed: a time, a planned payment, a debt, a time zone or a new user. */
data object ReminderTimesChanged

/** ADR-0043: once one of these commands is stored, the backend sets its timer for the next reminder again. */
@Component
class ReminderTimesObserver(private val events: ApplicationEventPublisher) : CommandObserver {
    override val types = setOf(
        "UpdateNotificationPreferences", "CreatePlannedPayment", "UpdatePlannedPayment",
        // A debt with a time of its own: a new one, other reminders, another date, or one that is owed again (BR-DBT-023).
        "CreateDebt", "SetDebtReminders", "ExtendDebtDueDate", "AnswerLinkedChange", "ForgiveDebt", "DeleteDebtMovement",
    )

    override fun after(context: CommandContext) = events.publishEvent(ReminderTimesChanged)
}
