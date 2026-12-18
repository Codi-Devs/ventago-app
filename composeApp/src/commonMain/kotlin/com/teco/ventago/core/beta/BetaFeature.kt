package com.teco.ventago.core.beta

/**
 * Known beta feature keys. Extend as new beta features are added.
 */
enum class BetaFeature(val key: String) {
    QUOTES("quotes"),
    RECURRING_INVOICING("recurring_invoicing"),
    REAL_TIME_REPORTS("real_time_reports"),
    MULTI_USERS("multi_users"),
    EXPENSES_QR("expenses_qr"),
    EXPENSES_OCR("expenses_ocr"),
    PAYMENTS_MODULE("payments_module"),
    INVENTORY_MODULE("inventory_module"),
    NON_FISCAL_DOCUMENTS("non_fiscal_documents"),
    BANK_RECONCILIATION("bank_reconciliation");

    companion object {
        fun fromKey(key: String): BetaFeature? = entries.firstOrNull { it.key == key }
    }
}
