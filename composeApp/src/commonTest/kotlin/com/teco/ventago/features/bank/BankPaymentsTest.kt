package com.teco.ventago.features.bank

import com.teco.ventago.features.expenses.domain.models.requests.InitialExpensePaymentRequest
import com.teco.ventago.features.expenses.domain.models.requests.UpsertExpensePaymentRequest
import com.teco.ventago.features.orders.domain.models.requests.CreateOrderPayment
import com.teco.ventago.features.orders.domain.models.requests.ManualPaymentItemRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class BankPaymentsTest {
    @Test
    fun missingBankAccountFallsBackToUnassigned() {
        val choices = listOf(null, account)
        assertEquals(0, bankAccountIndex(choices, 99))
        assertEquals(0, bankAccountIndex(choices, null))
        assertEquals(1, bankAccountIndex(choices, account.id))
    }

    private val wire = Json { encodeDefaults = true }
    private val account = BankAccount(8, "Caja", "savings", "1234", "banco_general", "USD", true)

    @Test
    fun onlyCompatibleAccountsAndMethods() {
        listOf(3, 4, 8, 9, 12, 13).forEach { assertEquals("savings", receiptKind(it)) }
        listOf(1, 2, 11, 99).forEach { assertNull(receiptKind(it)) }
        listOf("bank_transfer", "debit_card", "check", "ach", "yappy").forEach {
            assertEquals("savings", expenseKind(it))
        }
        assertEquals("credit_card", expenseKind("credit_card"))
        listOf("cash", "credit", "paypal").forEach { assertNull(expenseKind(it)) }
        assertTrue(account.usable)
        assertTrue(account.copy(kind = "credit_card").usable)
        assertFalse(account.copy(active = false).usable)
        assertFalse(account.copy(currency = "EUR").usable)
        assertFalse(account.copy(bank = "other").usable)
        assertFalse(account.copy(kind = "checking").usable)
        assertFalse(account.copy(last4 = "00001234").usable)
        assertEquals("Ahorros · •••• 1234", account.copy(name = "00-00-00-1234").label)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun noFetchUntilBetaAndBusinessAreReadyAndNoStaleResults() = runTest {
        val enabled = MutableStateFlow(false)
        val business = MutableStateFlow<Int?>(2)
        val calls = mutableListOf<Int>()
        val emissions = mutableListOf<List<BankAccount>>()
        val job = launch {
            accountOptions(enabled, business) { id ->
                calls += id
                listOf(account.copy(id = id.toLong()))
            }.collect { emissions += it }
        }
        runCurrent()
        assertTrue(emissions.last().isEmpty())
        business.value = null
        runCurrent()
        enabled.value = true
        runCurrent()
        assertTrue(calls.isEmpty())
        business.value = 2
        runCurrent()
        business.value = 4
        runCurrent()
        assertEquals(listOf(2, 4), calls)
        assertTrue(emissions[emissions.lastIndex - 1].isEmpty())
        assertEquals(4L, emissions.last().single().id)
        enabled.value = false
        runCurrent()
        assertTrue(emissions.last().isEmpty())
        job.cancel()
    }

    @Test
    fun omittedHintsLeaveAllFourWireContractsUntouched() {
        val payloads = listOf(
            wire.encodeToJsonElement(CreateOrderPayment(type = 8, amount = "10.00")),
            wire.encodeToJsonElement(ManualPaymentItemRequest(8, "10.00", "2026-01-01")),
            wire.encodeToJsonElement(InitialExpensePaymentRequest("cash", 10.0)),
            wire.encodeToJsonElement(UpsertExpensePaymentRequest("bank_transfer", 10.0))
        )
        payloads.forEach {
            assertFalse(it.jsonObject.containsKey("bank_account_id"))
            assertFalse(it.jsonObject.containsKey("bank_reference"))
        }
    }

    @Test
    fun receiptAndExpensePayloadsKeepBankReferenceSeparate() {
        val payloads = listOf(
            wire.encodeToJsonElement(CreateOrderPayment(type = 8, amount = "10.00", bankAccountId = 8, bankReference = "A")),
            wire.encodeToJsonElement(ManualPaymentItemRequest(8, "10.00", "2026-01-01", bankAccountId = 8, bankReference = "A")),
            wire.encodeToJsonElement(InitialExpensePaymentRequest("debit_card", 10.0, bankAccountId = 8, bankReference = "A")),
            wire.encodeToJsonElement(UpsertExpensePaymentRequest("yappy", 10.0, reference = "B", bankAccountId = 8, bankReference = "A"))
        )
        payloads.forEach {
            assertEquals("8", it.jsonObject.getValue("bank_account_id").jsonPrimitive.content)
            assertEquals("A", it.jsonObject.getValue("bank_reference").jsonPrimitive.content)
        }
        assertEquals("B", payloads.last().jsonObject.getValue("reference").jsonPrimitive.content)
    }

    @Test
    fun editsAreExplicitAndReferenceAloneIsValid() {
        val stored = BankHint(8, "A")
        assertNull(stored.copy(reference = " A ").changeFrom(stored))
        assertEquals(BankHint(0, ""), BankHint().changeFrom(stored))
        assertEquals(BankHint(8, ""), BankHint(8).changeFrom(stored))
        val hint = BankHint(reference = " A ")
        assertEquals(BankHint(reference = "A"), hint.changeFrom(BankHint()))
        assertEquals(BankHint(0, ""), BankHint().changeFrom(hint))
        val request = UpsertExpensePaymentRequest("check", 10.0, bankReference = hint.normalizedReference)
        val body = wire.encodeToJsonElement(request).jsonObject
        assertFalse(body.containsKey("bank_account_id"))
        assertEquals("A", body.getValue("bank_reference").jsonPrimitive.content)
    }
}
