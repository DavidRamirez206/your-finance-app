package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.currencies.RatesJob
import com.yourfinanceapp.backend.planned.PlannedPaymentsJob
import java.security.MessageDigest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

/** What the daily job did. */
data class DailyJobResult(val ratesStored: Int, val datesFetched: Int, val transactionsFilled: Int, val occurrencesCreated: Int)

/** Scheduled jobs, called by the scheduler with its token (ADR-0023); never by the app. */
@RestController
class JobsController(
    private val ratesJob: RatesJob,
    private val plannedPaymentsJob: PlannedPaymentsJob,
    @Value("\${yfa.jobs.token}") private val token: String,
) {

    /** Daily job: exchange rates (ADR-0005), then the horizon of planned payments (ADR-0024). */
    @PostMapping("/internal/jobs/daily")
    fun daily(@RequestHeader(name = HEADER, required = false) given: String?): ResponseEntity<Any> {
        // No body and no detail on a refusal; the token is never logged.
        if (!authorized(given)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        val rates = ratesJob.run()
        return ResponseEntity.ok(DailyJobResult(rates.ratesStored, rates.datesFetched, rates.transactionsFilled, plannedPaymentsJob.run()))
    }

    private fun authorized(given: String?): Boolean =
        token.isNotBlank() && given != null && MessageDigest.isEqual(token.toByteArray(), given.toByteArray())

    companion object {
        const val HEADER = "X-Jobs-Token"
    }
}
