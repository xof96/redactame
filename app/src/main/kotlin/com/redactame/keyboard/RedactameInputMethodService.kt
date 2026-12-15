package com.redactame.keyboard

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.widget.Toast
import java.io.File
import com.redactame.domain.application.RewriteText
import com.redactame.domain.engine.SpeechRecognitionEngine
import com.redactame.domain.model.Language
import com.redactame.domain.model.RewriteError
import com.redactame.domain.model.RewriteResult
import com.redactame.domain.model.RewriteStyle
import com.redactame.domain.model.SpeechEvent
import com.redactame.llm.LlamaCppRewriteEngine
import com.redactame.permission.MicrophonePermission
import com.redactame.permission.RequestMicrophonePermissionActivity
import com.redactame.speech.AndroidSpeechRecognitionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Redactame's keyboard. Owns the [InputConnection], the rewrite/speech engines, and coroutines;
 * the views are purely presentational. Milestone 7 wires dictation: tap the mic, review a live
 * transcript, and on the final result it is rewritten and previewed. Nothing is ever sent.
 */
class RedactameInputMethodService : InputMethodService() {

    // Wired directly for now; moves behind a composition root / DI seam as wiring grows.
    private val engine by lazy { LlamaCppRewriteEngine(File(filesDir, MODEL_FILE)) }
    private val rewriteText by lazy { RewriteText(engine) }
    private val speechEngine: SpeechRecognitionEngine by lazy { AndroidSpeechRecognitionEngine(this) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var inputView: RedactameInputView
    private var pendingRewrite: String? = null
    private var recognitionJob: Job? = null
    private var rewriteJob: Job? = null

    override fun onCreateInputView(): View {
        inputView = RedactameInputView(this).apply {
            keyboard.onAction = ::handleKeyAction
            keyboard.onRewrite = ::handleRewriteRequested
            keyboard.onDictate = ::handleDictateRequested
            preview.onInsert = ::insertPendingRewrite
            preview.onCancel = ::dismissPreview
            dictation.onCancel = ::cancelDictation
        }
        return inputView
    }

    override fun onDestroy() {
        scope.cancel()
        engine.release()
        super.onDestroy()
    }

    // --- Typing ------------------------------------------------------------------------

    private fun handleKeyAction(action: KeyAction) {
        val ic = currentInputConnection ?: return
        when (action) {
            is KeyAction.Text -> ic.commitText(action.value, 1)
            KeyAction.Backspace -> ic.deleteSurroundingText(1, 0)
            KeyAction.Enter -> {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        }
    }

    // --- Rewrite from typed text -------------------------------------------------------

    private fun handleRewriteRequested(target: Language) {
        val ic = currentInputConnection ?: return
        val text = currentText(ic)
        if (text.isBlank()) return
        rewriteJob?.cancel()
        rewriteJob = scope.launch { rewriteAndPreview(text, target) }
    }

    // --- Dictation ---------------------------------------------------------------------

    private fun handleDictateRequested(target: Language) {
        if (!MicrophonePermission.isGranted(this)) {
            requestMicrophonePermission()
            return
        }
        startDictation(target)
    }

    private fun startDictation(target: Language) {
        recognitionJob?.cancel()
        inputView.showDictation()
        recognitionJob = scope.launch {
            speechEngine.recognize(SPEECH_LANGUAGE).collect { event ->
                when (event) {
                    is SpeechEvent.PartialTranscript -> inputView.updateDictation(event.text)
                    is SpeechEvent.FinalTranscript -> {
                        rewriteJob?.cancel()
                        rewriteJob = scope.launch { rewriteAndPreview(event.text, target) }
                    }
                    is SpeechEvent.Failed -> {
                        toast("Couldn't hear you (${event.error.name}).")
                        inputView.showKeyboard()
                    }
                }
            }
        }
    }

    private fun cancelDictation() {
        recognitionJob?.cancel()
        recognitionJob = null
        inputView.showKeyboard()
    }

    private fun requestMicrophonePermission() {
        startActivity(
            Intent(this, RequestMicrophonePermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        toast("Allow the microphone, then tap the mic again.")
    }

    // --- Shared rewrite -> preview -----------------------------------------------------

    private suspend fun rewriteAndPreview(text: String, target: Language) {
        toast("Redactando…")
        when (val result = rewriteText(text, target, RewriteStyle.PROFESSIONAL)) {
            is RewriteResult.Success -> {
                pendingRewrite = result.text
                inputView.showPreview(result.text)
            }
            is RewriteResult.Failure -> {
                toast(errorMessage(result.error))
                inputView.showKeyboard()
            }
        }
    }

    private fun insertPendingRewrite() {
        val text = pendingRewrite
        val ic = currentInputConnection
        if (text != null && ic != null) {
            replaceAll(ic, text)
        }
        pendingRewrite = null
        inputView.showKeyboard()
    }

    private fun errorMessage(error: RewriteError): String = when (error) {
        RewriteError.EMPTY_INPUT -> "No hay texto para redactar."
        RewriteError.INPUT_TOO_LONG -> "El texto es demasiado largo. Redacta por partes."
        RewriteError.ENGINE_UNAVAILABLE -> "No se pudo cargar el modelo."
        RewriteError.TIMEOUT -> "Tardó demasiado. Inténtalo de nuevo."
        RewriteError.UNKNOWN -> "No pude redactarlo. Inténtalo de nuevo."
    }

    private fun dismissPreview() {
        rewriteJob?.cancel()
        pendingRewrite = null
        inputView.showKeyboard()
    }

    // --- InputConnection helpers -------------------------------------------------------

    private fun currentText(ic: InputConnection): String {
        ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.let { return it.toString() }
        val before = ic.getTextBeforeCursor(MAX_TEXT, 0) ?: ""
        val after = ic.getTextAfterCursor(MAX_TEXT, 0) ?: ""
        return "$before$after"
    }

    private fun replaceAll(ic: InputConnection, newText: String) {
        ic.beginBatchEdit()
        val before = ic.getTextBeforeCursor(MAX_TEXT, 0)?.length ?: 0
        val after = ic.getTextAfterCursor(MAX_TEXT, 0)?.length ?: 0
        ic.deleteSurroundingText(before, after)
        ic.commitText(newText, 1)
        ic.endBatchEdit()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val MAX_TEXT = 100_000
        const val MODEL_FILE = "v4-q4.gguf"

        // TODO: make the spoken language configurable; assume Spanish for now.
        val SPEECH_LANGUAGE = Language.SPANISH
    }
}
