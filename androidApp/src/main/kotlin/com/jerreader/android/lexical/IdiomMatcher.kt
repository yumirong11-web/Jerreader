package com.jerreader.android.lexical

import com.jerreader.shared.idiom.IdiomMatch

/** One dictionary entry as the matcher needs it (parsed from the pack payload). */
data class IdiomEntry(
    val id: Long,
    val phrase: String,
    val definitions: List<String>,
    val examples: List<String>,
    val patterns: List<List<String>>,
    val forms: Map<String, List<String>>,
    val verbs: List<String>
)

/** One sentence token; [forms] contains the surface and every lemma candidate. */
internal data class IdiomToken(
    val surface: String,
    val forms: Set<String>,
    val start: Int,
    val end: Int
)

/**
 * Pattern matcher over precomputed dictionary patterns.
 *
 * The dictionary stores every concrete surface pattern (optional words are
 * expanded by the pack builder), e.g. `give the cold shoulder` and
 * `cold shoulder`. A pattern matches when its words appear in order with at
 * most [MAX_GAP] other sentence words between two adjacent pattern words;
 * this is how variable slots (`give someone a hand`) and the words a reader
 * may insert are skipped.
 *
 * A match relates to the tapped word when:
 *  1. the tap is inside the matched range (this includes variable slots the
 *     pattern skipped), or
 *  2. the tapped word is one of the entry's forms or verbs (`gave` for
 *     `give the cold shoulder`).
 */
internal object IdiomMatcher {
    private const val MAX_GAP = 3

    fun find(entries: List<IdiomEntry>, tokens: List<IdiomToken>, focusIndex: Int): List<IdiomMatch> {
        if (tokens.isEmpty() || focusIndex !in tokens.indices) return emptyList()
        val focusForms = tokens[focusIndex].forms
        val matches = ArrayList<IdiomMatch>()
        for (entry in entries) {
            val entryForms = entryForms(entry)
            var best: Hit? = null
            for (pattern in entry.patterns) {
                for (hit in hits(entry, pattern, tokens)) {
                    val tier = when {
                        focusIndex in hit.first..hit.last -> 1
                        focusForms.any { it in entryForms } -> 2
                        else -> continue
                    }
                    val candidate = hit.copy(tier = tier)
                    if (best == null || candidate.betterThan(best)) best = candidate
                }
            }
            val hit = best ?: continue
            matches += IdiomMatch(
                entryId = entry.id,
                phrase = entry.phrase,
                definitions = entry.definitions,
                examples = entry.examples,
                start = tokens[hit.first].start,
                end = tokens[hit.last].end,
                tier = hit.tier,
                score = hit.score
            )
        }
        return matches.sortedWith(
            compareBy<IdiomMatch> { it.tier }
                .thenByDescending { it.score }
                .thenBy { it.start }
        )
    }

    private data class Hit(
        val first: Int,
        val last: Int,
        val score: Int,
        val gaps: Int,
        val tier: Int = 0
    ) {
        fun betterThan(other: Hit): Boolean = when {
            tier != other.tier -> tier < other.tier
            score != other.score -> score > other.score
            else -> gaps < other.gaps
        }
    }

    private fun hits(entry: IdiomEntry, pattern: List<String>, tokens: List<IdiomToken>): List<Hit> {
        if (pattern.isEmpty()) return emptyList()
        val firstWord = pattern.first()
        val result = ArrayList<Hit>()
        for (start in tokens.indices) {
            if (!tokens[start].matches(firstWord, entry)) continue
            var cursor = start + 1
            var last = start
            var gaps = 0
            var ok = true
            for (word in pattern.drop(1)) {
                var found = -1
                val limit = minOf(tokens.lastIndex, cursor + MAX_GAP)
                for (index in cursor..limit) {
                    if (tokens[index].matches(word, entry)) {
                        found = index
                        break
                    }
                }
                if (found < 0) {
                    ok = false
                    break
                }
                gaps += found - (cursor - 1) - 1
                cursor = found + 1
                last = found
            }
            if (ok) result += Hit(start, last, pattern.size, gaps)
        }
        return result
    }

    private fun IdiomToken.matches(word: String, entry: IdiomEntry): Boolean {
        val expected = entry.forms[word] ?: listOf(word)
        return expected.any { it in forms }
    }

    private fun entryForms(entry: IdiomEntry): Set<String> = buildSet {
        for ((word, forms) in entry.forms) {
            add(word)
            addAll(forms)
        }
        for (verb in entry.verbs) {
            add(verb)
            addAll(entry.forms[verb].orEmpty())
        }
    }
}
