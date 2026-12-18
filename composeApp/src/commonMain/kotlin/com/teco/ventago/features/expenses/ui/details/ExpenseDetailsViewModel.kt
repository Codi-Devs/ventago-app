package com.teco.ventago.features.expenses.ui.details

import com.teco.ventago.features.bank.BankHint

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.teco.ventago.core.PdfSharer
import com.teco.ventago.core.authz.ActionKey
import com.teco.ventago.core.authz.AuthzEvaluator
import com.teco.ventago.core.beta.BetaFeature
import com.teco.ventago.core.beta.BetaService
import com.teco.ventago.core.firebase.AnalyticsService
import com.teco.ventago.design_system.organism.LoadingState
import com.teco.ventago.design_system.organism.LoadingBottomSheetState
import com.teco.ventago.features.auth.domain.IAuthService
import com.teco.ventago.features.expenses.domain.ExpenseConceptMode
import com.teco.ventago.features.expenses.domain.ExpensesSelectionStore
import com.teco.ventago.features.expenses.domain.ExpensesService
import com.teco.ventago.features.expenses.domain.buildExpenseCategorizationPayload
import com.teco.ventago.features.expenses.domain.inferDefaultExpenseAccount
import com.teco.ventago.features.expenses.domain.models.Expense
import com.teco.ventago.features.expenses.domain.models.ExpensePayment
import com.teco.ventago.features.expenses.domain.models.ExpensePaymentDeleteResult
import com.teco.ventago.features.expenses.domain.models.ExpensePaymentMutationResult
import com.teco.ventago.features.expenses.domain.applyDeletedPayment
import com.teco.ventago.features.expenses.domain.applyExpenseSummary
import com.teco.ventago.features.expenses.domain.applyUpsertedPayment
import com.teco.ventago.features.expenses.domain.resolveExpenseConceptMode
import com.teco.ventago.features.expenses.domain.toConceptSelections
import com.teco.ventago.features.expenses.domain.models.requests.ExpenseProofFile
import com.teco.ventago.features.expenses.domain.models.requests.UpsertExpensePaymentRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExpenseDetailsViewModel(
    private val expensesService: ExpensesService,
    private val pdfSharer: PdfSharer,
    private val betaService: BetaService,
    private val authService: IAuthService,
    private val analyticsService: AnalyticsService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExpenseDetailsState())
    val uiState: StateFlow<ExpenseDetailsState> = _uiState.asStateFlow()

    init {
        authService.getUser()
            .combine(betaService.features()) { user, betaResponse ->
                val betaSnapshot = betaResponse?.features.orEmpty()
                    .mapNotNull(BetaFeature::fromKey)
                    .toSet()
                Triple(
                    AuthzEvaluator.canAction(ActionKey.EXPENSES_UPDATE, user, betaSnapshot),
                    AuthzEvaluator.canAction(ActionKey.EXPENSES_DELETE, user, betaSnapshot),
                    AuthzEvaluator.canAction(ActionKey.EXPENSES_UPDATE, user, betaSnapshot) &&
                        BetaFeature.EXPENSES_QR in betaSnapshot
                )
            }
            .onEach { (canUpdateExpenseAction, canDeleteExpenseAction, hasExpensesQr) ->
                _uiState.value = _uiState.value.copy(
                    canUpdateExpenseAction = canUpdateExpenseAction,
                    canDeleteExpenseAction = canDeleteExpenseAction,
                    hasExpensesQr = hasExpensesQr
                )
            }
            .launchIn(viewModelScope)
    }

    fun loadExpense(expenseId: Long? = null, openCategorization: Boolean = false) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                error = null,
                pendingOpenCategorization = openCategorization
            )
            try {
                val expense = withContext(Dispatchers.IO) {
                    val selected = ExpensesSelectionStore.selected
                    val idToLoad = expenseId ?: selected?.id
                        ?: throw IllegalStateException("No expense selected")
                    expensesService.getExpense(idToLoad)
                }
                _uiState.value = _uiState.value.copy(expense = expense, isLoading = false)
                loadConceptEditorData(expense)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, error = e.message)
            }
        }
    }

    fun deleteExpense() {
        if (!canDeleteAction()) return
        val expenseId = _uiState.value.expense?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isDeleting = true, error = null)
            showLoading("Eliminando gasto...")
            try {
                withContext(Dispatchers.IO) {
                    expensesService.deleteExpense(expenseId)
                }
                showSuccess("Gasto eliminado correctamente")
                delay(1200)
                _uiState.value = _uiState.value.copy(isDeleting = false, isDeleted = true)
            } catch (e: Exception) {
                showError("No se pudo eliminar el gasto")
                _uiState.value = _uiState.value.copy(isDeleting = false, error = e.message)
            }
        }
    }

    // Payments

    fun createPayment(
        paymentMethod: String,
        amountPaid: Double,
        reference: String,
        notes: String,
        paymentDate: String?,
        dueDate: String?,
        proofFileUrl: String? = null,
        proofFile: ExpenseProofFile? = null,
        bankHint: BankHint? = null
    ) {
        if (!canUpdateAction()) return
        val expenseId = _uiState.value.expense?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSubmittingPayment = true, paymentError = null)
            try {
                val requestResult = buildPaymentRequest(
                    paymentMethod = paymentMethod,
                    amountPaid = amountPaid,
                    reference = reference,
                    bankHint = bankHint,
                    notes = notes,
                    paymentDate = paymentDate,
                    dueDate = dueDate,
                    proofFileUrl = proofFileUrl
                )
                if (requestResult.request == null) {
                    _uiState.value = _uiState.value.copy(
                        isSubmittingPayment = false,
                        paymentError = requestResult.error ?: "Formato de fecha inválido."
                    )
                    return@launch
                }
                showLoading("Registrando pago...")
                analyticsService.logExpensePaymentSubmitAttempted(mode = "create")
                val mutation = withContext(Dispatchers.IO) {
                    expensesService.createPayment(expenseId, requestResult.request, proofFile)
                }
                applyPaymentMutationLocally(mutation)
                analyticsService.logExpensePaymentSubmitSucceeded(mode = "create")
                showSuccess("Pago registrado correctamente")
                _uiState.value = _uiState.value.copy(isSubmittingPayment = false, paymentSuccess = true)
            } catch (e: Exception) {
                analyticsService.logExpensePaymentSubmitFailed(
                    mode = "create",
                    errorCode = analyticsService.extractErrorCode(e)
                )
                showError("No se pudo registrar el pago")
                _uiState.value = _uiState.value.copy(isSubmittingPayment = false, paymentError = e.message)
            }
        }
    }

    fun deletePayment(paymentId: Long) {
        if (!canDeleteAction()) return
        val expenseId = _uiState.value.expense?.id ?: return
        viewModelScope.launch {
            try {
                showLoading("Eliminando pago...")
                val result = withContext(Dispatchers.IO) {
                    expensesService.deletePayment(expenseId, paymentId)
                }
                applyDeletedPaymentMutationLocally(paymentId, result)
                analyticsService.logExpensePaymentDeleteSucceeded()
                showSuccess("Pago eliminado correctamente")
            } catch (e: Exception) {
                analyticsService.logExpensePaymentDeleteFailed(
                    errorCode = analyticsService.extractErrorCode(e)
                )
                showError("No se pudo eliminar el pago")
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }

    fun markPaymentAsPaid(payment: ExpensePayment) {
        if (!canUpdateAction()) return
        val expenseId = _uiState.value.expense?.id ?: return
        val paymentId = payment.id ?: return
        viewModelScope.launch {
            try {
                val request = UpsertExpensePaymentRequest(
                    paymentStatus = "paid",
                    paymentMethod = payment.paymentMethod ?: "cash",
                    amountPaid = payment.amountPaid ?: 0.0
                )
                showLoading("Actualizando pago...")
                analyticsService.logExpensePaymentSubmitAttempted(mode = "mark_paid")
                val mutation = withContext(Dispatchers.IO) {
                    expensesService.updatePayment(expenseId, paymentId, request)
                }
                val optimisticPayment = mergePaymentWithFallbacks(
                    paymentId = paymentId,
                    backend = mutation.payment,
                    request = request,
                    fallback = payment
                )
                applyPaymentMutationLocally(mutation.copy(payment = optimisticPayment))
                analyticsService.logExpensePaymentSubmitSucceeded(mode = "mark_paid")
                showSuccess("Pago actualizado correctamente")
            } catch (e: Exception) {
                analyticsService.logExpensePaymentSubmitFailed(
                    mode = "mark_paid",
                    errorCode = analyticsService.extractErrorCode(e)
                )
                showError("No se pudo actualizar el pago")
                _uiState.value = _uiState.value.copy(error = e.message)
            }
        }
    }

    fun setEditingPayment(payment: ExpensePayment?) {
        if (payment != null && !canUpdateAction()) return
        _uiState.value = _uiState.value.copy(editingPayment = payment)
    }

    fun updatePayment(
        paymentId: Long,
        paymentMethod: String,
        amountPaid: Double,
        reference: String,
        notes: String,
        paymentDate: String?,
        dueDate: String?,
        paymentStatus: String? = null,
        proofFileUrl: String? = null,
        proofFile: ExpenseProofFile? = null,
        bankHint: BankHint? = null
    ) {
        if (!canUpdateAction()) return
        val expenseId = _uiState.value.expense?.id ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSubmittingPayment = true, paymentError = null)
            try {
                val requestResult = buildPaymentRequest(
                    paymentMethod = paymentMethod,
                    amountPaid = amountPaid,
                    reference = reference,
                    bankHint = bankHint,
                    notes = notes,
                    paymentDate = paymentDate,
                    dueDate = dueDate,
                    paymentStatus = paymentStatus,
                    proofFileUrl = proofFileUrl
                )
                if (requestResult.request == null) {
                    _uiState.value = _uiState.value.copy(
                        isSubmittingPayment = false,
                        paymentError = requestResult.error ?: "Formato de fecha inválido."
                    )
                    return@launch
                }
                showLoading("Actualizando pago...")
                val mode = if (paymentStatus == "paid") "mark_paid" else "update"
                analyticsService.logExpensePaymentSubmitAttempted(mode = mode)
                val mutation = withContext(Dispatchers.IO) {
                    expensesService.updatePayment(expenseId, paymentId, requestResult.request, proofFile)
                }
                val fallback = _uiState.value.expense?.payments
                    ?.firstOrNull { it.id == paymentId }
                val optimisticPayment = mergePaymentWithFallbacks(
                    paymentId = paymentId,
                    backend = mutation.payment,
                    request = requestResult.request,
                    fallback = fallback
                )
                applyPaymentMutationLocally(mutation.copy(payment = optimisticPayment))
                analyticsService.logExpensePaymentSubmitSucceeded(mode = mode)
                showSuccess("Pago actualizado correctamente")
                _uiState.value = _uiState.value.copy(
                    isSubmittingPayment = false,
                    paymentSuccess = true,
                    editingPayment = null
                )
            } catch (e: Exception) {
                analyticsService.logExpensePaymentSubmitFailed(
                    mode = if (paymentStatus == "paid") "mark_paid" else "update",
                    errorCode = analyticsService.extractErrorCode(e)
                )
                showError("No se pudo actualizar el pago")
                _uiState.value = _uiState.value.copy(isSubmittingPayment = false, paymentError = e.message)
            }
        }
    }

    fun resetPaymentState() {
        _uiState.value = _uiState.value.copy(paymentSuccess = false, paymentError = null, editingPayment = null)
    }

    fun hideLoading() {
        _uiState.value = _uiState.value.copy(
            loadingBottomSheet = LoadingBottomSheetState(LoadingState.HIDDEN)
        )
    }

    fun setConceptSheetVisible(visible: Boolean) {
        if (visible && !canUpdateAction()) return
        _uiState.value = _uiState.value.copy(showConceptSheet = visible, conceptError = null)
    }

    fun setConceptDefaultAccount(accountId: Long?, accountName: String?) {
        if (!canUpdateAction()) return
        val editor = _uiState.value.conceptEditorState
        _uiState.value = _uiState.value.copy(
            conceptEditorState = editor.copy(
                defaultAccountId = accountId,
                defaultAccountName = accountName
            ),
            conceptError = null
        )
    }

    fun setConceptPerItem(enabled: Boolean) {
        if (!canUpdateAction()) return
        val editor = _uiState.value.conceptEditorState
        _uiState.value = _uiState.value.copy(
            conceptEditorState = editor.copy(applyConceptPerItem = enabled),
            conceptError = null
        )
    }

    fun setConceptItemAccount(index: Int, accountId: Long?, accountName: String?) {
        if (!canUpdateAction()) return
        val editor = _uiState.value.conceptEditorState
        if (index !in editor.items.indices) return
        val updatedItems = editor.items.toMutableList()
        updatedItems[index] = updatedItems[index].copy(
            expenseAccountId = accountId,
            expenseAccountName = accountName
        )
        _uiState.value = _uiState.value.copy(
            conceptEditorState = editor.copy(items = updatedItems),
            conceptError = null
        )
    }

    fun applyConceptToAllItems() {
        if (!canUpdateAction()) return
        val state = _uiState.value
        val editor = state.conceptEditorState
        val accountId = editor.defaultAccountId
        if (accountId == null) {
            _uiState.value = state.copy(
                conceptError = "Selecciona un concepto para aplicar a todos los items."
            )
            return
        }
        val updatedItems = editor.items.map { item ->
            item.copy(
                expenseAccountId = accountId,
                expenseAccountName = editor.defaultAccountName
            )
        }
        _uiState.value = state.copy(
            conceptEditorState = editor.copy(items = updatedItems),
            conceptError = null
        )
    }

    fun saveConcepts() {
        if (!canUpdateAction()) return
        val expense = _uiState.value.expense ?: return
        val editor = _uiState.value.conceptEditorState

        if (editor.items.isEmpty()) {
            _uiState.value = _uiState.value.copy(conceptError = "No hay items disponibles para actualizar.")
            return
        }

        val mode = if (editor.applyConceptPerItem) ExpenseConceptMode.PER_ITEM else ExpenseConceptMode.GLOBAL
        if (mode == ExpenseConceptMode.GLOBAL && editor.defaultAccountId == null) {
            _uiState.value = _uiState.value.copy(conceptError = "Selecciona un concepto para toda la factura.")
            return
        }
        if (mode == ExpenseConceptMode.PER_ITEM &&
            editor.defaultAccountId == null &&
            editor.items.none { it.expenseAccountId != null }
        ) {
            _uiState.value = _uiState.value.copy(
                conceptError = "Selecciona al menos un concepto para guardar los cambios."
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSavingConcepts = true,
                conceptError = null,
                loadingBottomSheet = LoadingBottomSheetState(LoadingState.LOADING, "Guardando conceptos...")
            )
            try {
                val expenseId = expense.id ?: throw IllegalStateException("No expense selected")
                val payload = buildExpenseCategorizationPayload(
                    defaultAccountId = editor.defaultAccountId,
                    mode = mode,
                    items = editor.items.map { item ->
                        com.teco.ventago.features.expenses.domain.ExpenseItemConceptSelection(
                            itemId = item.itemId,
                            lineNumber = item.lineNumber,
                            accountId = if (mode == ExpenseConceptMode.GLOBAL) editor.defaultAccountId else item.expenseAccountId
                        )
                    }
                )
                val updatedExpense = withContext(Dispatchers.IO) {
                    expensesService.categorizeExpense(expenseId, payload)
                }
                ExpensesSelectionStore.selected = updatedExpense
                _uiState.value = _uiState.value.copy(
                    expense = updatedExpense,
                    showConceptSheet = false,
                    isSavingConcepts = false,
                    snackbarMessage = "Conceptos actualizados correctamente.",
                    loadingBottomSheet = LoadingBottomSheetState(
                        LoadingState.SUCCESS,
                        "Conceptos actualizados correctamente."
                    )
                )
                populateConceptEditor(updatedExpense, keepSheetClosed = true)
                expensesService.publishExpenseUpdate(updatedExpense)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isSavingConcepts = false,
                    conceptError = e.message ?: "No se pudieron guardar los conceptos de gasto.",
                    loadingBottomSheet = LoadingBottomSheetState(
                        LoadingState.ERROR,
                        "No se pudieron guardar los conceptos de gasto."
                    )
                )
            }
        }
    }

    private fun canUpdateAction(): Boolean = _uiState.value.canUpdateExpenseAction

    private fun canDeleteAction(): Boolean = _uiState.value.canDeleteExpenseAction

    fun consumeSnackbar() {
        _uiState.value = _uiState.value.copy(snackbarMessage = null)
    }

    /**
     * Check if a credit lock exists: any unpaid credit payment should be
     * completed via "Marcar como pagado" instead of creating a new payment.
     */
    fun hasCreditLock(): Boolean {
        return getCreditLockPayment() != null
    }

    fun getCreditLockPayment(): ExpensePayment? {
        val expense = _uiState.value.expense ?: return null
        return expense.payments?.firstOrNull { payment ->
            payment.paymentMethod == "credit" &&
                payment.paymentStatus != "paid"
        }
    }

    fun generateAndOpenPdf() {
        val expense = _uiState.value.expense ?: return
        viewModelScope.launch {
            try {
                val pdfBytes = withContext(Dispatchers.Default) {
                    ExpensePdfGenerator.generate(expense)
                }
                val filename = "gasto_${expense.invoiceNumber ?: expense.id}.pdf"
                pdfSharer.openPdf(filename, pdfBytes)
            } catch (_: Exception) {}
        }
    }

    private fun normalizeDateForApi(rawDate: String?): String? {
        if (rawDate == null) return null
        val datePart = rawDate.trim().substringBefore("T")
        val parts = datePart.split("-")
        if (parts.size != 3) return null

        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null

        return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
    }

    private fun buildPaymentRequest(
        paymentMethod: String,
        amountPaid: Double,
        reference: String,
        notes: String,
        paymentDate: String?,
        dueDate: String?,
        paymentStatus: String? = null,
        proofFileUrl: String?,
        bankHint: BankHint?
    ): PaymentRequestResult {
        val normalizedPaymentDate = normalizeDateForApi(paymentDate)
        if (paymentDate != null && normalizedPaymentDate == null) {
            return PaymentRequestResult(error = "Formato de fecha de pago inválido.")
        }
        val normalizedDueDate = normalizeDateForApi(dueDate)
        if (dueDate != null && normalizedDueDate == null) {
            return PaymentRequestResult(error = "Formato de fecha de vencimiento inválido.")
        }

        return PaymentRequestResult(
            request = UpsertExpensePaymentRequest(
                paymentMethod = paymentMethod,
                amountPaid = amountPaid,
                reference = reference.ifBlank { null },
                bankAccountId = bankHint?.accountId,
                bankReference = bankHint?.reference,
                notes = notes.ifBlank { null },
                paymentDate = normalizedPaymentDate?.let { "${it}T00:00:00-05:00" },
                dueDate = normalizedDueDate?.let { "${it}T23:59:59-05:00" },
                proofFileUrl = proofFileUrl,
                paymentStatus = paymentStatus
            )
        )
    }

    private fun showLoading(title: String) {
        _uiState.value = _uiState.value.copy(
            loadingBottomSheet = LoadingBottomSheetState(LoadingState.LOADING, title)
        )
    }

    private fun showSuccess(title: String) {
        _uiState.value = _uiState.value.copy(
            loadingBottomSheet = LoadingBottomSheetState(LoadingState.SUCCESS, title)
        )
    }

    private fun showError(title: String) {
        _uiState.value = _uiState.value.copy(
            loadingBottomSheet = LoadingBottomSheetState(LoadingState.ERROR, title)
        )
    }

    private fun loadConceptEditorData(expense: Expense) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                conceptEditorState = _uiState.value.conceptEditorState.copy(isLoadingAccounts = true)
            )
            try {
                val accounts = withContext(Dispatchers.IO) {
                    expensesService.getExpenseAccounts(includeInactive = false)
                }
                populateConceptEditor(expense, accounts)
            } catch (_: Exception) {
                populateConceptEditor(expense, emptyList())
                _uiState.value = _uiState.value.copy(
                    conceptError = "No se pudieron cargar los conceptos de gasto."
                )
            }
        }
    }

    private fun populateConceptEditor(
        expense: Expense,
        accounts: List<com.teco.ventago.features.expenses.domain.models.ExpenseAccount> = _uiState.value.conceptEditorState.expenseAccounts,
        keepSheetClosed: Boolean = false
    ) {
        val inferredDefault = inferDefaultExpenseAccount(
            defaultAccountId = expense.defaultAccountId,
            items = expense.toConceptSelections()
        )
        val mode = resolveExpenseConceptMode(
            defaultAccountId = inferredDefault,
            items = expense.toConceptSelections()
        )
                val defaultName = expense.defaultAccount?.name
                    ?: expense.defaultAccountId?.let { "Concepto #$it" }
                    ?: expense.items.orEmpty()
                        .mapNotNull { it.expenseAccount?.name ?: it.expenseAccountId?.let { id -> "Concepto #$id" } }
                        .distinct()
                        .singleOrNull()

        val shouldOpenSheet = _uiState.value.pendingOpenCategorization && !keepSheetClosed
        _uiState.value = _uiState.value.copy(
            conceptEditorState = ExpenseConceptEditorState(
                defaultAccountId = inferredDefault,
                defaultAccountName = defaultName,
                applyConceptPerItem = mode == ExpenseConceptMode.PER_ITEM,
                items = expense.items.orEmpty().map { item ->
                    ExpenseConceptEditableItem(
                        itemId = item.id,
                        lineNumber = item.lineNumber,
                        description = item.description ?: "Sin descripcion",
                        expenseAccountId = item.expenseAccountId,
                        expenseAccountName = item.expenseAccount?.name
                            ?: item.expenseAccountId?.let { "Concepto #$it" }
                    )
                },
                expenseAccounts = accounts,
                isLoadingAccounts = false
            ),
            showConceptSheet = shouldOpenSheet,
            pendingOpenCategorization = false
        )
    }

    private data class PaymentRequestResult(
        val request: UpsertExpensePaymentRequest? = null,
        val error: String? = null
    )

    private fun applyPaymentMutationLocally(mutation: ExpensePaymentMutationResult) {
        val currentExpense = _uiState.value.expense ?: return
        val updatedExpense = if (mutation.summary != null) {
            applyExpenseSummary(currentExpense, mutation.summary)
        } else {
            applyUpsertedPayment(currentExpense, mutation.payment)
        }
        publishUpdatedExpense(updatedExpense)
    }

    private fun applyDeletedPaymentMutationLocally(paymentId: Long, result: ExpensePaymentDeleteResult) {
        val currentExpense = _uiState.value.expense ?: return
        val updatedExpense = if (result.summary != null) {
            applyExpenseSummary(currentExpense, result.summary)
        } else {
            applyDeletedPayment(currentExpense, paymentId)
        }
        publishUpdatedExpense(updatedExpense)
    }

    private fun publishUpdatedExpense(updatedExpense: Expense) {
        _uiState.value = _uiState.value.copy(expense = updatedExpense)
        expensesService.publishExpenseUpdate(updatedExpense)
    }

    private fun mergePaymentWithFallbacks(
        paymentId: Long,
        backend: ExpensePayment?,
        request: UpsertExpensePaymentRequest,
        fallback: ExpensePayment?
    ): ExpensePayment {
        val currentExpenseId = _uiState.value.expense?.id
        return ExpensePayment(
            id = paymentId,
            expenseId = backend?.expenseId ?: fallback?.expenseId ?: currentExpenseId,
            paymentMethod = backend?.paymentMethod ?: request.paymentMethod.ifBlank { fallback?.paymentMethod ?: "cash" },
            paymentStatus = backend?.paymentStatus ?: request.paymentStatus ?: fallback?.paymentStatus,
            amountPaid = backend?.amountPaid ?: request.amountPaid,
            reference = backend?.reference ?: request.reference ?: fallback?.reference,
            bankAccountId = (backend?.bankAccountId ?: request.bankAccountId ?: fallback?.bankAccountId)?.takeIf { it > 0 },
            bankReference = (backend?.bankReference ?: request.bankReference ?: fallback?.bankReference)?.ifBlank { null },
            proofFileUrl = backend?.proofFileUrl ?: request.proofFileUrl ?: fallback?.proofFileUrl,
            proofFileName = backend?.proofFileName ?: fallback?.proofFileName,
            notes = backend?.notes ?: request.notes ?: fallback?.notes,
            paymentDate = backend?.paymentDate ?: request.paymentDate ?: fallback?.paymentDate,
            dueDate = backend?.dueDate ?: request.dueDate ?: fallback?.dueDate,
            isOverdue = backend?.isOverdue ?: fallback?.isOverdue,
            daysOverdue = backend?.daysOverdue ?: fallback?.daysOverdue,
            createdAt = backend?.createdAt ?: fallback?.createdAt,
            updatedAt = backend?.updatedAt ?: fallback?.updatedAt
        )
    }
}
