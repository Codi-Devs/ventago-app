package com.teco.ventago.features.orders.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OrderListCursorTest {
    @Test
    fun nextPageUsesTheLastShownId() {
        assertEquals(20L, orderListAfterId(page = 2, firstPage = 1, lastShownId = 20L))
        assertNull(orderListAfterId(page = 1, firstPage = 1, lastShownId = 20L))
        assertNull(orderListAfterId(page = 2, firstPage = 1, lastShownId = 0L))
        assertNull(orderListAfterId(page = 2, firstPage = 1, lastShownId = null))
    }
}
