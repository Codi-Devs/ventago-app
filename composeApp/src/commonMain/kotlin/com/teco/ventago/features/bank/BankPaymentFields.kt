package com.teco.ventago.features.bank

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.teco.ventago.design_system.textfields.DMOutlinedTextField
import com.teco.ventago.design_system.textfields.helpers.DMDropDownField
import org.koin.compose.koinInject

@Composable
internal fun bankAccounts(): List<BankAccount> =
    koinInject<BankAccountsService>().accounts.collectAsState(initial = emptyList()).value

@Composable
internal fun BankPaymentFields(
    accounts: List<BankAccount>,
    kind: String?,
    hint: BankHint,
    onChange: (BankHint) -> Unit
) {
    if (kind == null || accounts.isEmpty()) return
    val options = accounts.filter { it.kind == kind }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (options.isNotEmpty() || hint.accountId != null) {
            val choices = listOf(null) + options
            DMDropDownField(
                modifier = Modifier.fillMaxWidth(),
                label = if (kind == "credit_card") "Tarjeta (opcional)" else "Cuenta bancaria (opcional)",
                items = choices,
                selectedIndex = bankAccountIndex(choices, hint.accountId),
                onItemSelected = { _, account -> onChange(hint.copy(accountId = account?.id)) },
                selectedItemToString = { it?.label ?: "Sin asignar" }
            )
        }
        DMOutlinedTextField(
            text = hint.reference,
            label = "Referencia bancaria (opcional)",
            modifier = Modifier.fillMaxWidth(),
            onChange = { if (it.encodeToByteArray().size <= 80) onChange(hint.copy(reference = it)) }
        )
    }
}

internal fun bankAccountIndex(choices: List<BankAccount?>, id: Long?): Int =
    choices.indexOfFirst { it?.id == id }.coerceAtLeast(0)
