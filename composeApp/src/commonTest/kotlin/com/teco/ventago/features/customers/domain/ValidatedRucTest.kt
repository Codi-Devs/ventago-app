package com.teco.ventago.features.customers.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class ValidatedRucTest {

    @Test
    fun validationReplacesTheTypedRucWithTheApiForm() {
        assertEquals("8-NT-1-1234", rucAfterValidation("8-nt-1-1234", "8-NT-1-1234"))
    }

    @Test
    fun blankApiRucKeepsTheTypedValue() {
        assertEquals("8-nt-1-1234", rucAfterValidation("8-nt-1-1234", ""))
    }
}
