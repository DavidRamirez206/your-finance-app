package com.yourfinanceapp.backend.support

import java.sql.DriverManager
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.MountableFile

/**
 * One PostgreSQL for the whole test run, built only from `db/data.sql`. The script is applied
 * twice, which proves on every run that it is still idempotent.
 */
object TestDatabase {
    const val BACKEND_PASSWORD = "backend-test"
    const val SYSTEM_PASSWORD = "system-test"

    val container: PostgreSQLContainer<*> by lazy {
        val script = System.getProperty("yfa.dataSql") ?: error("yfa.dataSql is not set")
        PostgreSQLContainer("postgres:16-alpine")
            .withCopyFileToContainer(MountableFile.forHostPath(script), "/data.sql")
            .also { postgres ->
                postgres.start()
                repeat(2) { run ->
                    val result = postgres.execInContainer(
                        "psql", "-U", postgres.username, "-d", postgres.databaseName, "-v", "ON_ERROR_STOP=1", "-q", "-f", "/data.sql",
                    )
                    check(result.exitCode == 0) { "data.sql failed on run ${run + 1}: ${result.stderr}" }
                }
                DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { connection ->
                    connection.createStatement().use {
                        it.execute("alter role yfa_backend with password '$BACKEND_PASSWORD'")
                        it.execute("alter role yfa_system with password '$SYSTEM_PASSWORD'")
                    }
                }
            }
    }

    /** Runs a statement as the database owner, for data that requests cannot write (for example exchange rates). */
    fun asOwner(sql: String) {
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
    }

    /** The first column of the first row of a query run as the database owner, as text. */
    fun queryAsOwner(sql: String): String =
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rows -> check(rows.next()) { "no rows: $sql" }; rows.getString(1) }
            }
        }
}
