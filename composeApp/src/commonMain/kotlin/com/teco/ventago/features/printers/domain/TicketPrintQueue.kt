package com.teco.ventago.features.printers.domain

import com.teco.ventago.features.printers.domain.model.PrinterSendException
import com.teco.ventago.features.printers.domain.model.TicketDocumentPayload
import com.teco.ventago.features.printers.domain.model.TicketUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Only the application owns the worker. Cancelling a screen waiting for a result cannot cancel the send. */
internal class TicketPrintQueue(appScope: CoroutineScope, dispatcher: CoroutineDispatcher) {
    private val pending = MutableStateFlow(emptySet<Int>())
    private class TicketJob(val send: suspend () -> Unit, val cancel: () -> Unit)

    private val jobs = Channel<TicketJob>(Channel.UNLIMITED, onUndeliveredElement = { it.cancel() })

    init {
        appScope.launch(dispatcher) {
            for (job in jobs) job.send()
        }.invokeOnCompletion { jobs.cancel() }
    }

    val pendingOrders = pending.asStateFlow()

    fun <T> submit(orderId: Int?, print: suspend () -> T): Deferred<T> {
        val result = CompletableDeferred<T>()
        // Reserve before returning to the caller, including time spent waiting behind other sales.
        if (orderId != null) {
            do {
                val current = pending.value
                if (orderId in current) {
                    result.completeExceptionally(PrinterSendException("Este ticket ya está en la cola de impresión."))
                    return result
                }
            } while (!pending.compareAndSet(current, current + orderId))
        }
        fun release() {
            if (orderId != null) pending.update { it - orderId }
        }
        val job = TicketJob(
            send = {
                val outcome = runCatching { print() }
                release()
                outcome.fold(result::complete, result::completeExceptionally)
            },
            cancel = {
                release()
                result.cancel()
            },
        )
        if (jobs.trySend(job).isFailure) job.cancel()
        return result
    }
}

internal suspend fun resolveSaleTicket(
    inline: TicketDocumentPayload?,
    nonFiscal: Boolean,
    fetch: suspend () -> TicketDocumentPayload,
): TicketDocumentPayload {
    if (!nonFiscal || inline?.hasIssuerPrintData() == true) return inline ?: throw TicketUnavailableException()
    return try {
        fetch()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        inline ?: throw error
    }
}
