package com.teco.ventago.features.pos.domain

import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * FechaDFRef for a referenced invoice. Keeps the emission instant and labels
 * a value without an offset as UTC, which is how the server reads it.
 */
fun fiscalReferenceIssueDatetime(raw: String): String {
    val value = raw.trim().replace(' ', 'T')
    if (value.isEmpty()) return value
    val withOffset = when {
        value.endsWith("Z", ignoreCase = true) -> value
        value.length >= 25 && (value[value.length - 6] == '+' || value[value.length - 6] == '-') -> value
        value.length >= 19 -> value.take(19) + "Z"
        value.length == 10 -> value + "T00:00:00Z"
        else -> return raw.trim()
    }
    return try {
        val utc = Instant.parse(withOffset).toLocalDateTime(TimeZone.UTC)
        val year = utc.year.toString().padStart(4, '0')
        val month = utc.monthNumber.toString().padStart(2, '0')
        val day = utc.dayOfMonth.toString().padStart(2, '0')
        val hour = utc.hour.toString().padStart(2, '0')
        val minute = utc.minute.toString().padStart(2, '0')
        val second = utc.second.toString().padStart(2, '0')
        "$year-$month-${day}T$hour:$minute:${second}Z"
    } catch (_: Exception) {
        raw.trim()
    }
}
