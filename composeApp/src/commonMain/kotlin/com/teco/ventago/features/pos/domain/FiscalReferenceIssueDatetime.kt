package com.teco.ventago.features.pos.domain

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

private val panamaZone = TimeZone.of("America/Panama")
private val utcInstant = Regex(
    """^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|\+00:00)$""",
    RegexOption.IGNORE_CASE
)

/**
 * FechaDFRef for credit notes (04) and debit notes (05).
 * A non-UTC offset is removed, not applied, so 20:00-05:00 stays 20:00Z.
 * A UTC instant is the stored emission instant and becomes Panama time.
 * A clock without a zone is already the civil clock.
 */
fun fiscalReferenceIssueDatetime(raw: String): String {
    val value = raw.trim().replace(' ', 'T')
    if (value.isEmpty()) return value
    if (utcInstant.matches(value)) {
        val local = Instant.parse(value).toLocalDateTime(panamaZone)
        fun pad(number: Int) = number.toString().padStart(2, '0')
        return "${local.year.toString().padStart(4, '0')}-${pad(local.month.ordinal + 1)}-${pad(local.day)}T${pad(local.hour)}:${pad(local.minute)}:${pad(local.second)}Z"
    }
    val clock = value
        .replace(Regex("""\.\d+"""), "")
        .replace(Regex("""([zZ]|[+-]\d{2}:\d{2})$"""), "")
    if (clock.length == 10 && clock[4] == '-' && clock[7] == '-') {
        return "${clock}T00:00:00Z"
    }
    if (clock.length >= 19 && clock[4] == '-' && clock[7] == '-' && clock[10] == 'T') {
        return clock.take(19) + "Z"
    }
    return raw.trim()
}
