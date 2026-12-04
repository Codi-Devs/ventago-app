package com.teco.ventago.features.quotes.domain

import com.teco.ventago.core.LocalStorage
import com.teco.ventago.core.changes.IChangesManager
import com.teco.ventago.core.logger.ILoggerService
import com.teco.ventago.features.auth.domain.IAuthService
import com.teco.ventago.features.business.domain.BusinessService
import com.teco.ventago.features.quotes.data.repository.IQuotesRepository
import com.teco.ventago.features.quotes.domain.models.PagedQuotes
import com.teco.ventago.features.quotes.domain.models.Quote
import com.teco.ventago.features.quotes.domain.models.QuoteSettings
import com.teco.ventago.features.quotes.domain.models.requests.CancelQuoteRequest
import com.teco.ventago.features.quotes.domain.models.requests.CreateQuoteRequest
import com.teco.ventago.features.quotes.domain.models.requests.GetQuoteRequest
import com.teco.ventago.features.quotes.domain.models.requests.ListQuotesRequest
import com.teco.ventago.features.quotes.domain.models.requests.SendQuoteEmailRequest
import com.teco.ventago.features.quotes.domain.models.requests.UpdateQuoteRequest
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class QuotesService(
    private val repository: IQuotesRepository,
    private val businessService: BusinessService,
    private val logger: ILoggerService,
    private val authService: IAuthService,
    private val storage: LocalStorage,
    private val json: Json,
    private val changesManager: IChangesManager? = null,
) {

    private val settingsState = MutableStateFlow<QuoteSettings?>(null)

    private fun businessId(): Int? = businessService.business.value?.businessId

    init {
        loadCachedSettings()
    }

    fun quoteSettings(): StateFlow<QuoteSettings?> = settingsState.asStateFlow()

    suspend fun listQuotes(request: ListQuotesRequest, force: Boolean = false): PagedQuotes {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        if (force) forgetQuotesPages(businessId)
        val token = changesManager?.quotesToken(businessId).orEmpty()
        val key = quotesListCacheKey(businessId, request)
        val cached = peekQuotesPage(key)
        if (shouldServeCachedQuotesPage(force, token, cached?.token)) {
            return cached!!.page
        }
        val page = repository.listQuotes(businessId, request)
        if (token.isNotEmpty()) rememberQuotesPage(key, token, page, businessId)
        return page
    }

    fun observeListInvalidation(): Flow<Int> = changesManager?.quotesListener() ?: emptyFlow()

    suspend fun getQuote(request: GetQuoteRequest): Quote {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.getQuote(businessId, request)
    }

    suspend fun getQuotePdf(quoteId: Long): String {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.getQuotePdf(businessId, quoteId)
    }

    suspend fun sendQuoteEmail(request: SendQuoteEmailRequest): Boolean {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.sendQuoteEmail(businessId, request)
    }

    suspend fun cancelQuote(request: CancelQuoteRequest): Boolean {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.cancelQuote(businessId, request).also { saved ->
            if (saved) forgetQuotesPages(businessId)
        }
    }

    suspend fun createQuote(request: CreateQuoteRequest): Quote {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.createQuote(businessId, request).also {
            forgetQuotesPages(businessId)
        }
    }

    suspend fun updateQuote(request: UpdateQuoteRequest): Quote {
        val businessId = businessId() ?: throw IllegalStateException("No business selected")
        return repository.updateQuote(businessId, request).also {
            forgetQuotesPages(businessId)
        }
    }

    suspend fun refreshQuoteSettings(): QuoteSettings? {
        if (!authService.isAuthenticated()) {
            return settingsState.value
        }
        if (authService.getJwtToken().isNullOrBlank()) {
            return settingsState.value
        }
        val businessId = businessId() ?: return settingsState.value
        val settings = runCatching { repository.getQuoteSettings(businessId) }
            .getOrNull() ?: return settingsState.value
        settingsState.value = settings
        storeCachedSettings(settings)
        return settings
    }

    suspend fun updateQuoteSettings(settings: QuoteSettings): Boolean {
        if (!authService.isAuthenticated()) {
            return false
        }
        val businessId = businessId() ?: return false
        val updated = runCatching { repository.updateQuoteSettings(businessId, settings) }
            .getOrDefault(false)
        if (updated) {
            settingsState.value = settings
            storeCachedSettings(settings)
        }
        return updated
    }

    fun clearSettings() {
        settingsState.value = null
        storage.deleteObject(CACHE_KEY_SETTINGS)
    }

    private fun forgetQuotesPages(businessId: Int) {
        val raw = storage.string(QUOTES_LIST_CACHE_KEY).orEmpty()
        if (raw.isEmpty()) return
        val file = runCatching { json.decodeFromString(QuotesListCacheFile.serializer(), raw) }.getOrNull()
            ?: return
        val prefix = "$businessId|"
        val kept = file.pages.filterKeys { !it.startsWith(prefix) }
        if (kept.size == file.pages.size) return
        storage.set(QUOTES_LIST_CACHE_KEY, json.encodeToString(QuotesListCacheFile.serializer(), QuotesListCacheFile(kept)))
    }

    private fun quotesListCacheKey(businessId: Int, request: ListQuotesRequest): String {
        return listOf(
            businessId,
            request.page,
            request.pageSize,
            request.customerName.orEmpty(),
            request.customerRuc.orEmpty(),
            request.quoteNumber.orEmpty(),
            request.status?.toString().orEmpty(),
        ).joinToString("|")
    }

    private fun peekQuotesPage(key: String): QuotesListCachePage? {
        val raw = storage.string(QUOTES_LIST_CACHE_KEY).orEmpty()
        if (raw.isEmpty()) return null
        val file = runCatching { json.decodeFromString(QuotesListCacheFile.serializer(), raw) }.getOrNull()
            ?: return null
        return file.pages[key]
    }

    private fun rememberQuotesPage(key: String, token: String, page: PagedQuotes, businessId: Int) {
        if (token.isEmpty()) return
        val current = storage.string(QUOTES_LIST_CACHE_KEY).orEmpty()
        val pages = (runCatching { json.decodeFromString(QuotesListCacheFile.serializer(), current) }
            .getOrNull()?.pages ?: emptyMap()).toMutableMap()
        val prefix = "$businessId|"
        pages.keys.filter { it.startsWith(prefix) && pages[it]?.token != token }.toList()
            .forEach { pages.remove(it) }
        pages[key] = QuotesListCachePage(
            token = token,
            savedAt = Clock.System.now().toEpochMilliseconds(),
            page = page,
        )
        val businessKeys = pages.keys.filter { it.startsWith(prefix) }
            .sortedByDescending { pages[it]?.savedAt ?: 0L }
        businessKeys.drop(QUOTES_LIST_CACHE_LIMIT).forEach { pages.remove(it) }
        storage.set(QUOTES_LIST_CACHE_KEY, json.encodeToString(QuotesListCacheFile.serializer(), QuotesListCacheFile(pages)))
    }

    private fun loadCachedSettings() {
        val cached = storage.string(CACHE_KEY_SETTINGS) ?: return
        val parsed = runCatching {
            json.decodeFromString(QuoteSettings.serializer(), cached)
        }.getOrNull()
        if (parsed != null) {
            settingsState.value = parsed
        }
    }

    private fun storeCachedSettings(settings: QuoteSettings) {
        runCatching {
            val encoded = json.encodeToString(QuoteSettings.serializer(), settings)
            storage.set(CACHE_KEY_SETTINGS, encoded)
        }
    }

    private companion object {
        const val CACHE_KEY_SETTINGS = "quote_settings_cache"
        const val QUOTES_LIST_CACHE_KEY = "quotes_list_pages"
        const val QUOTES_LIST_CACHE_LIMIT = 20
    }
}

internal fun quotePageAfterId(page: Int, firstPage: Int, lastShownId: Long?): Long? =
    if (page > firstPage) lastShownId?.takeIf { it > 0L } else null

internal fun shouldServeCachedQuotesPage(force: Boolean, token: String, cachedToken: String?): Boolean =
    !force && token.isNotEmpty() && token == cachedToken

@Serializable
private data class QuotesListCachePage(
    val token: String,
    val savedAt: Long,
    val page: PagedQuotes,
)

@Serializable
private data class QuotesListCacheFile(
    val pages: Map<String, QuotesListCachePage> = emptyMap(),
)
