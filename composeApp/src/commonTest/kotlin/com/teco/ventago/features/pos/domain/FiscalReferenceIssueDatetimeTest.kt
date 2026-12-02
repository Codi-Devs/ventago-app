package com.teco.ventago.features.pos.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class FiscalReferenceIssueDatetimeTest {

    @Test
    fun keepsUtcMidnight() {
        assertEquals("2026-11-30T00:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T00:00:00Z"))
    }

    @Test
    fun dropsFractionalSeconds() {
        assertEquals("2026-11-30T00:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T00:00:00.000Z"))
    }

    @Test
    fun convertsPanamaOffsetToUtc() {
        assertEquals("2026-12-01T01:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T20:00:00-05:00"))
    }

    @Test
    fun convertsPositiveOffsetToUtc() {
        assertEquals("2026-11-30T15:00:00Z", fiscalReferenceIssueDatetime("2026-11-30T20:00:00+05:00"))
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
