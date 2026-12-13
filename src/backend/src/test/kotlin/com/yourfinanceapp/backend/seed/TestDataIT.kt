package com.yourfinanceapp.backend.seed

import com.yourfinanceapp.backend.common.commands.CommandProcessor
import com.yourfinanceapp.backend.common.db.SystemDatabase
import com.yourfinanceapp.backend.support.FakeRateProvider
import com.yourfinanceapp.backend.support.IntegrationTest
import com.yourfinanceapp.backend.support.TestUser
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired

class TestDataIT : IntegrationTest() {
    @Autowired private lateinit var commands: CommandProcessor
    @Autowired private lateinit var system: SystemDatabase
    @Autowired private lateinit var provider: FakeRateProvider

    private fun count(user: TestUser, sql: String): Long = asUser(user) { db -> db.sql(sql).query(Long::class.java).single() }

    @Test
    fun `the test data goes in through the rules, fills every kind of record and is removed without touching the user's own data`() {
        provider.reset()
        val start = LocalDate.now().minusMonths(8)
        for (d in 0..270 step 1) provider.publish(start.plusDays(d.toLong()).toString(), "USD" to "0.00025", "EUR" to "0.00023")
        val ana = registerUser()
        val own = UUID.randomUUID()
        assertEquals("accepted", command(ana, "CreateAccount", mapOf("id" to own, "name" to "Mine", "description" to "", "type" to "cash", "currency" to "COP", "color" to "#0094CE", "initialBalanceMinor" to 1000)).outcome)
        val other = registerUser()

        val data = TestData(commands, system, mapper, ZoneId.of("America/Bogota"))
        assertEquals(0, data.seed(ana.id))

        assertEquals(5L, count(ana, "select count(*) from app.account where description = 'Datos de prueba'"))
        assertTrue(count(ana, "select count(*) from app.transaction where type = 'income'") >= 6)
        assertTrue(count(ana, "select count(*) from app.transaction where type = 'transfer'") >= 12)
        assertTrue(count(ana, "select count(*) from app.debt") >= 3)
        assertTrue(count(ana, "select count(*) from app.debt_record where action = 'repay'") >= 2)
        assertTrue(count(ana, "select count(*) from app.occurrence where state = 'confirmed'") >= 3)
        assertEquals(1L, count(ana, "select count(*) from app.budget"))
        assertEquals(1L, count(ana, "select count(*) from app.goal"))
        assertEquals(0L, count(other, "select count(*) from app.transaction"))

        assertEquals(5, TestData(commands, system, mapper, ZoneId.of("America/Bogota")).remove(ana.id))
        assertEquals(0L, count(ana, "select count(*) from app.account where description = 'Datos de prueba'"))
        assertEquals(0L, count(ana, "select count(*) from app.debt"))
        assertEquals(0L, count(ana, "select count(*) from app.budget"))
        assertEquals(1L, count(ana, "select count(*) from app.account where id = '$own'"))
    }
}
