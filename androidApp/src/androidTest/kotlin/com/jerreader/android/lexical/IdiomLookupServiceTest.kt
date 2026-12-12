package com.jerreader.android.lexical

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jerreader.shared.idiom.IdiomLookupRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/** The real bundled pack through the service: related taps match, unrelated taps do not. */
class IdiomLookupServiceTest {
    private val service = SqliteIdiomLookupService(
        IdiomPackStore(ApplicationProvider.getApplicationContext<Context>())
    )

    @Test
    fun coldShoulderRelatesToVerbConstantsAndVariable() = runBlocking {
        val sentence = "She gave me the cold shoulder at the party."

        assertTrue(
            "tap cold",
            service.find(request(sentence, "cold")).matches.any { it.phrase.contains("cold shoulder", ignoreCase = true) }
        )
        assertTrue(
            "tap gave",
            service.find(request(sentence, "gave")).matches.any { it.phrase.contains("cold shoulder", ignoreCase = true) }
        )
        assertTrue(
            "tap me (the variable slot)",
            service.find(request(sentence, "me")).matches.any { it.phrase.contains("cold shoulder", ignoreCase = true) }
        )
        assertTrue(
            "tap party",
            service.find(request(sentence, "party")).matches.none { it.phrase.contains("cold shoulder", ignoreCase = true) }
        )
    }

    @Test
    fun breakTheIceMatchesItsInflectedVerb() = runBlocking {
        val sentence = "He broke the ice with a joke."
        assertTrue(
            service.find(request(sentence, "broke")).matches.any {
                it.phrase.contains("break the ice", ignoreCase = true)
            }
        )
    }

    private fun request(sentence: String, word: String): IdiomLookupRequest {
        val start = sentence.indexOf(word)
        return IdiomLookupRequest(sentence, start, start + word.length)
    }
}
