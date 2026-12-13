package com.yourfinanceapp.backend.common.db

import com.zaxxer.hikari.HikariDataSource
import jakarta.annotation.PreDestroy
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * Database access as `yfa_system`, the role of scheduled jobs and cross-user steps (ADR-0022): it sees
 * every row, so nothing that serves a user's request may use it. The connection is opened on first use.
 */
@Component
class SystemDatabase(
    @Value("\${spring.datasource.url}") private val url: String,
    @Value("\${yfa.system-db.username}") private val username: String,
    @Value("\${yfa.system-db.password}") private val password: String,
) {
    private val dataSource = lazy {
        HikariDataSource().also {
            it.jdbcUrl = url
            it.username = username
            it.password = password
            it.maximumPoolSize = 2
            // As the main pool: renewed before Supabase's pooler closes idle connections.
            it.maxLifetime = 300_000
            it.idleTimeout = 120_000
            it.keepaliveTime = 60_000
            it.minimumIdle = 1
            it.poolName = "system"
            // Row values of error details stay out of exception messages and logs.
            it.addDataSourceProperty("logServerErrorDetail", "false")
        }
    }
    private val jdbc by lazy { JdbcClient.create(dataSource.value) }
    private val template by lazy { TransactionTemplate(DataSourceTransactionManager(dataSource.value)) }

    /** Runs [block] in one transaction. */
    fun <T> run(block: (JdbcClient) -> T): T = template.execute { Holder(block(jdbc)) }!!.value

    @PreDestroy
    fun close() {
        if (dataSource.isInitialized()) dataSource.value.close()
    }

    private class Holder<T>(val value: T)
}
