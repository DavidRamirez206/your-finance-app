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

    private const val SUPABASE_ROLES = "create role anon nologin; create role authenticated nologin; create role service_role nologin;"
    private const val EXPOSE_TO_DATA_API = "grant usage on schema app to anon, authenticated, service_role; " +
        "grant all on all tables in schema app to anon, authenticated, service_role; " +
        "grant execute on all functions in schema app to public, anon, authenticated, service_role;"

    val container: PostgreSQLContainer<*> by lazy {
        val script = System.getProperty("yfa.dataSql") ?: error("yfa.dataSql is not set")
        PostgreSQLContainer("postgres:16-alpine")
            .withCopyFileToContainer(MountableFile.forHostPath(script), "/data.sql")
            .also { postgres ->
                postgres.start()
                fun psql(vararg args: String) = postgres.execInContainer(
                    "psql", "-U", postgres.username, "-d", postgres.databaseName, "-v", "ON_ERROR_STOP=1", "-q", *args,
                )
                // The roles Supabase's Data API runs as exist in every Supabase project.
                check(psql("-c", SUPABASE_ROLES).exitCode == 0) { "roles could not be created" }
                repeat(2) { run ->
                    val result = psql("-f", "/data.sql")
                    check(result.exitCode == 0) { "data.sql failed on run ${run + 1}: ${result.stderr}" }
                    // As if the schema had been exposed by hand: the next run must take every grant back.
                    if (run == 0) check(psql("-c", EXPOSE_TO_DATA_API).exitCode == 0) { "grants could not be given" }
                }
                DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { connection ->
                    connection.createStatement().use {
                        it.execute("alter role yfa_backend with password '$BACKEND_PASSWORD'")
                        it.execute("alter role yfa_system with password '$SYSTEM_PASSWORD'")
                    }
                }
            }
    }

    /** Applies data.sql again, as after a change, on the database as it is now. */
    fun reapply() {
        val result = container.execInContainer("psql", "-U", container.username, "-d", container.databaseName, "-v", "ON_ERROR_STOP=1", "-q", "-f", "/data.sql")
        check(result.exitCode == 0) { "data.sql failed: ${result.stderr}" }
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
