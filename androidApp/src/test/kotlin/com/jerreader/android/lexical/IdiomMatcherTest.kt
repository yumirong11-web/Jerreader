package com.jerreader.android.lexical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdiomMatcherTest {

    @Test
    fun coldShoulderMatchesTheTappedVerbConstantsAndVariable() {
        val entry = entry(
            id = 1,
            phrase = "*the cold shoulder",
            patterns = listOf(
                listOf("cold", "shoulder"),
                listOf("give", "cold", "shoulder"),
                listOf("give", "the", "cold", "shoulder")
            ),
            forms = mapOf(
                "give" to listOf("give", "gave", "given", "gives"),
                "cold" to listOf("cold"),
                "shoulder" to listOf("shoulder", "shoulders")
            ),
            verbs = listOf("give")
        )
        val tokens = tokens("She gave me the cold shoulder at the party.")

        for (word in listOf("gave", "me", "cold", "shoulder")) {
            val match = IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord(word))
            assertEquals("tapping $word", 1, match.size)
            assertEquals(entry.id, match.single().entryId)
            assertEquals("$word tier", 1, match.single().tier)
        }

        assertTrue(IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("party")).isEmpty())
    }

    @Test
    fun verbOutsideTheShortPatternStillRelates() {
        val entry = entry(
            id = 2,
            phrase = "cold shoulder",
            patterns = listOf(listOf("cold", "shoulder")),
            forms = mapOf(
                "give" to listOf("give", "gave", "given"),
                "cold" to listOf("cold"),
                "shoulder" to listOf("shoulder")
            ),
            verbs = listOf("give")
        )
        val tokens = tokens("She gave me the cold shoulder.")
        val match = IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("gave"))
        assertEquals(1, match.size)
        assertEquals(2, match.single().tier)
    }

    @Test
    fun breakTheIceMatchesInflectedVerbAndRejectsUnrelatedWord() {
        val entry = entry(
            id = 3,
            phrase = "break the ice",
            patterns = listOf(listOf("break", "the", "ice")),
            forms = mapOf(
                "break" to listOf("break", "broke", "broken", "breaks"),
                "the" to listOf("the"),
                "ice" to listOf("ice", "ices")
            )
        )
        val tokens = tokens("He broke the ice with a joke.")

        assertEquals(1, IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("broke")).size)
        assertEquals(1, IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("ice")).size)
        assertTrue(IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("joke")).isEmpty())
    }

    @Test
    fun variableInsideThePatternGapCountsAsTheSameSpan() {
        val entry = entry(
            id = 4,
            phrase = "pull someone's leg",
            patterns = listOf(listOf("pull", "leg")),
            forms = mapOf("pull" to listOf("pull", "pulled"), "leg" to listOf("leg"))
        )
        val tokens = tokens("She pulled my leg.")
        val match = IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("my"))
        assertEquals(1, match.size)
        assertEquals(1, match.single().tier)
        val span = tokens.subList(
            tokens.indexOfWord("pulled"),
            tokens.indexOfWord("leg") + 1
        )
        assertEquals(span.first().start, match.single().start)
        assertEquals(span.last().end, match.single().end)
    }

    @Test
    fun patternsDoNotMatchAcrossLongerGaps() {
        val entry = entry(
            id = 5,
            phrase = "break the ice",
            patterns = listOf(listOf("break", "ice")),
            forms = mapOf("break" to listOf("break", "broke"), "ice" to listOf("ice"))
        )
        val tokens = tokens("He broke one two three four the ice.")
        assertTrue(IdiomMatcher.find(listOf(entry), tokens, tokens.indexOfWord("broke")).isEmpty())
    }

    private fun entry(
        id: Long,
        phrase: String,
        patterns: List<List<String>>,
        forms: Map<String, List<String>>,
        verbs: List<String> = emptyList()
    ) = IdiomEntry(
        id = id,
        phrase = phrase,
        definitions = listOf("definition"),
        examples = emptyList(),
        patterns = patterns,
        forms = forms,
        verbs = verbs
    )

    private fun tokens(text: String): List<IdiomToken> {
        var cursor = 0
        return text.split(Regex("\\s+")).mapNotNull { raw ->
            val start = text.indexOf(raw, cursor)
            if (start < 0) return@mapNotNull null
            cursor = start + raw.length
            val clean = raw.trim { !it.isLetter() && it != '\'' }.lowercase()
            IdiomToken(raw, setOf(clean), start, start + raw.length)
        }
    }

    private fun List<IdiomToken>.indexOfWord(word: String): Int =
        indexOfFirst { it.forms.contains(word) }
}
