package com.yourfinanceapp.rules.counterparty

import com.yourfinanceapp.rules.RuleResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CounterpartyRulesTest {
    private fun rejected(result: RuleResult<*>) = assertIs<RuleResult.Rejected>(result).violation

    @Test
    fun `AC-CPT-001-01 register`() {
        val names = assertIs<RuleResult.Ok<CounterpartyNames>>(Counterparties.checkNames(" Ana ", "Pérez")).value
        assertEquals(CounterpartyNames("Ana", "Pérez"), names)
        assertEquals("Ana Pérez", names.fullName)
    }

    @Test
    fun `AC-CPT-001-02 last name required`() {
        val violation = rejected(Counterparties.checkNames("Ana", "  "))
        assertEquals("BR-CPT-001", violation.ruleId)
        assertEquals("last_name required", violation.detail)
    }

    @Test
    fun `BR-CPT-001 names of 1 to 50 characters with spaces counted`() {
        assertIs<RuleResult.Ok<*>>(Counterparties.checkNames("A".repeat(50), "B"))
        assertEquals("first_name at most 50 characters", rejected(Counterparties.checkNames("A".repeat(25) + " " + "A".repeat(25), "B")).detail)
        rejected(Counterparties.checkNames(null, "Pérez"))
    }

    @Test
    fun `AC-CPT-001-03 unknown username gives the generic answer`() {
        // Not even a possible username: the same answer as an unknown one.
        assertEquals("BR-CPT-003", rejected(Counterparties.checkUsername("Ana P!")).ruleId)
        assertEquals("ana.p", (Counterparties.checkUsername(" Ana.P ") as RuleResult.Ok).value)
    }

    @Test
    fun `AC-CPT-003-02 remove link`() {
        assertEquals(null, (Counterparties.checkUsername("") as RuleResult.Ok).value)
        assertEquals(null, (Counterparties.checkUsername(null) as RuleResult.Ok).value)
    }

    @Test
    fun `AC-CPT-004-01 delete unused`() {
        assertIs<RuleResult.Ok<Unit>>(Counterparties.checkDelete(CounterpartyReferences()))
    }

    @Test
    fun `AC-CPT-004-02 debt party`() {
        assertEquals("BR-CPT-004", rejected(Counterparties.checkDelete(CounterpartyReferences(debts = 1))).ruleId)
        assertEquals("BR-CPT-004", rejected(Counterparties.checkDelete(CounterpartyReferences(transactions = 1))).ruleId)
        assertEquals("BR-CPT-004", rejected(Counterparties.checkDelete(CounterpartyReferences(plannedPayments = listOf("Rent")))).ruleId)
    }

    @Test
    fun `AC-CPT-002-02 search by any name`() {
        val items = listOf(
            CounterpartyItem("1", "Ana", "Pérez"),
            CounterpartyItem("2", "Luis", "Ana"),
            CounterpartyItem("3", "Luis", "Gómez"),
        )
        // In registry order: by last name.
        assertEquals(listOf("2", "1"), Counterparties.search(items, "ana").map { it.id })
        assertEquals(listOf("2"), Counterparties.search(items, "ana luis").map { it.id })
        assertEquals(listOf("2"), Counterparties.search(items, "luis ana").map { it.id })
        // By last name, then first name: Ana (Luis Ana), Gómez, Pérez.
        assertEquals(listOf("2", "3", "1"), Counterparties.sorted(items).map { it.id })
    }

    @Test
    fun `AC-CPT-004-04 only deleted transactions`() {
        // The counts hold only references that are not deleted (DEC-093).
        assertTrue(Counterparties.checkDelete(CounterpartyReferences(transactions = 0)) is com.yourfinanceapp.rules.RuleResult.Ok)
        assertTrue(Counterparties.checkDelete(CounterpartyReferences(transactions = 1)) is com.yourfinanceapp.rules.RuleResult.Rejected)
    }
}
