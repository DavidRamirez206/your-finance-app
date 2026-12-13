package com.yourfinanceapp.rules.debt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DebtNotesTest {
    @Test
    fun `DEC-174 the automatic description comes first and the user's note below it`() {
        assertEquals("Le presté a Luis 100.000,00 COP", DebtNotes.combine("Le presté a Luis 100.000,00 COP", null))
        assertEquals("Le presté a Luis 100.000,00 COP\nPara el viaje", DebtNotes.combine("Le presté a Luis 100.000,00 COP", "  Para el viaje "))
    }

    @Test
    fun `DEC-174 when both do not fit, the user chooses`() {
        assertNull(DebtNotes.combine("Banco Uno me prestó 1.000.000,00 COP", "x".repeat(480)))
        assertEquals(500, DebtNotes.combine("a".repeat(10), "b".repeat(489))!!.length)
    }
}
