package com.redactame.keyboard

import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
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
import java.io.File

/**
 * Redactame's keyboard. Owns the [InputConnection], the rewrite and speech engines, and the
 * coroutines; the views only draw and report touches. Typing works like any keyboard. The toolbar
 * adds two things: dictate with the microphone, or rewrite what is in the field. Both end in a
 * preview that the user inserts or discards, and nothing is ever sent.
 */
class RedactameInputMethodService : InputMethodService() {

    // Wired directly for now; moves behind a composition root / DI seam as wiring grows.
    private val engine by lazy { LlamaCppRewriteEngine(File(filesDir, MODEL_FILE)) }
    private val rewriteText by lazy { RewriteText(engine) }
    private val speechEngine: SpeechRecognitionEngine by lazy { AndroidSpeechRecognitionEngine(this) }
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var inputView: RedactameInputView
    private var editor: EditorInfo? = null
    private var target = Language.SPANISH
    private var pendingRewrite: String? = null
    private var recognitionJob: Job? = null
    private var rewriteJob: Job? = null
    private var lastSpaceAt = 0L
    private var searchQuery: String? = null

    override fun onCreate() {
        super.onCreate()
        EmojiData.load(this)
    }

    override fun onCreateInputView(): View {
        target = Language.entries.firstOrNull { it.code == prefs.getString(KEY_TARGET, null) } ?: Language.SPANISH
        inputView = RedactameInputView(this, KeyboardTheme.from(this)).apply {
            keys.onAction = ::handleKeyAction
            toolbar.setTarget(target)
            toolbar.onTargetChanged = { language ->
                target = language
                prefs.edit().putString(KEY_TARGET, language.code).apply()
            }
            emoji.onEmoji = ::typeEmoji
            emoji.onBackspace = { currentInputConnection?.let(::deleteBackward) }
            emoji.onBack = { inputView.showKeys() }
            emoji.onSearch = ::startEmojiSearch
            search.onBack = ::stopEmojiSearch
            search.onPick = ::typeEmoji
            toolbar.onRewrite = ::handleRewriteRequested
            toolbar.onDictate = ::handleDictateRequested
            preview.onInsert = ::insertPendingRewrite
            preview.onCancel = ::dismissPreview
            dictation.onCancel = ::cancelDictation
        }
        return inputView
    }

    // Landscape would otherwise take over the whole screen with an extract view.
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Dark mode changed: build the views again with the other colors.
        setInputView(onCreateInputView())
        editor?.let { configureFor(it) }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editor = info
        if (!restarting) resetPanels()
        configureFor(info)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        resetPanels()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        scope.cancel()
        engine.release()
        super.onDestroy()
    }

    private fun resetPanels() {
        searchQuery = null
        recognitionJob?.cancel()
        rewriteJob?.cancel()
        pendingRewrite = null
        inputView.showKeys()
    }

    private fun configureFor(info: EditorInfo) {
        val type = info.inputType
        val inputClass = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val numeric = inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_PHONE ||
            inputClass == InputType.TYPE_CLASS_DATETIME
        val field = if (inputClass == InputType.TYPE_CLASS_TEXT) {
            when (variation) {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                -> FieldKind.EMAIL
                InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URI
                else -> FieldKind.TEXT
            }
        } else {
            FieldKind.TEXT
        }
        inputView.keys.configure(
            page = if (numeric) KeyboardPage.SYMBOLS else KeyboardPage.LETTERS,
            field = field,
            enter = enterKindOf(info),
        )
        inputView.toolbar.setActionsEnabled(!isPassword(info) && inputClass == InputType.TYPE_CLASS_TEXT)
        updateAutoShift()
    }

    private fun isPassword(info: EditorInfo): Boolean {
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun enterActionOf(info: EditorInfo): Int =
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) {
            EditorInfo.IME_ACTION_NONE
        } else {
            info.imeOptions and EditorInfo.IME_MASK_ACTION
        }

    private fun enterKindOf(info: EditorInfo): EnterKind = when (enterActionOf(info)) {
        EditorInfo.IME_ACTION_GO -> EnterKind.GO
        EditorInfo.IME_ACTION_SEARCH -> EnterKind.SEARCH
        EditorInfo.IME_ACTION_SEND -> EnterKind.SEND
        EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS -> EnterKind.NEXT
        EditorInfo.IME_ACTION_DONE -> EnterKind.DONE
        else -> EnterKind.NEWLINE
    }

    // --- Typing ------------------------------------------------------------------------

    private fun handleKeyAction(action: KeyAction) {
        if (searchQuery != null) {
            typeInSearch(action)
            return
        }
        val ic = currentInputConnection ?: return
        if (action !is KeyAction.Space) lastSpaceAt = 0L
        when (action) {
            is KeyAction.Text -> ic.commitText(action.value, 1)
            KeyAction.Backspace -> deleteBackward(ic)
            KeyAction.Space -> typeSpace(ic)
            KeyAction.Enter -> pressEnter(ic)
            is KeyAction.MoveCursor -> {
                val code = if (action.delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
            KeyAction.ShowEmoji -> {
                EmojiData.load(this) { }
                inputView.showEmoji()
            }
            KeyAction.PickKeyboard ->
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        updateAutoShift()
    }

    private fun deleteBackward(ic: InputConnection) {
        if (ic.getSelectedText(0).isNullOrEmpty()) {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            ic.commitText("", 1)
        }
    }

    /** Two spaces in a row after a word turn into a period and a space, as on Gboard. */
    private fun typeSpace(ic: InputConnection) {
        val now = SystemClock.uptimeMillis()
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val afterWord = before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()
        if (afterWord && now - lastSpaceAt < DOUBLE_SPACE_MS) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastSpaceAt = 0L
        } else {
            ic.commitText(" ", 1)
            lastSpaceAt = now
        }
    }

    private fun pressEnter(ic: InputConnection) {
        val action = editor?.let(::enterActionOf) ?: EditorInfo.IME_ACTION_NONE
        if (action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        } else {
            ic.performEditorAction(action)
        }
    }

    // --- Emoji ---------------------------------------------------------------------------

    private fun typeEmoji(emoji: String) {
        currentInputConnection?.commitText(emoji, 1)
        updateAutoShift()
    }

    private fun startEmojiSearch() {
        searchQuery = ""
        inputView.showEmojiSearch()
    }

    private fun stopEmojiSearch() {
        searchQuery = null
        inputView.showEmoji()
        updateAutoShift()
    }

    /** While searching, the keys edit the search text instead of the field. */
    private fun typeInSearch(action: KeyAction) {
        val query = searchQuery ?: return
        val next = when (action) {
            is KeyAction.Text -> query + action.value
            KeyAction.Space -> if (query.isEmpty() || query.endsWith(" ")) query else "$query "
            KeyAction.Backspace -> query.dropLast(1)
            else -> return
        }
        searchQuery = next
        inputView.search.update(next, EmojiData.search(next))
    }

    /** Shift turns on by itself at the start of a sentence, when the field asks for capitals. */
    private fun updateAutoShift() {
        val ic = currentInputConnection ?: return
        val info = editor ?: return
        inputView.keys.setAutoShift(ic.getCursorCapsMode(info.inputType) != 0)
    }

    // --- Rewrite from typed text -------------------------------------------------------

    private fun handleRewriteRequested() {
        val ic = currentInputConnection ?: return
        val text = currentText(ic)
        if (text.isBlank()) {
            toast("Escribe algo antes de redactar.")
            return
        }
        startRewrite(text)
    }

    // --- Dictation ---------------------------------------------------------------------

    private fun handleDictateRequested() {
        if (!MicrophonePermission.isGranted(this)) {
            requestMicrophonePermission()
            return
        }
        startDictation()
    }

    private fun startDictation() {
        recognitionJob?.cancel()
        inputView.showDictation()
        recognitionJob = scope.launch {
            speechEngine.recognize(SPEECH_LANGUAGE).collect { event ->
                when (event) {
                    is SpeechEvent.PartialTranscript -> inputView.updateDictation(event.text)
                    is SpeechEvent.FinalTranscript -> startRewrite(event.text)
                    is SpeechEvent.Failed ->
                        inputView.showError("No te pude escuchar (${event.error.name}). Inténtalo de nuevo.")
                }
            }
        }
    }

    private fun cancelDictation() {
        recognitionJob?.cancel()
        recognitionJob = null
        inputView.showKeys()
    }

    private fun requestMicrophonePermission() {
        startActivity(
            Intent(this, RequestMicrophonePermissionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        toast("Permite el micrófono y vuelve a tocar el icono.")
    }

    // --- Shared rewrite -> preview -----------------------------------------------------

    private fun startRewrite(text: String) {
        rewriteJob?.cancel()
        inputView.showBusy()
        rewriteJob = scope.launch {
            when (val result = rewriteText(text, target, RewriteStyle.PROFESSIONAL)) {
                is RewriteResult.Success -> {
                    pendingRewrite = result.text
                    inputView.showPreview(result.text)
                }
                is RewriteResult.Failure -> inputView.showError(errorMessage(result.error))
            }
        }
    }

    private fun errorMessage(error: RewriteError): String = when (error) {
        RewriteError.EMPTY_INPUT -> "No hay texto para redactar."
        RewriteError.INPUT_TOO_LONG -> "El texto es demasiado largo. Redáctalo por partes."
        RewriteError.ENGINE_UNAVAILABLE -> "No se pudo cargar el modelo. Revisa que el archivo $MODEL_FILE esté instalado."
        RewriteError.TIMEOUT -> "Tardó demasiado. Inténtalo de nuevo."
        RewriteError.UNKNOWN -> "No pude redactarlo. Inténtalo de nuevo."
    }

    private fun insertPendingRewrite() {
        val text = pendingRewrite
        val ic = currentInputConnection
        if (text != null && ic != null) {
            replaceAll(ic, text)
        }
        pendingRewrite = null
        inputView.showKeys()
        updateAutoShift()
    }

    private fun dismissPreview() {
        rewriteJob?.cancel()
        pendingRewrite = null
        inputView.showKeys()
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
        const val PREFS = "redactame"
        const val KEY_TARGET = "target_language"
        const val DOUBLE_SPACE_MS = 450L

        // TODO: make the spoken language configurable; assume Spanish for now.
        val SPEECH_LANGUAGE = Language.SPANISH
    }
}
