package com.redactame.domain.model

/**
 * The outcome of a rewrite. Modeled as an explicit success/failure sum type so that
 * engines surface problems as values rather than throwing — no silent exception
 * swallowing, and callers must handle the failure case.
 */
sealed interface RewriteResult {

    data class Success(
        val text: String,
        /** The language the engine believes the input was, if it detected one. */
        val detectedSourceLanguage: Language? = null,
    ) : RewriteResult

    data class Failure(val error: RewriteError) : RewriteResult
}

enum class RewriteError {
    EMPTY_INPUT,

    /** The text does not fit in what the engine can read in one go. */
    INPUT_TOO_LONG,
    ENGINE_UNAVAILABLE,
    TIMEOUT,
    UNKNOWN,
}
