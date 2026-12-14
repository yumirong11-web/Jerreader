package com.jerreader.android.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenRouterFreeModelsTest {

    @Test
    fun freeModelsRankByContextLengthThenCreation() {
        val body = """
            {"data":[
              {"id":"vendor/small-context:free","name":"Small 8x7B","context_length":32768,
               "pricing":{"prompt":"0","completion":"0"},"created":1,
               "architecture":{"output_modalities":["text"]}},
              {"id":"vendor/long-context:free","name":"Long Free","context_length":200000,
               "pricing":{"prompt":"0","completion":"0"},"created":3,
               "architecture":{"output_modalities":["text"]}},
              {"id":"vendor/mid-context:free","name":"Mid 70B","context_length":131072,
               "pricing":{"prompt":"0","completion":"0"},"created":2,
               "architecture":{"output_modalities":["text"]}}
            ]}
        """.trimIndent()

        val models = OpenRouterFreeModelPolicy.parse(body)

        assertEquals(
            listOf("vendor/long-context:free", "vendor/mid-context:free", "vendor/small-context:free"),
            models.map { it.id }
        )
        assertEquals(200000, models[0].contextLength)
    }

    @Test
    fun paidAndNonTextModelsAreLeftOut() {
        val body = """
            {"data":[
              {"id":"vendor/paid-405b","name":"Paid 405B",
               "pricing":{"prompt":"0.001","completion":"0.002"}},
              {"id":"vendor/image-only:free","name":"Image 8B",
               "pricing":{"prompt":"0","completion":"0"},
               "architecture":{"output_modalities":["image"]}},
              {"id":"vendor/text:free","name":"Text Free",
               "pricing":{"prompt":"0","completion":"0"},
               "architecture":{"output_modalities":["text"]}}
            ]}
        """.trimIndent()

        assertEquals(listOf("vendor/text:free"), OpenRouterFreeModelPolicy.parse(body).map { it.id })
    }

    @Test
    fun equalContextsTieBreakByCreationThenId() {
        val body = """
            {"data":[
              {"id":"vendor/b:free","name":"B","context_length":1000,
               "pricing":{"prompt":"0","completion":"0"},"created":5},
              {"id":"vendor/a:free","name":"A","context_length":1000,
               "pricing":{"prompt":"0","completion":"0"},"created":5},
              {"id":"vendor/newer:free","name":"Newer","context_length":1000,
               "pricing":{"prompt":"0","completion":"0"},"created":9}
            ]}
        """.trimIndent()

        assertEquals(
            listOf("vendor/newer:free", "vendor/a:free", "vendor/b:free"),
            OpenRouterFreeModelPolicy.parse(body).map { it.id }
        )
    }
}
