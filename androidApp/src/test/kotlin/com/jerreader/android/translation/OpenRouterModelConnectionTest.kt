package com.jerreader.android.translation

import com.jerreader.shared.translation.AIChatMessage
import com.jerreader.shared.translation.AIChatRole
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first-use path as a host unit test, no device and no network:
 *
 * 1. ask OpenRouter for its model list (fake catalog transport);
 * 2. keep and rank the free text models by context length;
 * 3. build the real chat-completions request for the chosen model;
 * 4. send it through a fake transport and parse the answer.
 *
 * This is the non-Android half of `ConfiguredTranslationService.testConnection`;
 * the settings persistence around it is covered by the settings tests.
 */
class OpenRouterModelConnectionTest {

    @Test
    fun theChosenFreeModelReceivesTheConnectivityProbe() = runBlocking {
        var catalogURL = ""
        var catalogHeaders: Map<String, String> = emptyMap()
        val catalog = OpenRouterFreeModelCatalog(
            AIModelCatalogTransport { url, headers ->
                catalogURL = url
                catalogHeaders = headers
                TranslationHttpResponse(
                    200,
                    """
                        {"data":[
                          {"id":"free-small:free","name":"Small","context_length":32000,
                           "pricing":{"prompt":"0","completion":"0"},
                           "architecture":{"output_modalities":["text"]}},
                          {"id":"free-large:free","name":"Large","context_length":200000,
                           "pricing":{"prompt":"0","completion":"0"},
                           "architecture":{"output_modalities":["text"]}}
                        ]}
                    """.trimIndent()
                )
            }
        )

        val models = catalog.fetch("https://openrouter.ai/api/v1", "test-key")
        assertEquals(listOf("free-large:free", "free-small:free"), models.map { it.id })
        assertTrue(catalogURL.endsWith("/models"))
        assertEquals("Bearer test-key", catalogHeaders["Authorization"])

        val chosen = models.first()
        val direct = DirectAIConfiguration(
            kind = AIProviderKind.OPENROUTER,
            displayName = "OpenRouter",
            endpoint = AIEndpoint.url("https://openrouter.ai/api/v1", AIAPIStyle.CHAT_COMPLETIONS)!!,
            model = chosen.id,
            apiKey = "test-key",
            style = AIAPIStyle.CHAT_COMPLETIONS,
            reasoning = null
        )
        val prepared = DirectAIRequests.prepared(
            direct,
            listOf(
                AIChatMessage(AIChatRole.SYSTEM, "You are a translator."),
                AIChatMessage(AIChatRole.USER, "Hello.")
            ),
            quick = true,
            stream = false
        )

        var sentURL = ""
        var sentBody = ""
        val transport = TranslationHttpTransport { url, _, body ->
            sentURL = url
            sentBody = body
            TranslationHttpResponse(200, """{"choices":[{"message":{"content":"Hello!"}}]}""")
        }
        val response = transport.post(prepared.url, prepared.headers, prepared.body)

        assertEquals(200, response.statusCode)
        assertTrue(sentURL.endsWith("/chat/completions"))
        assertTrue("the probe must use the selected free model", sentBody.contains("free-large:free"))
        assertTrue("the probe must carry the test text", sentBody.contains("Hello."))
        assertEquals(
            "Hello!",
            JSONObject(response.body).getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message").getString("content")
        )
    }
}
