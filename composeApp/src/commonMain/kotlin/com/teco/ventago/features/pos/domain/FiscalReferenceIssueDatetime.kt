package com.teco.ventago.features.pos.domain

/**
 * FechaDFRef for credit notes (04) and debit notes (05).
 * The clock is Panama local time and is not shifted. An offset, including Z,
 * is removed and not applied: 2026-11-30T00:00:00 local stays
 * 2026-11-30T00:00:00Z. The service replaces an owned CUFE with the stored clock
 * before Digifact.
 */
fun fiscalReferenceIssueDatetime(raw: String): String {
    val value = raw.trim()
    if (value.isEmpty()) return value
    val normalized = value.replace(' ', 'T')
    val dateOnly = Regex("""^(\d{4}-\d{2}-\d{2})$""").find(normalized)
    if (dateOnly != null) return "${dateOnly.groupValues[1]}T00:00:00Z"
    val clock = Regex("""^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})""").find(normalized)
        ?: return raw.trim()
    return "${clock.groupValues[1]}T${clock.groupValues[2]}Z"
}
