package com.jerreader.android.translation

import com.jerreader.shared.translation.AIActionRequest
import com.jerreader.shared.translation.AIActionResult
import com.jerreader.shared.translation.AIReadingActionService
import com.jerreader.shared.translation.ContextExplanationRequest
import com.jerreader.shared.translation.ContextExplanationResult
import com.jerreader.shared.translation.ContextExplanationService
import com.jerreader.shared.translation.MangaPageBlockTranslation
import com.jerreader.shared.translation.MangaPageTranslationInput
import com.jerreader.shared.translation.MangaPageTranslationPlan
import com.jerreader.shared.translation.MangaPageTranslationPolicy
import com.jerreader.shared.translation.MangaPageTranslationResult
import com.jerreader.shared.translation.PageTranslationService
import com.jerreader.shared.translation.ProviderFailureKind
import com.jerreader.shared.translation.StreamingContextExplanationService
import com.jerreader.shared.translation.StreamingTranslationService
import com.jerreader.shared.translation.TranslationFailure
import com.jerreader.shared.translation.TranslationProviderMode
import com.jerreader.shared.translation.TranslationRequest
import com.jerreader.shared.translation.TranslationResult
import com.jerreader.shared.translation.TranslationService

/**
 * Uses OpenRouter's free text models: on the first request the placeholder is
 * replaced by the current free list, ordered by context length; a model whose
 * daily quota/rate is used up is swapped for the next one and the request is
 * retried. A stream that already showed text is not retried, so the card never
 * mixes two answers.
 *
 * Every other provider passes straight through. The service sits outside the
 * cache: a cache hit stops before this layer, a miss reaches it.
 */
class OpenRouterFreeModelRotationService(
    private val delegate: TranslationService,
    private val settings: AndroidTranslationSettingsStore,
    private val pageDelegate: PageTranslationService,
    private val catalog: OpenRouterFreeModelCatalog = OpenRouterFreeModelCatalog()
) : StreamingTranslationService, StreamingContextExplanationService, AIReadingActionService, PageTranslationService {

    override val identifier: String get() = delegate.identifier

    private val streaming: StreamingTranslationService?
        get() = delegate as? StreamingTranslationService

    private val streamingExplanation: StreamingContextExplanationService?
        get() = delegate as? StreamingContextExplanationService

    private val readingActions: AIReadingActionService?
        get() = delegate as? AIReadingActionService

    override suspend fun translate(request: TranslationRequest): TranslationResult =
        withRotation { delegate.translate(request) }

    /** The 学习 → 翻译 page's one-request provider override also rotates free models. */
    suspend fun translate(
        request: TranslationRequest,
        override: StandaloneTranslationOverride
    ): TranslationResult {
        val cached = delegate as? CachedTranslationService ?: return translate(request)
        if (override.providerMode != TranslationProviderMode.DIRECT_API) {
            return cached.translate(request, override)
        }
        return withRotation { cached.translate(request, override) }
    }

    override suspend fun translateStreaming(
        request: TranslationRequest,
        onPartial: (String) -> Unit
    ): TranslationResult = withRotation(streaming = true) { markPartial ->
        val service = streaming
        if (service == null) {
            delegate.translate(request)
        } else {
            service.translateStreaming(request) { text ->
                markPartial()
                onPartial(text)
            }
        }
    }

    override suspend fun explain(request: ContextExplanationRequest): ContextExplanationResult =
        withRotation { (delegate as ContextExplanationService).explain(request) }

    override suspend fun explainStreaming(
        request: ContextExplanationRequest,
        onPartial: (String) -> Unit
    ): ContextExplanationResult = withRotation(streaming = true) { markPartial ->
        val service = streamingExplanation
        if (service == null) {
            (delegate as ContextExplanationService).explain(request)
        } else {
            service.explainStreaming(request) { text ->
                markPartial()
                onPartial(text)
            }
        }
    }

    override suspend fun perform(
        request: AIActionRequest,
        onPartial: (String) -> Unit
    ): AIActionResult = withRotation(streaming = true) { markPartial ->
        val service = readingActions ?: throw TranslationFailure.ServiceUnavailable
        service.perform(request) { text ->
            markPartial()
            onPartial(text)
        }
    }

    override fun pageTranslationPlan(input: MangaPageTranslationInput): MangaPageTranslationPlan =
        pageDelegate.pageTranslationPlan(input)

    /**
     * A page is many requests; rotation retries the whole page when its result
     * stops because the current free model is out of quota. Blocks already
     * shown are provisional, as the page protocol already says.
     */
    override suspend fun translatePage(
        input: MangaPageTranslationInput,
        onPartial: ((List<MangaPageBlockTranslation>) -> Unit)?
    ): MangaPageTranslationResult {
        ensureFreeModels()
        var attempts = 0
        while (true) {
            val result = try {
                pageDelegate.translatePage(input, onPartial)
            } catch (error: TranslationFailure) {
                if (!isQuota(error) || !rotateToNextFreeModel()) throw error
                attempts++
                if (attempts >= MAX_PAGE_ATTEMPTS) throw error
                continue
            }
            val failure = result.failure
            if (failure == null || !isQuota(failure) || !rotateToNextFreeModel()) return result
            attempts++
            if (attempts >= MAX_PAGE_ATTEMPTS) return result
        }
    }

    private suspend fun <T> withRotation(
        streaming: Boolean = false,
        block: suspend (markPartial: () -> Unit) -> T
    ): T {
        ensureFreeModels()
        var attempts = 0
        while (true) {
            var showedText = false
            try {
                return block { showedText = true }
            } catch (error: TranslationFailure) {
                if (!isQuota(error) || (streaming && showedText)) throw error
                if (!rotateToNextFreeModel()) throw error
                attempts++
                if (attempts >= MAX_ATTEMPTS) throw error
            }
        }
    }

    /**
     * The first OpenRouter request replaces the placeholder with the ranked
     * free list. A user who picked a model from that list keeps it.
     */
    private suspend fun ensureFreeModels() {
        val entry = settings.aiProviders.value.active
        if (entry.kind != AIProviderKind.OPENROUTER) return
        if (entry.model != OPENROUTER_AUTO_MODEL && entry.models.any { it.id == entry.model }) return
        val key = settings.apiKey(entry.id)
        if (key.isBlank()) return
        val free = try {
            catalog.fetch(entry.baseURL, key)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw TranslationFailure.ProviderRejected(
                error.message ?: "无法获取 OpenRouter 免费模型列表，请检查 API Key 或网络。"
            )
        }
        val models = free.take(MAX_FREE_MODELS).map { AIModelEntry(it.id, AIAPIStyle.CHAT_COMPLETIONS) }
        if (models.isEmpty()) {
            throw TranslationFailure.ProviderRejected("OpenRouter 当前没有可用的免费文本模型。")
        }
        settings.changeProviders { providers ->
            providers.updating(entry.id) { current ->
                current.copy(models = models, model = models.first().id)
            }
        }
    }

    private fun rotateToNextFreeModel(): Boolean {
        val entry = settings.aiProviders.value.active
        if (entry.kind != AIProviderKind.OPENROUTER) return false
        val index = entry.models.indexOfFirst { it.id == entry.model }
        val next = if (index >= 0) entry.models.getOrNull(index + 1) else entry.models.firstOrNull()
        if (next == null || next.id == entry.model) return false
        settings.changeProviders { providers ->
            providers.updating(entry.id) { it.copy(model = next.id) }
        }
        return true
    }

    private fun isQuota(error: Throwable): Boolean =
        MangaPageTranslationPolicy.providerFailureKind(error) == ProviderFailureKind.LIMIT

    private companion object {
        const val MAX_FREE_MODELS = 12
        const val MAX_ATTEMPTS = 8
        const val MAX_PAGE_ATTEMPTS = 4
    }
}
