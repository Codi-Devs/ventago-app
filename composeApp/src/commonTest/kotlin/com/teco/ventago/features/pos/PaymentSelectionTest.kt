package com.teco.ventago.features.pos

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import com.teco.ventago.features.pos.ui.rememberSelectedPaymentMode
import com.teco.ventago.features.pos.ui.viewmodel.PaymentFlowMode
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentSelectionTest {
    @Test
    fun previewRestoresLatestChoiceOnlyForTheSamePaymentEntry() {
        val manual = PaymentFlowMode.MANUAL_OR_INSTALLMENTS
        val link = PaymentFlowMode.PAYMENT_LINK
        val first = visitPayment(null, expected = null, choose = manual)
        val second = visitPayment(first, expected = manual, choose = link)
        visitPayment(second, expected = link)
        visitPayment(null, expected = null)
    }

    private fun visitPayment(
        saved: Map<String, List<Any?>>?,
        expected: PaymentFlowMode?,
        choose: PaymentFlowMode? = null,
    ): Map<String, List<Any?>> {
        val registry = SaveableStateRegistry(saved) { true }
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }, recomposer)
        try {
            lateinit var selection: MutableState<PaymentFlowMode?>
            composition.setContent {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    selection = rememberSelectedPaymentMode()
                }
            }
            assertEquals(expected, selection.value)
            if (choose != null) selection.value = choose
            return registry.performSave()
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }
}
