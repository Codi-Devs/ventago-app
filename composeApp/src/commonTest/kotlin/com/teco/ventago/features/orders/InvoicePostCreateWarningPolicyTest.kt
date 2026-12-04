package com.teco.ventago.features.orders

import com.teco.ventago.features.invoicing.domain.GENERIC_INVOICE_WARNING_SUBTITLE
import com.teco.ventago.features.invoicing.domain.GENERIC_INVOICE_WARNING_TITLE
import com.teco.ventago.features.invoicing.domain.INACTIVE_FOLIO_PLAN_TITLE
import com.teco.ventago.features.invoicing.domain.MANUAL_INVOICE_FALLBACK_MESSAGE
import com.teco.ventago.features.invoicing.domain.NO_ACTIVE_FOLIO_PLAN_MESSAGE
import com.teco.ventago.features.invoicing.domain.PENDING_VERIFICATION_FALLBACK_MESSAGE
import com.teco.ventago.features.invoicing.domain.PostCreateInvoiceConfirmationMode
import com.teco.ventago.features.invoicing.domain.PostCreateInvoiceWarningState
import com.teco.ventago.features.invoicing.domain.presentInvoiceWarning
import com.teco.ventago.features.invoicing.domain.resolvePostCreateInvoiceWarning
import com.teco.ventago.features.invoicing.domain.models.InvoiceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InvoicePostCreateWarningPolicyTest {

    @Test
    fun pendingCodesAreMatchedCaseInsensitively() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.PENDING.id,
            invoiceWarningCode = "INV_001",
            invoiceWarningMessage = "Pendiente por proveedor",
            isImmediateInvoiceCreate = true
        )

        assertEquals(PostCreateInvoiceConfirmationMode.WARNING, result.mode)
        assertEquals("Pendiente por proveedor", result.warningMessage)
        assertFalse(result.invoiceActionsEnabled)
    }

    @Test
    fun pendingCodeWithoutMessageUsesPendingFallback() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.PENDING.id,
            invoiceWarningCode = "provider_api_intermittence",
            invoiceWarningMessage = "   ",
            isImmediateInvoiceCreate = true
        )

        assertEquals(PENDING_VERIFICATION_FALLBACK_MESSAGE, result.warningMessage)
        assertFalse(result.invoiceActionsEnabled)
    }

    @Test
    fun nonPendingWarningMessageKeepsInvoiceActionsEnabled() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.FAILED.id,
            invoiceWarningCode = "buyer_ruc_invalid",
            invoiceWarningMessage = "No se pudo crear la factura porque el comprador es inválido.",
            isImmediateInvoiceCreate = true
        )

        assertTrue(result.isWarning)
        assertEquals("No se pudo crear la factura porque el comprador es inválido.", result.warningMessage)
        assertTrue(result.invoiceActionsEnabled)
    }

    @Test
    fun missingWarningFieldsAndStatusNoneUsesManualFallback() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.NONE.id,
            invoiceWarningCode = null,
            invoiceWarningMessage = null,
            isImmediateInvoiceCreate = true
        )

        assertTrue(result.isWarning)
        assertEquals(MANUAL_INVOICE_FALLBACK_MESSAGE, result.warningMessage)
        assertFalse(result.invoiceActionsEnabled)
    }

    @Test
    fun inactiveFolioPlanReplacesGenericWarningCopy() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.FAILED.id,
            invoiceWarningCode = "no_active_subscription",
            invoiceWarningMessage = "No se pudo crear la factura porque el negocio no tiene una suscripción activa.",
            isImmediateInvoiceCreate = true
        )
        val presentation = presentInvoiceWarning(result)

        assertTrue(result.isWarning)
        assertEquals(NO_ACTIVE_FOLIO_PLAN_MESSAGE, result.warningMessage)
        assertEquals(INACTIVE_FOLIO_PLAN_TITLE, presentation.title)
        assertEquals(NO_ACTIVE_FOLIO_PLAN_MESSAGE, presentation.subtitle)
    }

    @Test
    fun noFolioQuotaUsesInactiveFolioPlanCopy() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.FAILED.id,
            invoiceWarningCode = "no_folio_quota",
            invoiceWarningMessage = "No se pudo crear la factura porque el negocio no tiene folios disponibles.",
            isImmediateInvoiceCreate = true
        )
        val presentation = presentInvoiceWarning(result)

        assertEquals(NO_ACTIVE_FOLIO_PLAN_MESSAGE, result.warningMessage)
        assertEquals(INACTIVE_FOLIO_PLAN_TITLE, presentation.title)
        assertEquals(NO_ACTIVE_FOLIO_PLAN_MESSAGE, presentation.subtitle)
    }

    @Test
    fun otherWarningKeepsGenericTitleAndBackendMessage() {
        val message = "No se pudo crear la factura porque el RUC es inválido."
        val presentation = presentInvoiceWarning(
            PostCreateInvoiceWarningState(
                mode = PostCreateInvoiceConfirmationMode.WARNING,
                warningCode = "buyer_ruc_invalid",
                warningMessage = message,
            )
        )

        assertEquals(GENERIC_INVOICE_WARNING_TITLE, presentation.title)
        assertEquals(message, presentation.subtitle)
    }

    @Test
    fun otherWarningWithoutMessageUsesGenericSubtitle() {
        val presentation = presentInvoiceWarning(
            PostCreateInvoiceWarningState(
                mode = PostCreateInvoiceConfirmationMode.WARNING,
                warningCode = "buyer_ruc_invalid",
                warningMessage = "   ",
            )
        )

        assertEquals(GENERIC_INVOICE_WARNING_TITLE, presentation.title)
        assertEquals(GENERIC_INVOICE_WARNING_SUBTITLE, presentation.subtitle)
    }

    @Test
    fun cleanIssuedImmediateCreateStaysSuccess() {
        val result = resolvePostCreateInvoiceWarning(
            invoiceStatus = InvoiceStatus.ISSUED.id,
            invoiceWarningCode = null,
            invoiceWarningMessage = null,
            isImmediateInvoiceCreate = true
        )

        assertEquals(PostCreateInvoiceConfirmationMode.SUCCESS, result.mode)
        assertTrue(result.invoiceActionsEnabled)
        assertEquals(null, result.warningMessage)
    }
}
