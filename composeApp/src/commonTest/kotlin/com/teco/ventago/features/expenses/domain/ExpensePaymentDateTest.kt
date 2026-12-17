package com.teco.ventago.features.expenses.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ExpensePaymentDateTest {
    private val today = "2026-12-14"

    @Test
    fun aNewPaymentStartsOnTheInvoiceEmissionDate() {
        assertEquals("2026-03-15", initialExpensePaymentDate("2026-03-15", today))
        assertEquals("2026-03-15", initialExpensePaymentDate("2026-03-15T00:00:00-05:00", today))
    }

    @Test
    fun withoutAnEmissionDateThePaymentStartsToday() {
        assertEquals(today, initialExpensePaymentDate("", today))
        assertEquals(today, initialExpensePaymentDate(null, today))
    }

    @Test
    fun anEmissionDateAfterTodayIsCappedAtToday() {
        assertEquals(today, initialExpensePaymentDate("2026-12-20", today))
    }

    @Test
    fun aChosenPaymentDateIsKeptWhenTheEmissionDateChanges() {
        assertEquals(
            "2026-03-10",
            expensePaymentDateValue("2026-03-20", today, "2026-03-10")
        )
        assertEquals(
            "2026-04-01",
            expensePaymentDateValue("2026-03-15T00:00:00-05:00", today, "2026-04-01T00:00:00-05:00")
        )
    }
}
