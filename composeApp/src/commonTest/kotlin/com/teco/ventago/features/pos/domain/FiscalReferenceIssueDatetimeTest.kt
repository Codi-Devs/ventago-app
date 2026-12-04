package com.teco.ventago.features.pos.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class FiscalReferenceIssueDatetimeTest {

    @Test
    fun convertsUtcInstantToPanamaClock() {
        assertEquals("2026-11-29T19:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T00:00:00Z"))
        assertEquals("2026-12-04T08:22:42Z", fiscalReferenceIssueDatetime("2026-12-04T13:22:42Z"))
        assertEquals("2026-12-04T08:22:42Z", fiscalReferenceIssueDatetime("2026-12-04T13:22:42+00:00"))
    }

    @Test
    fun dropsFractionalSecondsOnUtcInstant() {
        assertEquals("2026-11-29T19:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T00:00:00.000Z"))
    }

    @Test
    fun keepsPanamaOffsetClock() {
        assertEquals("2026-11-30T20:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T20:00:00-05:00"))
    }

    @Test
    fun keepsPositiveOffsetClock() {
        assertEquals("2026-11-30T20:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T20:00:00+05:00"))
    }

    @Test
    fun labelsOffsetlessDatetimeAsUtc() {
        assertEquals("2026-11-30T20:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T20:00:00"))
    }

    @Test
    fun labelsDateOnlyAsUtcMidnight() {
        assertEquals("2026-11-30T00:00:00Z", fiscalReferenceIssueDatetime("2026-11-30"))
    }

    @Test
    fun labelsSpaceSeparatedDatetimeAsUtc() {
        assertEquals("2026-11-30T20:00:00Z", fiscalReferenceIssueDatetime("2026-11-30 20:00:00"))
    }

    @Test
    fun returnsBlankAndUnparseableTextUnchanged() {
        assertEquals("", fiscalReferenceIssueDatetime("   "))
        assertEquals("sin-fecha", fiscalReferenceIssueDatetime("sin-fecha"))
    }
}
