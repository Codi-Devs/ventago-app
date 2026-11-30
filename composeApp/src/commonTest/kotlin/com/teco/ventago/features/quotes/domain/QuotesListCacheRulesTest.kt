package com.teco.ventago.features.quotes.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuotesListCacheRulesTest {
    @Test
    fun nextPageUsesTheLastShownId() {
        assertEquals(20L, quotePageAfterId(page = 2, firstPage = 1, lastShownId = 20L))
        assertNull(quotePageAfterId(page = 1, firstPage = 1, lastShownId = 20L))
        assertNull(quotePageAfterId(page = 2, firstPage = 1, lastShownId = 0L))
    }

    @Test
    fun forceAndADifferentTokenSkipTheCachedPage() {
        assertTrue(shouldServeCachedQuotesPage(force = false, token = "v1", cachedToken = "v1"))
        assertFalse(shouldServeCachedQuotesPage(force = true, token = "v1", cachedToken = "v1"))
        assertFalse(shouldServeCachedQuotesPage(force = false, token = "", cachedToken = "v1"))
        assertFalse(shouldServeCachedQuotesPage(force = false, token = "v2", cachedToken = "v1"))
    }
}
