package com.redactame.llm

import com.redactame.domain.model.Language
import com.redactame.domain.model.RewriteRequest
import com.redactame.domain.model.RewriteStyle
import com.redactame.domain.model.SourceLanguage
import com.redactame.domain.model.TargetLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The golden files were produced by `experiments/scripts/prompt.py` (build_messages in ChatML).
 * The model was trained on that exact text, so any difference is a bug.
 */
class PromptBuilderTest {

    private fun golden(name: String): String =
        javaClass.getResourceAsStream("/prompts/$name")!!.readBytes().toString(Charsets.UTF_8)

    @Test
    fun `matches the Python prompt for a French to Spanish professional request`() {
        val request = RewriteRequest(
            text = "coucou Loïc, je te confirme le dossier pour vendredi",
            sourceLanguage = SourceLanguage.Known(Language.FRENCH),
            targetLanguage = TargetLanguage.Fixed(Language.SPANISH),
            style = RewriteStyle.PROFESSIONAL,
        )
        assertEquals(golden("golden_fr_es_professional.txt"), PromptBuilder.build(request))
    }

    @Test
    fun `matches the Python prompt for auto-detected input with emoji and a line break`() {
        val request = RewriteRequest(
            text = "hola, mañana te confirmo la reunión 😀\ncon dos líneas",
            targetLanguage = TargetLanguage.Fixed(Language.ENGLISH),
            style = RewriteStyle.CORRECT_GRAMMAR,
        )
        assertEquals(golden("golden_auto_en_grammar.txt"), PromptBuilder.build(request))
    }

    @Test
    fun `every request starts with the same prefix so the model can reuse it`() {
        val a = PromptBuilder.build(
            RewriteRequest("uno", targetLanguage = TargetLanguage.Fixed(Language.FRENCH), style = RewriteStyle.PROFESSIONAL),
        )
        val b = PromptBuilder.build(
            RewriteRequest("dos", targetLanguage = TargetLanguage.Fixed(Language.ENGLISH), style = RewriteStyle.CONCISE),
        )
        assertTrue(a.startsWith(PromptBuilder.prefix))
        assertTrue(b.startsWith(PromptBuilder.prefix))
    }
}
