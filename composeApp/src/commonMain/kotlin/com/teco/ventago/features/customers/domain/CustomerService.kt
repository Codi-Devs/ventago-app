package com.teco.ventago.features.customers.domain

import com.teco.ventago.core.Paged
import com.teco.ventago.core.cache.CacheUtils
import com.teco.ventago.core.cache.ICacheService
import com.teco.ventago.core.changes.IChangesManager
import com.teco.ventago.core.logger.ILoggerService
import com.teco.ventago.core.logger.Log
import com.teco.ventago.core.logger.LogLevel
import com.teco.ventago.features.customers.data.repository.ICustomerRepository
import com.teco.ventago.features.customers.data.repository.dto.CustomerCreatedDto
import com.teco.ventago.features.customers.domain.models.CreateBillingAddressRequest
import com.teco.ventago.features.customers.domain.models.CustomerAddress
import com.teco.ventago.features.customers.domain.models.Customer
import com.teco.ventago.features.customers.domain.models.CustomerDetails
import com.teco.ventago.features.customers.domain.models.CustomerListItem
import com.teco.ventago.features.customers.domain.models.UpdateBillingAddressRequest
import com.teco.ventago.features.customers.domain.models.UpdateCustomerDetailsRequest
import com.teco.ventago.features.customers.domain.models.UpdateDefaultCustomerAddressRequest
import com.teco.ventago.features.customers.domain.models.ValidateRucResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock.System.now
import kotlin.time.ExperimentalTime

private const val customerRefreshPageSize = 50

class CustomerService(
    private val repository: ICustomerRepository,
    private val loggerService: ILoggerService,
    private val cache: ICacheService,
    private val changesManager: IChangesManager,
    private val appScope: CoroutineScope
) {

    private val state = MutableStateFlow<Paged<CustomerListItem>>(empty())
    private val loadMutex = Mutex()
    private var currentBusinessId: Int? = null
    private var changesJob: Job? = null
    private val customerPageChains = mutableMapOf<String, CustomerPageChain>()

    var editingCustomer: CustomerListItem? = null


    fun observe(): StateFlow<Paged<CustomerListItem>> = state.asStateFlow()

    fun initialize(businessId: Int, loadData: Boolean = false) {
        currentBusinessId = businessId
        appScope.launch(Dispatchers.Default) {
            // 1) try cache fast-path
            cacheGet().let {
                state.value = it
            }
            // 3) start RTDB/Listener for invalidations
            startRealtimeSync()
            if (loadData) {
                refresh(businessId)
            }
        }
    }

    @OptIn(ExperimentalTime::class)
    suspend fun createCustomer(
        customer: Customer,
        businessId: Int
    ): CustomerCreatedDto {
        val res = repository.createCustomer(customer, businessId)
        val customers = state.value
        val newList = listOf(CustomerListItem(
            id = res.id,
            name = customer.name,
            email = customer.email,
            ruc = customer.ruc,
            status = 1,
            invoiceCustomer = if (customer.invoiceCustomer) 1 else 0,
            updatedAt = now().epochSeconds,
            taxExempt = customer.taxExempt,
            taxRetentionCode = customer.taxRetentionCode,
            taxRetentionPercent = customer.taxRetentionPercent,
            cedulaCf = customer.cedulaCF,
        )) + customers.items

        val newPaged = Paged(
            items = newList,
            page = customers.page,
            size = customers.size,
            total = customers.total + 1,
        )
        state.value = newPaged
        saveCache(newPaged)
        return res
    }

    suspend fun listCustomers(
        businessId: Int,
        page: Int,
        size: Int,
        ruc: String? = null,
        email: String? = null,
        name: String? = null
    ): Paged<CustomerListItem> {
        val listed = loadCustomerPage(businessId, page, size, ruc, email, name)
        val customers = listed.page
        val mergedCustomers = if (page <= 0) {
            customers
        } else {
            val current = state.value
            customers.copy(
                items = (current.items + customers.items).distinctBy { it.id }
            )
        }
        state.value = mergedCustomers
        saveCache(mergedCustomers)
        return mergedCustomers
    }

    private suspend fun loadCustomerPage(
        businessId: Int,
        page: Int,
        size: Int,
        ruc: String?,
        email: String?,
        name: String?
    ) = if (size >= customerRefreshPageSize || !name.isNullOrBlank()) {
        repository.listCustomers(businessId, page, size, ruc, email, name)
    } else {
        val key = listOf(
            businessId,
            size,
            ruc.orEmpty().trim(),
            email.orEmpty().trim(),
            name.orEmpty().trim()
        ).joinToString("|")
        val chain = customerPageChains.getOrPut(key) { CustomerPageChain(newCustomerRevision()) }
        val cursor = if (page > 0) chain.nextCursors[page - 1].orEmpty() else ""
        if (page <= 0) {
            chain.nextCursors.clear()
        }
        val listed = try {
            repository.listCustomers(
                businessId,
                page,
                size,
                ruc,
                email,
                name,
                cursor.takeIf { it.isNotBlank() },
                chain.revision
            )
        } catch (error: Exception) {
            if (cursor.isBlank() || !error.isCustomerCursorError()) throw error
            chain.nextCursors.clear()
            repository.listCustomers(businessId, page, size, ruc, email, name, null, chain.revision)
        }
        if (listed.nextCursor.isNotBlank()) {
            chain.nextCursors[page] = listed.nextCursor
        }
        listed
    }

    suspend fun searchCustomersByName(
        businessId: Int,
        name: String,
        limit: Int
    ): List<CustomerListItem> {
        if (name.isBlank()) return emptyList()

        return repository.listCustomers(
            businessId = businessId,
            page = 0,
            size = limit,
            ruc = null,
            email = null,
            name = name
        ).page.items.take(limit)
    }

    suspend fun findCustomersByRuc(
        businessId: Int,
        ruc: String,
        limit: Int = 20
    ): List<CustomerListItem> {
        if (ruc.isBlank()) return emptyList()

        return repository.listCustomers(
            businessId = businessId,
            page = 0,
            size = limit,
            ruc = ruc.trim(),
            email = null,
            name = null
        ).page.items.take(limit)
    }

    suspend fun validateRUC(ruc: String, businessId: Int): ValidateRucResponse {
        return repository.validateRUC(ruc, businessId)
    }

    suspend fun validateRUCRegister(ruc: String): ValidateRucResponse {
        return repository.validateRUCRegister(ruc)
    }

    suspend fun getCustomerById(
        businessId: Int,
        customerId: Long
    ): CustomerDetails {
        return repository.getCustomerById(businessId, customerId)
    }

    suspend fun updateCustomerDetails(
        businessId: Int,
        customerId: Long,
        request: UpdateCustomerDetailsRequest
    ): Boolean {
        val updated = repository.updateCustomerDetails(businessId, customerId, request)
        if (updated) {
            val customers = state.value
            val newItems = customers.items.map { item ->
                if (item.id == customerId) {
                    item.copy(
                        email = request.email,
                        taxExempt = request.taxExempt,
                        taxRetentionCode = request.taxRetentionCode,
                        taxRetentionPercent = request.taxRetentionPercent,
                    )
                } else {
                    item
                }
            }
            val newPaged = customers.copy(items = newItems)
            state.value = newPaged
            saveCache(newPaged)
        }
        return updated
    }

    suspend fun updateDefaultCustomerAddress(
        businessId: Int,
        customerId: Long,
        addressLine: String,
        locationCode: String?,
        email: String,
    ): Boolean {
        val updated = repository.updateDefaultCustomerAddress(
            businessId = businessId,
            customerId = customerId,
            request = UpdateDefaultCustomerAddressRequest(
                addressLine = addressLine,
                locationCode = locationCode?.ifBlank { null },
                email = email,
            )
        )
        if (updated) {
            val customers = state.value
            val newItems = customers.items.map { item ->
                if (item.id == customerId) {
                    item.copy(email = email.ifBlank { null })
                } else {
                    item
                }
            }
            val newPaged = customers.copy(items = newItems)
            state.value = newPaged
            saveCache(newPaged)
        }
        return updated
    }

    suspend fun deleteCustomer(
        businessId: Int,
        customerId: Long
    ): Boolean {
        val deleted = repository.deleteCustomer(businessId, customerId)
        if (deleted) {
            val customers = state.value
            val newItems = customers.items.filterNot { it.id == customerId }
            val newPaged = customers.copy(
                items = newItems,
                total = (customers.total - 1).coerceAtLeast(0)
            )
            state.value = newPaged
            saveCache(newPaged)
        }
        return deleted
    }

    suspend fun listCustomerAddresses(
        businessId: Int,
        invoiceCustomerId: Int
    ): List<CustomerAddress> {
        return repository.listCustomerAddresses(businessId, invoiceCustomerId)
    }

    suspend fun createCustomerAddress(
        businessId: Int,
        customerId: Long,
        request: CreateBillingAddressRequest
    ): Boolean {
        return repository.createCustomerAddress(businessId, customerId, request)
    }

    suspend fun updateCustomerAddress(
        businessId: Int,
        customerId: Long,
        addressId: Long,
        request: UpdateBillingAddressRequest
    ): Boolean {
        return repository.updateCustomerAddress(businessId, customerId, addressId, request)
    }

    suspend fun deleteCustomerAddress(
        businessId: Int,
        customerId: Long,
        addressId: Long
    ): Boolean {
        return repository.deleteCustomerAddress(businessId, customerId, addressId)
    }

    suspend fun refresh(businessIdOpt: Int? = currentBusinessId) {
        if (businessIdOpt != null && businessIdOpt != currentBusinessId) {
            currentBusinessId = businessIdOpt
        }
        val businessId = currentBusinessId ?: return
        loadMutex.withLock {
            runCatching { repository.listCustomers(businessId, 0, 50, null, null, null).page }
                .onSuccess { customers ->
                    state.value = customers
                    saveCache(customers)
                }
                .onFailure {
                    loggerService.sendLog(
                        Log(
                            LogLevel.ERROR,
                            "CustomerService::refresh",
                            "Error refreshing customers: ${it.message ?: "UNKNOWN"}"
                        )
                    )
                }
        }
    }

    private fun startRealtimeSync() {
        changesJob?.cancel()
        changesJob = changesManager.customersListener()
            .onEach { value ->
                if (value != 1) {
                    refresh()
                }
            }
            .catch { e ->
                loggerService.sendLog(
                    Log(
                        LogLevel.ERROR,
                        "CustomerService::startRealtimeSync",
                        "Error listening for customer cache changes: ${e.message ?: "UNKNOWN"}"
                    )
                )
            }
            .launchIn(appScope)
    }

    private suspend fun cacheGet(): Paged<CustomerListItem> =
        runCatching { cache.getCache<Paged<CustomerListItem>>(CacheUtils.CUSTOMERS) }.getOrNull()
            ?: empty()

    private fun saveCache(value: Paged<CustomerListItem>) {
        appScope.launch(Dispatchers.Default) {
            runCatching { cache.saveCache(CacheUtils.CUSTOMERS, value) }
        }
    }

    fun clear() {
        currentBusinessId = null
        changesJob?.cancel()
        changesJob = null
        customerPageChains.clear()
        state.value = empty()
    }

    private fun newCustomerRevision(): String = buildString {
        repeat(4) {
            append(kotlin.random.Random.nextInt().toUInt().toString(16))
        }
    }

    private fun Exception.isCustomerCursorError(): Boolean {
        val message = message.orEmpty()
        return message.contains("O_RP_002") || message.contains("O_RP_005")
    }

    private data class CustomerPageChain(
        val revision: String,
        val nextCursors: MutableMap<Int, String> = mutableMapOf()
    )

    private fun empty(): Paged<CustomerListItem> {
        return Paged(
            items = emptyList(),
            page = 0,
            size = 50,
            total = 0,
        )
    }

}
