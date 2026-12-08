package com.yourfinanceapp.backend.common.jobs

import com.yourfinanceapp.backend.common.web.ErrorHandling
import java.util.UUID
import org.slf4j.Logger

/**
 * Runs one user's part of a scheduled job: a failure is logged (class and frames, never the message) and
 * skipped, so one user's data never stops the job for everyone else. The next run tries that user again.
 */
inline fun <T> isolated(log: Logger, job: String, userId: UUID?, fallback: T, block: () -> T): T = try {
    block()
} catch (e: RuntimeException) {
    log.error("{} failed for one item user={} error={} at={}", job, userId, ErrorHandling.rootClass(e), ErrorHandling.frames(e))
    fallback
}
