package com.jerreader.android.lexical

import com.jerreader.android.reader.AndroidWordBoundaryTokenizer
import com.jerreader.shared.domain.LanguageCode
import com.jerreader.shared.idiom.IdiomLookupRequest
import com.jerreader.shared.idiom.IdiomLookupResult
import com.jerreader.shared.idiom.IdiomLookupService
import com.jerreader.shared.lexical.WordBoundaryTokenizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Idiom lookup over the personal pack: tokenize the sentence, use the focused
 * word (and the sentence's other words) to fetch a small candidate set from
 * the inverted index, then match patterns and keep only idioms related to the
 * tapped word.
 */
class SqliteIdiomLookupService(
    private val store: IdiomPackStore,
    private val tokenizer: WordBoundaryTokenizer = AndroidWordBoundaryTokenizer()
) : IdiomLookupService {

    override suspend fun find(request: IdiomLookupRequest): IdiomLookupResult = withContext(Dispatchers.IO) {
        if (request.language != LanguageCode.ENGLISH || request.sentence.isBlank()) {
            return@withContext IdiomLookupResult(emptyList(), 0)
        }
        val tokens = tokenizer.tokenize(request.sentence, LanguageCode.ENGLISH).map { token ->
            val lower = token.text.lowercase(Locale.ROOT).replace('’', '\'')
            val forms = buildSet {
                add(lower)
                EnglishLemma.candidates(lower).forEach { candidate -> add(candidate.first) }
            }
            IdiomToken(token.text, forms, token.start, token.endExclusive)
        }
        if (tokens.isEmpty()) return@withContext IdiomLookupResult(emptyList(), 0)

        var focusIndex = tokens.indexOfFirst { token ->
            token.start < request.focusEnd && token.end > request.focusStart
        }
        if (focusIndex < 0) {
            var bestDistance = Int.MAX_VALUE
            var bestIndex = -1
            tokens.forEachIndexed { index, token ->
                val distance = minOf(
                    kotlin.math.abs(token.start - request.focusStart),
                    kotlin.math.abs(token.end - request.focusStart)
                )
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestIndex = index
                }
            }
            if (bestDistance <= 2) focusIndex = bestIndex
        }
        if (focusIndex < 0) return@withContext IdiomLookupResult(emptyList(), 0)

        val focusForms = tokens[focusIndex].forms
        val terms = LinkedHashSet<String>()
        terms.addAll(focusForms)
        tokens.forEach { terms.addAll(it.forms) }
        val entries = store.entries(store.candidates(terms))
        if (entries.isEmpty()) return@withContext IdiomLookupResult(emptyList(), 0)

        val matches = IdiomMatcher.find(entries, tokens, focusIndex)
        if (matches.isEmpty()) return@withContext IdiomLookupResult(emptyList(), 0)
        IdiomLookupResult(
            matches = matches.take(if (matches.size > 2) 1 else 2),
            total = matches.size
        )
    }
}
