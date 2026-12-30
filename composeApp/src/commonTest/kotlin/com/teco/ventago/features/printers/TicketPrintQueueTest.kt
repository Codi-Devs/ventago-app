package com.teco.ventago.features.printers

import com.teco.ventago.features.printers.domain.TicketPrintQueue
import com.teco.ventago.features.printers.domain.model.PrinterSendException
import com.teco.ventago.features.printers.domain.model.TicketDocumentPayload
import com.teco.ventago.features.printers.domain.model.TicketUnavailableException
import com.teco.ventago.features.printers.domain.resolveSaleTicket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TicketPrintQueueTest {
    @Test
    fun leavingScreenWhileFetchingDoesNotStopTicket() = runTest {
        val queue = TicketPrintQueue(backgroundScope, StandardTestDispatcher(testScheduler))
        val releaseFetch = CompletableDeferred<Unit>()
        val releasePrinter = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val screen = launch {
            val job = queue.submit(10) {
                resolveSaleTicket(null, nonFiscal = true) {
                    events += "fetch"
                    releaseFetch.await()
                    TicketDocumentPayload()
                }
                events += "send"
                releasePrinter.await()
                events += "printed"
            }
            events += "sale confirmed"
            job.await()
        }
        runCurrent()
        assertEquals(listOf("sale confirmed", "fetch"), events)
        screen.cancelAndJoin()
        releaseFetch.complete(Unit)
        runCurrent()
        assertEquals("send", events.last())
        assertTrue(10 in queue.pendingOrders.value)
        releasePrinter.complete(Unit)
        runCurrent()
        assertEquals("printed", events.last())
        assertFalse(10 in queue.pendingOrders.value)
    }

    @Test
    fun navigatingAwayDuringSendKeepsBothSalesInOrder() = runTest {
        val queue = TicketPrintQueue(backgroundScope, StandardTestDispatcher(testScheduler))
        val ready = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        val screen = launch {
            val first = queue.submit(10) {
                ready.await()
                sent.add("printer A")
            }
            first.await()
        }
        runCurrent()
        screen.cancelAndJoin()
        val second = queue.submit(11) { sent.add("printer B") }
        assertEquals(setOf(10, 11), queue.pendingOrders.value)
        ready.complete(Unit)
        second.await()
        assertEquals(listOf("printer A", "printer B"), sent)
        assertTrue(queue.pendingOrders.value.isEmpty())
    }

    @Test
    fun serializesSalesAndRejectsDuplicatesEvenBeforeWorkerStarts() = runTest {
        val queue = TicketPrintQueue(backgroundScope, StandardTestDispatcher(testScheduler))
        val sent = mutableListOf<Int>()
        val ready = CompletableDeferred<Unit>()
        val first = queue.submit(1) { ready.await(); sent.add(1) }
        val next = queue.submit(2) { sent.add(2) }
        assertFailsWith<PrinterSendException> { queue.submit(2) { sent.add(2) }.await() }
        runCurrent()
        assertFailsWith<PrinterSendException> { queue.submit(1) { sent.add(1) }.await() }
        assertTrue(sent.isEmpty())
        ready.complete(Unit)
        first.await()
        next.await()
        assertEquals(listOf(1, 2), sent)
    }

    @Test
    fun failedAndCancelledTicketsReleaseTheirOrderAndDoNotStopQueue() = runTest {
        val queue = TicketPrintQueue(backgroundScope, StandardTestDispatcher(testScheduler))
        val failure = queue.submit<Unit>(1) { throw PrinterSendException("offline") }
        val cancelled = queue.submit<Unit>(2) { throw CancellationException() }
        val later = queue.submit(3) { "printed" }
        assertFailsWith<PrinterSendException> { failure.await() }
        assertFailsWith<CancellationException> { cancelled.await() }
        assertEquals("printed", later.await())
        assertEquals("reprinted", queue.submit(1) { "reprinted" }.await())
        assertFalse(2 in queue.pendingOrders.value)
    }

    @Test
    fun closingApplicationScopeReleasesRunningAndQueuedTickets() = runTest {
        val queue = TicketPrintQueue(backgroundScope, StandardTestDispatcher(testScheduler))
        val blocked = CompletableDeferred<Unit>()
        val running = queue.submit(1) { blocked.await() }
        val waiting = queue.submit(2) { error("should not print") }
        runCurrent()
        backgroundScope.cancel()
        runCurrent()
        assertTrue(running.isCancelled)
        assertTrue(waiting.isCancelled)
        assertTrue(queue.submit(3) { "closed" }.isCancelled)
        assertTrue(queue.pendingOrders.value.isEmpty())
    }

    @Test
    fun fiscalTicketAndCompleteInternalTicketNeedNoFetch() = runTest {
        val ticket = TicketDocumentPayload(blocks = Json.parseToJsonElement(
            """[{"type":"image","source":"logo"}]"""
        ).jsonArray)
        for (internal in listOf(true, false)) {
            assertEquals(ticket, resolveSaleTicket(ticket, internal) { error("unexpected fetch") })
        }
        assertFailsWith<TicketUnavailableException> {
            resolveSaleTicket(null, nonFiscal = false) { error("unexpected fetch") }
        }
    }

    @Test
    fun internalTicketPrefersIssuerDataAndFallsBackToInlineOnFailure() = runTest {
        val partial = TicketDocumentPayload()
        val fetched = TicketDocumentPayload(blocks = Json.parseToJsonElement("[]").jsonArray)
        assertEquals(fetched, resolveSaleTicket(partial, true) { fetched })
        assertEquals(partial, resolveSaleTicket(partial, true) { error("offline") })
        assertFailsWith<CancellationException> {
            resolveSaleTicket(partial, true) { throw CancellationException() }
        }
    }
}
