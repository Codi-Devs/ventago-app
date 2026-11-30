package com.teco.ventago.core.changes

import kotlin.test.Test
import kotlin.test.assertEquals

class QuoteListTokenTest {
    @Test
    fun tokenIsEmptyUntilThisBusinessListenerHasSeenQuoteCache() {
        assertEquals("", quoteListToken(listenerBusinessId = 4, seenBusinessId = null, requestedBusinessId = 4, storedToken = "old"))
        assertEquals("", quoteListToken(listenerBusinessId = 4, seenBusinessId = 4, requestedBusinessId = 9, storedToken = "other"))
        assertEquals("v1", quoteListToken(listenerBusinessId = 4, seenBusinessId = 4, requestedBusinessId = 4, storedToken = "v1"))
    }
}
