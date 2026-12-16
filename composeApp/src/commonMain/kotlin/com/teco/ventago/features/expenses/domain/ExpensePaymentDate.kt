package com.teco.ventago.features.expenses.domain

private val ISO_DATE = Regex("""\d{4}-\d{2}-\d{2}""")

fun civilDateIso(value: String?): String {
    val prefix = value?.trim()?.take(10).orEmpty()
    return if (ISO_DATE.matches(prefix)) prefix else ""
}

/**
 * Initial payment date for a new expense payment.
 * Uses the invoice emission date when it is on or before today.
 * Without an emission date, or when that date is after today, returns today.
 */
fun initialExpensePaymentDate(emissionDate: String?, todayIso: String): String {
    val today = civilDateIso(todayIso).ifBlank { todayIso }
    val emission = civilDateIso(emissionDate)
    if (emission.isEmpty()) return today
    return if (emission <= today) emission else today
}

/**
 * Keeps a payment date the person already chose.
 * A blank choice takes the initial date from the invoice.
 */
fun expensePaymentDateValue(
    emissionDate: String?,
    todayIso: String,
    chosenPaymentDate: String? = null
): String {
    val chosen = civilDateIso(chosenPaymentDate)
    if (chosen.isNotEmpty()) return chosen
    return initialExpensePaymentDate(emissionDate, todayIso)
}
