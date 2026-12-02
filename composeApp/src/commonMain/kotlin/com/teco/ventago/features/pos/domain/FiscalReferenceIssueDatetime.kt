package com.teco.ventago.features.pos.domain

/**
 * FechaDFRef copies the emission clock. An offset is removed, not applied,
 * so 2026-11-30T20:00:00-05:00 stays 2026-11-30T20:00:00Z.
 */
fun fiscalReferenceIssueDatetime(raw: String): String {
    val value = raw.trim().replace(' ', 'T')
    if (value.isEmpty()) return value
    val clock = value
        .replace(Regex("\\.\\d+"), "")
        .replace(Regex("([zZ]|[+-]\\d{2}:\\d{2})$"), "")
    if (clock.length == 10 && clock[4] == '-' && clock[7] == '-') {
        return "${clock}T00:00:00Z"
    }
    if (clock.length >= 19 && clock[4] == '-' && clock[7] == '-' && clock[10] == 'T') {
        return clock.take(19) + "Z"
    }
    return raw.trim()
}
