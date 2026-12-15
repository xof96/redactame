package com.redactame.keyboard

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Root of the keyboard window. It stacks the toolbar and the keys, and swaps in the panels
 * (rewrite preview, dictation) over them. It only holds presentation state: the engines, the text
 * field and the permissions stay in the service.
 *
 * It also reserves bottom space for the system navigation area, so the buttons the system draws
 * there (keyboard switcher, hide keyboard) don't overlap the bottom row of keys.
 */
class RedactameInputView(context: Context, val theme: KeyboardTheme) : FrameLayout(context) {

    val toolbar = ToolbarView(context, theme)
    val keys = KeysView(context, theme)
    val preview = PreviewView(context, theme)
    val dictation = DictationView(context, theme)

    private val body = FrameLayout(context)

    init {
        // Same color as the panels, so the reserved bottom area blends in with the keyboard.
        setBackgroundColor(theme.background)

        body.addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, dp(KeysView.HEADROOM_DP)))
        // The keys draw on top of the toolbar: the top strip of this view is transparent.
        body.addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, keys.totalHeightPx))
        body.addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(dictation, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, keys.totalHeightPx))
        showKeys()

        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updatePadding(bottom = navBottom + dp(10))
            insets
        }
    }

    fun showKeys() = show(keys = true)

    fun showBusy() {
        preview.showBusy()
        show(preview = true)
    }

    fun showPreview(text: String) {
        preview.showResult(text)
        show(preview = true)
    }

    fun showError(message: String) {
        preview.showError(message)
        show(preview = true)
    }

    fun showDictation() {
        dictation.reset()
        show(dictation = true)
    }

    fun updateDictation(text: String) = dictation.setPartial(text)

    private fun show(keys: Boolean = false, preview: Boolean = false, dictation: Boolean = false) {
        toolbar.visibility = if (keys) View.VISIBLE else View.GONE
        this.keys.visibility = if (keys) View.VISIBLE else View.GONE
        this.preview.visibility = if (preview) View.VISIBLE else View.GONE
        this.dictation.visibility = if (dictation) View.VISIBLE else View.GONE
    }
}
