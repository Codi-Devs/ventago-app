package com.teco.ventago.features.customers.domain

fun rucAfterValidation(typed: String, returned: String): String {
    return returned.ifBlank { typed }
}
