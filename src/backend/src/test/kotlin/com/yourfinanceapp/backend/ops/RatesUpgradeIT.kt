package com.yourfinanceapp.backend.ops

import com.yourfinanceapp.backend.support.TestDatabase
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** DEC-275: a database whose rates had two decimals keeps them all, with room for four, when `data.sql` runs again. */
class RatesUpgradeIT {
    private val container = TestDatabase.container
    private val database = "rates_" + UUID.randomUUID().toString().replace("-", "").take(8)

    private fun psql(vararg args: String) =
        container.execInContainer("psql", "-U", container.username, "-d", database, "-v", "ON_ERROR_STOP=1", "-q", "-A", "-t", *args).also { check(it.exitCode == 0) { it.stderr } }.stdout.trim()

    @Test
    fun `DEC-275 the stored rates stay as they were and take four decimals from then on`() {
        check(container.execInContainer("createdb", "-U", container.username, database).exitCode == 0)
        psql("-f", "/data.sql")
        val user = UUID.randomUUID(); val card = UUID.randomUUID()
        psql("-c", "insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values ('$user', 'uid', 'A', 'B', 'a@example.test', 'ana12345', 'CO', 'COP', 'dot_comma')")
        psql("-c", "select app.seed_user_defaults('$user')")
        psql("-c", "insert into app.account (id, user_id, name, description, type, currency, color, credit_limit_minor, interest_rate, rate_type, cash_advance_rate) values ('$card', '$user', 'Visa', '', 'credit_card', 'COP', '#2E7D32', 100000, 24.5, 'namv', 36)")
        // As it was before.
        psql("-c", "create domain app.interest_rate as numeric(5,2) check (value between 0 and 100)")
        for (column in listOf("account alter column interest_rate", "account alter column cash_advance_rate", "debt alter column interest_rate", "debt alter column monthly_rate")) {
            psql("-c", "alter table app.$column type app.interest_rate")
        }
        assertEquals("24.50|36.00", psql("-c", "select interest_rate, cash_advance_rate from app.account"))
        repeat(2) { psql("-f", "/data.sql") }
        assertEquals("24.5000|36.0000", psql("-c", "select interest_rate, cash_advance_rate from app.account"))
        psql("-c", "update app.account set interest_rate = 2.1594")
        assertEquals("2.1594", psql("-c", "select interest_rate from app.account"))
        assertEquals("0", psql("-c", "select count(*) from pg_type where typname = 'interest_rate'"))
        assertEquals("percent_rate", psql("-c", "select string_agg(distinct domain_name, ',') from information_schema.columns where table_schema = 'app' and column_name in ('interest_rate', 'cash_advance_rate') or table_schema = 'app' and table_name = 'debt' and column_name = 'monthly_rate'"))
    }
}
