package com.yourfinanceapp.backend.currencies.infrastructure

import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.common.events.ChangeNotices
import com.yourfinanceapp.backend.currencies.application.RatesJob
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** ADR-0038: scheduling inside the backend, for the rates only. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("yfa.rates.schedule.enabled", havingValue = "true", matchIfMissing = true)
class RatesScheduling

/**
 * ADR-0038: every 8 hours the latest rates are stored (ADR-0005) and, when there are new ones, every user's
 * devices are told to download them (ADR-0029).
 */
@Component
@ConditionalOnProperty("yfa.rates.schedule.enabled", havingValue = "true", matchIfMissing = true)
class RatesSchedule(private val rates: RatesJob, private val system: SystemDatabase, private val notices: ChangeNotices) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT8H")
    fun run() {
        try {
            val result = rates.run()
            if (result.ratesStored == 0) return
            val users = system.run { db ->
                db.sql("select distinct user_id from app.device where push_token is not null").query(UUID::class.java).list()
            }
            notices.announce(users)
            log.info("rates schedule stored={} told={}", result.ratesStored, users.size)
        } catch (e: RuntimeException) {
            // The next run, or the daily job, tries again.
            log.warn("rates schedule failed error={}", e.javaClass.simpleName)
        }
    }
}
