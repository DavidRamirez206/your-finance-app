package com.yourfinanceapp.rules.ledger

import com.yourfinanceapp.rules.RuleResult
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class OccurredOnTest {
    // 03:00 UTC of the 20th is still the 19th in Bogotá.
    private val recorded = Instant.parse("2026-12-20T03:00:00Z")
    private val zone = "America/Bogota"
    private fun d(text: String) = LocalDate.parse(text)
    private fun check(day: String?) = OccurredOn.check(day?.let(::d), recorded, zone)
    private fun kept(day: String?) = assertIs<RuleResult.Ok<LocalDate?>>(check(day)).value
    private fun refused(day: String) = assertIs<RuleResult.Rejected>(check(day)).violation.let { it.ruleId to it.detail }

    @Test
    fun `AC-TRX-010-03 the day is one of the last 30 in the user's zone, and today needs none`() {
        assertEquals(null, kept(null))
        assertEquals(null, kept("2026-12-19"))
        assertEquals(d("2026-12-18"), kept("2026-12-18"))
        assertEquals(d("2026-11-19"), kept("2026-11-19"))
        assertEquals("BR-TRX-030" to "the date is more than 30 days ago", refused("2026-11-18"))
        assertEquals("BR-TRX-030" to "the date is in the future", refused("2026-12-20"))
    }

    @Test
    fun `BR-TRX-030 it happened that day at the time it was recorded`() {
        assertEquals(recorded, OccurredOn.instant(null, recorded, zone))
        assertEquals(Instant.parse("2026-12-11T03:00:00Z"), OccurredOn.instant(d("2026-12-10"), recorded, zone))
    }
}
