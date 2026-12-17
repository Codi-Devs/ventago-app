package com.teco.ventago.features.bank

import com.teco.ventago.Configs
import com.teco.ventago.core.beta.BetaFeature
import com.teco.ventago.core.beta.BetaService
import com.teco.ventago.core.logger.ILoggerService
import com.teco.ventago.core.logger.Log
import com.teco.ventago.core.logger.LogLevel
import com.teco.ventago.features.auth.domain.IAuthService
import com.teco.ventago.features.business.domain.BusinessService
import com.teco.ventago.utils.ApiResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

data class BankHint(val accountId: Long? = null, val reference: String = "") {
    val normalizedReference get() = reference.trim().ifEmpty { null }

    // Absent means preserve. A zero ID and empty string explicitly clear existing values.
    fun changeFrom(original: BankHint): BankHint? {
        if (accountId == original.accountId && normalizedReference == original.normalizedReference) return null
        val clearing = original.accountId != null || normalizedReference == null
        return BankHint(if (clearing && accountId == null) 0L else accountId, reference.trim())
    }
}

internal fun receiptKind(code: Int): String? = when (code) {
    3, 4, 8, 9, 12, 13 -> "savings"
    else -> null
}

internal fun expenseKind(method: String): String? = when (method) {
    "credit_card" -> "credit_card"
    "debit_card", "bank_transfer", "check", "ach", "yappy" -> "savings"
    else -> null
}

@Serializable
internal data class BankAccount(
    val id: Long,
    @SerialName("display_name") val name: String,
    val kind: String,
    val last4: String,
    @SerialName("bank_code") val bank: String,
    val currency: String,
    val active: Boolean
) {
    val label: String get() {
        // A user-entered nickname may itself contain an account number.
        val safeName = name.takeIf { it.isNotBlank() && it.count(Char::isDigit) <= 4 }
            ?: if (kind == "credit_card") "Tarjeta" else "Ahorros"
        return "$safeName · •••• $last4"
    }
    val usable get() = id > 0 && active && bank == "banco_general" && currency == "USD" &&
        kind in setOf("savings", "credit_card") && last4.length == 4 && last4.all(Char::isDigit)
}

internal class BankAccountsProvider(private val client: HttpClient, private val auth: IAuthService) {
    suspend fun list(businessId: Int): ApiResponse {
        val token = auth.getJwtToken()
        check(!token.isNullOrBlank())
        val response = client.get(Configs.ordersBasePath + "/api/v1/bank-reconciliation/accounts") {
            headers {
                append(HttpHeaders.Authorization, "Bearer $token")
                append("X-Business-ID", businessId.toString())
            }
        }
        return ApiResponse.fromJson(response.body<JsonObject>())
    }
}

internal class BankAccountsRepository(
    private val provider: BankAccountsProvider,
    private val json: Json,
    private val logger: ILoggerService
) {
    suspend fun list(businessId: Int): List<BankAccount> = try {
        val response = provider.list(businessId)
        check(response.successful)
        json.decodeFromJsonElement<List<BankAccount>>(checkNotNull(response.data)).filter { it.usable }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.sendLog(Log(LogLevel.ERROR, "BankAccountsRepository.list", "Accounts unavailable for business $businessId"))
        emptyList()
    }
}

internal class BankAccountsService(
    beta: BetaService,
    business: BusinessService,
    repository: BankAccountsRepository
) {
    val accounts = accountOptions(
        beta.accessFlow(BetaFeature.BANK_RECONCILIATION),
        business.getBusiness().map { it?.businessId },
        repository::list
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun accountOptions(
    enabled: Flow<Boolean>,
    business: Flow<Int?>,
    load: suspend (Int) -> List<BankAccount>
): Flow<List<BankAccount>> = combine(enabled, business) { allowed, current ->
    current?.takeIf { allowed && it > 0 }
}.distinctUntilChanged().transformLatest { id ->
    emit(emptyList())
    if (id != null) emit(load(id))
}
