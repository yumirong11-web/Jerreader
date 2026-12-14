package com.jerreader.android.translation

import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One free text model OpenRouter currently lists. */
data class OpenRouterFreeModel(
    val id: String,
    val name: String,
    val contextLength: Int,
    val created: Long
)

/**
 * Free-model filtering and ordering for OpenRouter. It publishes no parameter
 * count, so models are ordered by their context length, then by creation time.
 */
object OpenRouterFreeModelPolicy {

    fun parse(body: String): List<OpenRouterFreeModel> {
        // todo 在网络读取检查响应的大小
        // if (body.toByteArray(Charsets.UTF_8).size > 4_000_000) throw AIModelCatalogException.invalid()
        val root = runCatching { JSONObject(body) }.getOrElse { throw AIModelCatalogException.invalid() }
        val rows = root.optJSONArray("data") ?: throw AIModelCatalogException.invalid()
        val models = mutableListOf<OpenRouterFreeModel>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            models += model(row) ?: break
        }
        return rank(models)
    }

    fun rank(models: List<OpenRouterFreeModel>): List<OpenRouterFreeModel> =
        models.distinctBy(OpenRouterFreeModel::id).sortedWith(
            compareByDescending<OpenRouterFreeModel> { it.contextLength }
                .thenByDescending { it.created }
                .thenBy { it.id }
        )

    private fun model(row: JSONObject): OpenRouterFreeModel? {
        val id = row.optString("id").trim().takeIf { it.isNotEmpty() } ?: return null
        if (id.any(Char::isWhitespace)) return null
        if (!isFree(row, id)) return null
        val name = row.optString("name").trim().takeIf(String::isNotEmpty) ?: id
        return OpenRouterFreeModel(
            id = id,
            name = name,
            contextLength = row.optInt("context_length", 0),
            created = row.optLong("created", 0)
        )
    }

    private fun isFree(row: JSONObject, id: String): Boolean {
        val pricing = row.optJSONObject("pricing")
        val prompt = pricing?.optString("prompt")?.trim()?.toDoubleOrNull()
        val completion = pricing?.optString("completion")?.trim()?.toDoubleOrNull()
        val zeroPriced = (prompt == null || prompt == 0.0) && (completion == null || completion == 0.0)
        return zeroPriced || id.endsWith(":free", ignoreCase = true)
    }

}

/** Reads OpenRouter's public model list and keeps the free text models, best first. */
class OpenRouterFreeModelCatalog(
    private val transport: AIModelCatalogTransport = UrlConnectionAIModelCatalogTransport()
) {
    suspend fun fetch(baseURL: String, apiKey: String): List<OpenRouterFreeModel> = withContext(Dispatchers.IO) {
        val url = modelsURL(baseURL) ?: throw AIModelCatalogException.configuration()
        val key = apiKey.trim()
        if (key.isEmpty()) throw AIModelCatalogException.configuration()
        val response = transport.get(
            url,
            mapOf(
                "Authorization" to "Bearer $key",
                "X-Title" to "Jerreader"
            )
        )
        currentCoroutineContext().ensureActive()
        when {
            response.statusCode == 401 || response.statusCode == 403 ->
                throw AIModelCatalogException("OpenRouter API Key 无效或没有权限，请检查后重试。")
            response.statusCode !in 200..299 ->
                throw AIModelCatalogException("无法获取 OpenRouter 免费模型列表，请稍后重试。")
            else -> OpenRouterFreeModelPolicy.parse(response.body)
        }
    }

    private fun modelsURL(baseURL: String): String? {
        val uri = runCatching { URI(baseURL.trim()) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrEmpty() ||
            uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        return baseURL.trim().trimEnd('/') + "/models/?sort=pricing-low-to-high"
    }
}
