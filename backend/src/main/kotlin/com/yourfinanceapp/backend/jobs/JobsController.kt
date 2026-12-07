package com.yourfinanceapp.backend.jobs

import com.yourfinanceapp.backend.rates.RatesJob
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest

/** Scheduled jobs, called by the scheduler with its token (ADR-0023); never by the app. */
@RestController
class JobsController(private val ratesJob: RatesJob, @Value("\${yfa.jobs.token}") private val token: String) {

    /** Daily job: exchange rates (ADR-0005). */
    @PostMapping("/internal/jobs/daily")
    fun daily(@RequestHeader(name = HEADER, required = false) given: String?): ResponseEntity<Any> {
        // No body and no detail on a refusal; the token is never logged.
        if (!authorized(given)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        return ResponseEntity.ok(ratesJob.run())
    }

    private fun authorized(given: String?): Boolean =
        token.isNotBlank() && given != null && MessageDigest.isEqual(token.toByteArray(), given.toByteArray())

    companion object {
        const val HEADER = "X-Jobs-Token"
    }
}
