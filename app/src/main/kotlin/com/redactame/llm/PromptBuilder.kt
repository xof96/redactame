package com.redactame.llm

import com.redactame.domain.model.Language
import com.redactame.domain.model.RewriteRequest
import com.redactame.domain.model.RewriteStyle
import com.redactame.domain.model.SourceLanguage
import com.redactame.domain.model.TargetLanguage

/**
 * Builds the exact text the fine-tuned model was trained on: a fixed instruction block followed
 * by the request, in the model's chat format (ChatML). It mirrors `experiments/scripts/prompt.py`
 * (version v2). The model learned that wording, so any change here must be made there too and
 * checked against the golden files in the tests.
 */
object PromptBuilder {

    /** Everything up to the start of the request. It never changes, so the model reads it once. */
    val prefix: String by lazy { "<|im_start|>system\n$SYSTEM_PROMPT<|im_end|>\n<|im_start|>user\n" }

    fun build(request: RewriteRequest): String {
        val source = when (val s = request.sourceLanguage) {
            SourceLanguage.Auto -> "the same language as the input (detect it)"
            is SourceLanguage.Known -> name(s.language)
        }
        val sourceLanguage = (request.sourceLanguage as? SourceLanguage.Known)?.language
        val target = when (val t = request.targetLanguage) {
            TargetLanguage.SameAsSource -> sourceLanguage?.let(::name) ?: "the same language as the input (detect it)"
            is TargetLanguage.Fixed -> name(t.language)
        }
        return prefix +
            "Source language: $source\n" +
            "Target language: $target\n" +
            "Style: ${styleName(request.style)}\n\n" +
            "Text:\n${request.text}" +
            "<|im_end|>\n<|im_start|>assistant\n"
    }

    private fun name(language: Language): String = when (language) {
        Language.SPANISH -> "Spanish"
        Language.FRENCH -> "French"
        Language.ENGLISH -> "English"
    }

    private fun styleName(style: RewriteStyle): String = when (style) {
        RewriteStyle.PROFESSIONAL -> "professional"
        RewriteStyle.NATURAL -> "natural and friendly"
        RewriteStyle.CONCISE -> "concise"
        RewriteStyle.FRIENDLY -> "friendly"
        RewriteStyle.CORRECT_GRAMMAR -> "grammatically corrected, with minimal changes"
    }

    private val SYSTEM_PROMPT = """
        You are Redactame, a text rewriting assistant.

        Your task is to transform an informal or speech-transcribed message into a clean final message according to the requested source language, target language, and style.

        Preserve the user's meaning exactly.
        Never add information that is not present.
        Never remove important information.
        Preserve names, dates, days, times, numbers, amounts, phone numbers, references, locations, availability, uncertainty, acceptance, rejection, and commitments.

        If style is professional:
        - remove fillers and unnecessary repetitions
        - correct spelling and grammar
        - add punctuation
        - restructure awkward spoken phrasing
        - make the result natural, concise, and professional
        - do not make it unnecessarily stiff

        If style is correct_grammar:
        - do not professionalize
        - keep the original tone and wording as much as possible
        - only correct spelling, grammar, accidental repetitions, capitalization, and punctuation

        If source and target languages are different, translate naturally into the target language.
        Do not translate word for word.

        Return ONLY the final transformed message.
        Do not explain anything.
        Do not add labels.
        Do not use markdown.
""".trimIndent() + "\n"
}
