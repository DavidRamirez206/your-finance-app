package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.chat.application.ChatRetention
import com.yourfinanceapp.backend.budgets.application.BudgetsJob
import com.yourfinanceapp.backend.currencies.application.RatesJob
import com.yourfinanceapp.backend.goals.application.ChallengesJob
import com.yourfinanceapp.backend.notifications.application.RemindersJob
import com.yourfinanceapp.backend.planned.application.PlannedPaymentsJob
import java.security.MessageDigest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

/** What the daily job did. */
data class DailyJobResult(
    val ratesStored: Int, val datesFetched: Int, val transactionsFilled: Int, val occurrencesCreated: Int, val deletedChatTextsErased: Int = 0,
    val challengesClosed: Int = 0,
)

/** What the hourly job did. */
data class HourlyJobResult(val plannedPaymentReminders: Int, val usageReminders: Int, val overdueDebts: Int, val budgetsEvaluated: Int = 0, val warrantyReminders: Int = 0)

/** Scheduled jobs, called by the scheduler with its token (ADR-0023); never by the app. */
@RestController
class JobsController(
    private val ratesJob: RatesJob,
    private val plannedPaymentsJob: PlannedPaymentsJob,
    private val remindersJob: RemindersJob,
    private val budgetsJob: BudgetsJob,
    private val chatRetention: ChatRetention,
    private val challengesJob: ChallengesJob,
    @Value("\${yfa.jobs.token}") private val token: String,
) {

    /** Daily job: exchange rates (ADR-0005), the horizon of planned payments (ADR-0024) and old deleted chat texts (DEC-157). */
    @PostMapping("/internal/jobs/daily")
    fun daily(@RequestHeader(name = HEADER, required = false) given: String?): ResponseEntity<Any> {
        // No body and no detail on a refusal; the token is never logged.
        if (!authorized(given)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        val rates = ratesJob.run()
        return ResponseEntity.ok(
            DailyJobResult(rates.ratesStored, rates.datesFetched, rates.transactionsFilled, plannedPaymentsJob.run(), chatRetention.run(), challengesJob.run()),
        )
    }

    /**
     * Every hour on the hour: the scheduled notifications (BR-NOT-006) each user has due at that time of
     * the user's day (BR-NOT-005). Calling it twice in the same hour sends nothing more.
     */
    @PostMapping("/internal/jobs/hourly")
    fun hourly(@RequestHeader(name = HEADER, required = false) given: String?): ResponseEntity<Any> {
        if (!authorized(given)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        val sent = remindersJob.run()
        return ResponseEntity.ok(HourlyJobResult(sent.plannedPayments, sent.usage, sent.overdueDebts, budgetsJob.run(), sent.warranties))
    }

    private fun authorized(given: String?): Boolean =
        token.isNotBlank() && given != null && MessageDigest.isEqual(token.toByteArray(), given.toByteArray())

    companion object {
        const val HEADER = "X-Jobs-Token"
    }
}
