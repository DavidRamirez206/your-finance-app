package com.yourfinanceapp.backend.ops

import com.yourfinanceapp.backend.support.TestDatabase
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.testcontainers.utility.MountableFile

/**
 * `scripts/reset-data.sql` on a database of its own, in the test container: with data in every kind of
 * table, it refuses without the confirmation, and with it leaves only the catalogs and the structure.
 */
class ResetDataIT {
    private val container = TestDatabase.container
    private val database = "reset_" + UUID.randomUUID().toString().replace("-", "").take(8)

    private fun psql(vararg args: String) =
        container.execInContainer("psql", "-U", container.username, "-d", database, "-v", "ON_ERROR_STOP=1", "-q", "-A", "-t", *args)

    private fun query(sql: String): String = psql("-c", sql).also { check(it.exitCode == 0) { it.stderr } }.stdout.trim()

    private val catalogs = listOf("currency", "exchange_rate", "account_type", "transaction_type", "payment_method", "notification_type", "card_kind", "icon_catalog", "default_category")

    private fun rowsByTable(): Map<String, Long> = query(
        "select string_agg(tablename, ' ') from pg_tables where schemaname = 'app'",
    ).split(' ').associateWith { query("select count(*) from app.\"$it\"").toLong() }

    @Test
    fun `the reset needs its confirmation and leaves only the catalogs`() {
        check(container.execInContainer("createdb", "-U", container.username, database).exitCode == 0)
        container.copyFileToContainer(MountableFile.forHostPath(System.getProperty("yfa.resetSql")), "/reset-data.sql")
        check(psql("-f", "/data.sql").exitCode == 0)
        // Two users with data: profile, defaults, an account, a transaction, a friendship, a chat, a streak day.
        val (ana, luis) = UUID.randomUUID() to UUID.randomUUID()
        for ((id, handle) in listOf(ana to "ana", luis to "luis")) {
            query("insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values ('$id', 'uid-$handle', 'A', 'B', '$handle@example.test', '$handle${id.toString().take(6)}', 'CO', 'COP', 'dot_comma')")
            query("select app.seed_user_defaults('$id')")
        }
        query("insert into app.exchange_rate (rate_date, currency, units_per_usd, source) values ('2026-03-10', 'COP', 4000, 'banrep') on conflict do nothing")
        query("insert into app.streak_day (user_id, day) values ('$ana', '2026-03-10')")
        query("insert into app.friendship (id, user_low, user_high) values (gen_random_uuid(), least('$ana'::uuid, '$luis'::uuid), greatest('$ana'::uuid, '$luis'::uuid))")
        query("insert into app.notification (id, user_id, type, title, body) values (gen_random_uuid(), '$ana', 'accounts', 'T', 'B')")
        val before = rowsByTable()
        assertTrue(before.filterKeys { it !in catalogs }.values.sum() > 0, "there is user data to delete")

        // Without the confirmation nothing is deleted.
        val refused = psql("-f", "/reset-data.sql")
        assertTrue(refused.exitCode != 0 && refused.stderr.contains("reset refused"), refused.stderr)
        assertEquals(before, rowsByTable())

        // With it, only the catalogs keep rows; a second run is harmless.
        repeat(2) {
            val done = psql("-c", "set yfa.confirm_reset = 'delete every user'", "-f", "/reset-data.sql")
            assertEquals(0, done.exitCode, done.stderr)
        }
        val after = rowsByTable()
        assertEquals(emptyMap(), after.filter { (table, rows) -> table !in catalogs && rows > 0 })
        for (catalog in catalogs) assertEquals(before.getValue(catalog), after.getValue(catalog), catalog)
        // The structure is untouched: data.sql runs again and a new user registers.
        assertEquals(0, psql("-f", "/data.sql").exitCode)
        query("insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values (gen_random_uuid(), 'uid-new', 'N', 'U', 'new@example.test', 'newuser1', 'CO', 'COP', 'dot_comma')")
    }
}
