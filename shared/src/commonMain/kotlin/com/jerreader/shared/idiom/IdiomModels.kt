package com.jerreader.shared.idiom

import com.jerreader.shared.domain.LanguageCode

/** A tapped sentence and the word under the finger; idiomatic matches must relate to it. */
data class IdiomLookupRequest(
    val sentence: String,
    val focusStart: Int,
    val focusEnd: Int,
    val language: LanguageCode = LanguageCode.ENGLISH
)

/** One idiom the sentence contains and that relates to the focused word. */
data class IdiomMatch(
    val entryId: Long,
    val phrase: String,
    val definitions: List<String>,
    val examples: List<String>,
    /** Character range in [IdiomLookupRequest.sentence]. */
    val start: Int,
    val end: Int,
    /** 1: the tap is inside the matched span; 2: the tap is one of the entry's verbs/forms. */
    val tier: Int,
    val score: Int
)

/**
 * [matches] is capped for the card (one when [total] is above two, otherwise
 * at most two); [total] is every related entry the sentence had.
 */
data class IdiomLookupResult(
    val matches: List<IdiomMatch>,
    val total: Int
)

/** The UI depends on this protocol, not on the pack's SQLite or JSON. */
interface IdiomLookupService {
    suspend fun find(request: IdiomLookupRequest): IdiomLookupResult
}
