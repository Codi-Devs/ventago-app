package com.teco.ventago.features.expenses.ui.list

import com.teco.ventago.features.expenses.domain.models.Expense
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExpenseListCursorTest {
    @Test
    fun firstPageDoesNotSendACursor() {
        val previous = Expense(id = 80, emissionDate = "2026-11-01T15:00:00Z")
        assertNull(expenseListCursor(1, previous))
    }

    @Test
    fun nextPageContinuesAfterTheLastExpense() {
        val previous = Expense(id = 80, emissionDate = "2026-11-01T15:00:00Z")
        assertEquals(previous, expenseListCursor(2, previous))
    }

    @Test
    fun aMissingDateDoesNotInventACursor() {
        assertNull(expenseListCursor(2, Expense(id = 80)))
    }
}
