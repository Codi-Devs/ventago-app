package com.teco.ventago.features.orders

import com.teco.ventago.features.orders.domain.models.requests.FOREIGN_OPERATION_CURRENCY
import com.teco.ventago.features.orders.domain.models.requests.FOREIGN_OPERATION_INCOTERM
import com.teco.ventago.features.orders.domain.models.requests.exportationForDocument
import com.teco.ventago.features.orders.domain.models.requests.showsExportationForm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignOperationExportTest {
    @Test
    fun foreignOperationHidesTheFormAndSendsFcaAndUsd() {
        val exportation = exportationForDocument(
            docType = "10",
            incoterm = "CPT",
            currency = "PAB",
            portOfLoading = "No aplica",
        )

        assertFalse(showsExportationForm("10"))
        assertEquals(FOREIGN_OPERATION_INCOTERM, exportation?.incoterm)
        assertEquals(FOREIGN_OPERATION_CURRENCY, exportation?.currency)
        assertEquals("FCA", exportation?.incoterm)
        assertEquals("USD", exportation?.currency)
        assertNull(exportation?.portOfLoading)
    }

    @Test
    fun exportInvoiceKeepsTheEnteredValuesAndShowsTheForm() {
        val exportation = exportationForDocument(
            docType = "03",
            incoterm = "FOB",
            currency = "EUR",
            portOfLoading = "Colon",
        )

        assertTrue(showsExportationForm("03"))
        assertEquals("FOB", exportation?.incoterm)
        assertEquals("EUR", exportation?.currency)
        assertEquals("Colon", exportation?.portOfLoading)
    }

    @Test
    fun otherDocumentTypesDoNotSendExportation() {
        assertFalse(showsExportationForm("01"))
        assertNull(
            exportationForDocument(
                docType = "01",
                incoterm = "FCA",
                currency = "USD",
                portOfLoading = null,
            )
        )
    }
}
