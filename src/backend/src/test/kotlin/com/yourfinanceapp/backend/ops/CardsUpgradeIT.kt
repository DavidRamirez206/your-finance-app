package com.yourfinanceapp.backend.ops

import com.yourfinanceapp.backend.support.TestDatabase
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** DEC-247: a database whose debit cards were a name of their account gets them as cards when `data.sql` runs again. */
class CardsUpgradeIT {
    private val container = TestDatabase.container
    private val database = "cards_" + UUID.randomUUID().toString().replace("-", "").take(8)

    private fun psql(vararg args: String) =
        container.execInContainer("psql", "-U", container.username, "-d", database, "-v", "ON_ERROR_STOP=1", "-q", "-A", "-t", *args).also { check(it.exitCode == 0) { it.stderr } }.stdout.trim()

    private fun account(user: UUID, id: UUID, type: String, credit: String = "null, null, null") = psql("-c", "insert into app.account (id, user_id, name, description, type, currency, color, credit_limit_minor, interest_rate, rate_type) " +
        "values ('$id', '$user', '$type', '', '$type', 'COP', '#2E7D32', $credit)")

    @Test
    fun `DEC-247 the debit cards kept in their account and the credit cards become cards once, with a version devices download`() {
        check(container.execInContainer("createdb", "-U", container.username, database).exitCode == 0)
        psql("-f", "/data.sql")
        val user = UUID.randomUUID(); val savings = UUID.randomUUID(); val credit = UUID.randomUUID()
        psql("-c", "insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values ('$user', 'uid', 'A', 'B', 'a@example.test', 'ana12345', 'CO', 'COP', 'dot_comma')")
        psql("-c", "select app.seed_user_defaults('$user')")
        account(user, savings, "savings"); account(user, credit, "credit_card", "100000, 24, 'namv'")
        // As it was before: no table of cards, and the name in the account.
        psql("-c", "alter table app.planned_payment drop column card_id cascade; drop table app.card cascade; update app.account set debit_card = 'Visa debit' where id = '$savings'")
        val before = psql("-c", "select last_value from app.change_seq").toLong()
        repeat(2) { psql("-f", "/data.sql") }
        assertEquals(setOf("$savings|debit|Visa debit|$savings", "$credit|credit||"), psql("-c", "select id, kind, name, account_id from app.card").lines().toSet())
        assertEquals("0", psql("-c", "select count(*) from app.card where version <= $before"))
        assertEquals("0", psql("-c", "select count(*) from app.account where debit_card is not null"))
    }

    @Test
    fun `DEC-305 a credit card from before has its days since it was created, where its user is, with a version devices download`() {
        check(container.execInContainer("createdb", "-U", container.username, database).exitCode == 0)
        psql("-f", "/data.sql")
        val user = UUID.randomUUID(); val card = UUID.randomUUID(); val without = UUID.randomUUID()
        psql("-c", "insert into app.app_user (id, firebase_uid, first_name, last_name, email, username, country, local_currency, number_format) values ('$user', 'uid', 'A', 'B', 'a@example.test', 'ana12345', 'CO', 'COP', 'dot_comma')")
        psql("-c", "select app.seed_user_defaults('$user')")
        account(user, card, "credit_card", "100000, 24, 'namv'"); psql("-c", "update app.account set name = 'Visa' where id = '$card'")
        account(user, without, "credit_card", "100000, 24, 'namv'")
        // 23:00 of the 1st in Bogota.
        psql("-c", "update app.account set created_at = '2026-11-02T04:00:00Z' where user_id = '$user'")
        psql("-c", "update app.account set cutoff_day = 15, payment_day = 5 where id = '$card'")
        psql("-c", "alter table app.account drop column cycle_since")
        val before = psql("-c", "select last_value from app.change_seq").toLong()
        repeat(2) { psql("-f", "/data.sql") }
        assertEquals(setOf("$card|2026-11-01|t", "$without||f"), psql("-c", "select id, cycle_since, version > $before from app.account").lines().toSet())
        // One whose days changed keeps its own day.
        psql("-c", "update app.account set cycle_since = '2026-12-20' where id = '$card'")
        psql("-f", "/data.sql")
        assertEquals("2026-12-20", psql("-c", "select cycle_since from app.account where id = '$card'"))
    }
}
