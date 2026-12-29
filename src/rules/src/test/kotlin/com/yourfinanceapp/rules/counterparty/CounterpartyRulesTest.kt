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
    fun `AC-CPT-001-02 a person without a last name`() {
        for (none in listOf(null, "", "  ")) assertEquals(CounterpartyNames("Ana", ""), assertIs<RuleResult.Ok<CounterpartyNames>>(Counterparties.checkNames("Ana", none)).value)
        assertEquals("Ana", CounterpartyNames("Ana", "").fullName)
        // The name is still required, and a last name that is given is still checked.
        assertEquals("BR-CPT-001" to "first_name required", rejected(Counterparties.checkNames(" ", "")).let { it.ruleId to it.detail })
        assertEquals("BR-CPT-001" to "last_name at most 50 characters", rejected(Counterparties.checkNames("Ana", "P".repeat(51))).let { it.ruleId to it.detail })
        assertEquals("BR-XCT-018", rejected(Counterparties.checkNames("Ana", "<b>x</b>")).ruleId)
    }

    @Test
    fun `BR-CPT-001 names of 1 to 50 characters with spaces counted`() {
        assertIs<RuleResult.Ok<*>>(Counterparties.checkNames("A".repeat(50), "B"))
        assertEquals("first_name at most 50 characters", rejected(Counterparties.checkNames("A".repeat(25) + " " + "A".repeat(25), "B")).detail)
        rejected(Counterparties.checkNames(null, "Pérez"))
    }

    @Test
    fun `BR-CPT-003 only a friend can be linked`() {
        assertIs<RuleResult.Ok<Unit>>(Counterparties.checkLinkTarget(isFriend = true))
        assertEquals("BR-CPT-003", rejected(Counterparties.checkLinkTarget(isFriend = false)).ruleId)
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

    @Test
    fun `AC-CPT-001-05 a company needs only its name`() {
        assertEquals(CounterpartyNames("Éxito", ""), (Counterparties.check(CounterpartyKind.COMPANY, " Éxito ", null) as com.yourfinanceapp.rules.RuleResult.Ok).value)
        assertEquals("Éxito", CounterpartyNames("Éxito", "").fullName)
        fun detail(kind: CounterpartyKind, name: String) = (Counterparties.check(kind, name, "") as com.yourfinanceapp.rules.RuleResult.Rejected).violation.let { it.ruleId to it.detail }
        assertEquals("BR-CPT-001" to "company_name required", detail(CounterpartyKind.COMPANY, " "))
        assertEquals("BR-CPT-001" to "bank_name required", detail(CounterpartyKind.BANK, ""))
        // Listed by the name it has, among the last names of the people.
        val listed = Counterparties.sorted(listOf(CounterpartyItem("1", "Ana", "Pérez"), CounterpartyItem("2", "Netflix", ""), CounterpartyItem("3", "Luis", "Gómez")))
        assertEquals(listOf("3", "2", "1"), listed.map { it.id })
    }

    @Test
    fun `AC-CPT-003-04 a person becomes a company unless a friend is linked, and a bank stays one`() {
        fun of(from: CounterpartyKind, to: CounterpartyKind, linked: Boolean = false) = (Counterparties.checkKind(from, to, linked) as? com.yourfinanceapp.rules.RuleResult.Rejected)?.violation?.detail
        assertEquals(null, of(CounterpartyKind.PERSON, CounterpartyKind.COMPANY))
        assertEquals(null, of(CounterpartyKind.COMPANY, CounterpartyKind.PERSON))
        assertEquals("linked", of(CounterpartyKind.PERSON, CounterpartyKind.COMPANY, linked = true))
        assertEquals("kind", of(CounterpartyKind.BANK, CounterpartyKind.COMPANY))
        assertEquals("kind", of(CounterpartyKind.PERSON, CounterpartyKind.BANK))
        assertEquals(CounterpartyKind.COMPANY, CounterpartyKind.ofOrNull("company"))
    }
}
