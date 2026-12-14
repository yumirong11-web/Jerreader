package com.jerreader.android.translation

import com.jerreader.shared.translation.AIChatMessage
import com.jerreader.shared.translation.AIChatRole
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

/**
 * A real OpenRouter smoke test, runnable as an ordinary host JVM unit test
 * (no emulator, no Android context):
 *
 *   GET /models → keep and rank the free text models → choose the first
 *   → build the real chat-completions request → send it → read the answer.
 *
 * It is opt-in because the repository requires the default test suite not to
 * depend on the network:
 *
 *   1. put the key in `.openrouter-api-key` at the repository root (gitignored);
 *   2. set `JERREADER_RUN_OPENROUTER_LIVE_TEST=1`;
 *   3. run
 *      `./gradlew :androidApp:testDebugUnitTest --tests
 *       com.jerreader.android.translation.OpenRouterLiveSmokeTest`.
 *
 * Without the flag, or without the file, JUnit skips it.
 */
class OpenRouterLiveSmokeTest {

    @Test
    fun liveModelListSelectionAndConnectivity() = runBlocking {
        assumeTrue(
            "Set JERREADER_RUN_OPENROUTER_LIVE_TEST=1 to run this live test.",
            System.getenv("JERREADER_RUN_OPENROUTER_LIVE_TEST") == "1"
        )
        val keyFile = File(repositoryRoot(), ".openrouter-api-key")
        assumeTrue(
            "Create .openrouter-api-key at the repository root (gitignored) to run this live test.",
            keyFile.isFile
        )
        val key = keyFile.readText().trim()
        assumeTrue("The .openrouter-api-key file is empty.", key.isNotEmpty())

        withTimeout(120_000.milliseconds) {
            val catalog = OpenRouterFreeModelCatalog(UrlConnectionAIModelCatalogTransport())
            val models = catalog.fetch("https://openrouter.ai/api/v1", key)
            assertTrue("OpenRouter returned no free text models.", models.isNotEmpty())

            val transport = UrlConnectionTranslationTransport()
            val failures = mutableListOf<String>()
            var answered: String? = null

            // Like the app, try the best free model first and move on when its
            // quota/rate refuses the request.
            for (model in models.take(5)) {
                val direct = DirectAIConfiguration(
                    kind = AIProviderKind.OPENROUTER,
                    displayName = "OpenRouter",
                    endpoint = AIEndpoint.url(
                        "https://openrouter.ai/api/v1",
                        AIAPIStyle.CHAT_COMPLETIONS
                    )!!,
                    model = model.id,
                    apiKey = key,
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
                val response = try {
                    transport.post(prepared.url, prepared.headers, prepared.body)
                } catch (error: Exception) {
                    failures += "${model.id}: ${error::class.simpleName}: ${error.message}"
                    continue
                }
                if (response.statusCode !in 200..299) {
                    failures += "${model.id}: HTTP ${response.statusCode} ${response.body.take(160)}"
                    continue
                }
                val text = runCatching {
                    JSONObject(response.body).optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.opt("content") as? String
                }.getOrNull()
                if (!text.isNullOrBlank()) {
                    answered = model.id
                    println("OpenRouter live test: $answered answered the probe.")
                    break
                }
                failures += "${model.id}: empty or unreadable answer"
            }

            assertNotNull(
                "No free model answered. Tried: ${failures.joinToString("; ")}",
                answered
            )
        }
    }

    /** Gradle unit tests may start in the module directory; walk up to the repository. */
    private fun repositoryRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("Repository root not found above ${File("").absolutePath}")
    }
}
