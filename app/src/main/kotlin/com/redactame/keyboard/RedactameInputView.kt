package com.redactame.keyboard

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Root of the keyboard window. It stacks the toolbar and the keys, and swaps in the other pages
 * (emoji, emoji search, rewrite preview, dictation). It only holds presentation state: the
 * engines, the text field and the permissions stay in the service.
 *
 * It also reserves bottom space for the system navigation area, so the buttons the system draws
 * there (keyboard switcher, hide keyboard) don't overlap the bottom row of keys.
 */
class RedactameInputView(context: Context, val theme: KeyboardTheme) : FrameLayout(context) {

    val toolbar = ToolbarView(context, theme)
    val keys = KeysView(context, theme)
    val emoji = EmojiPanelView(context, theme)
    val search = EmojiSearchView(context, theme)
    val preview = PreviewView(context, theme)
    val dictation = DictationView(context, theme)

    private val body = FrameLayout(context)
    private val headroom = dp(KeysView.HEADROOM_DP)
    private val searchHeight = dp(92)

    init {
        // Same color as the panels, so the reserved bottom area blends in with the keyboard.
        setBackgroundColor(theme.background)

        body.addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, headroom))
        body.addView(emoji, LayoutParams(LayoutParams.MATCH_PARENT, keys.totalHeightPx - headroom).apply { topMargin = headroom })
        body.addView(search, LayoutParams(LayoutParams.MATCH_PARENT, searchHeight))
        // The keys draw on top of the toolbar: the top strip of this view is transparent.
        body.addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, keys.totalHeightPx))
        body.addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(dictation, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, keys.totalHeightPx))
        showKeys()

        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            // Gboard leaves about 61 dp between the last row and the screen edge. Without enough
            // room the keyboard-switcher button the system draws there touches the Enter key.
            view.updatePadding(bottom = maxOf(navBottom + dp(10), dp(MIN_BOTTOM_DP)))
            insets
        }
    }

    fun showKeys() = show(toolbar = true, keys = true)

    fun showEmoji() {
        emoji.refresh()
        show(toolbar = true, emoji = true)
    }

    /** The search strip replaces the toolbar, and the keys move down to make room for it. */
    fun showEmojiSearch() {
        search.update("", emptyList())
        show(search = true, keys = true)
    }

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

    private fun show(
        toolbar: Boolean = false,
        keys: Boolean = false,
        emoji: Boolean = false,
        search: Boolean = false,
        preview: Boolean = false,
        dictation: Boolean = false,
    ) {
        this.toolbar.visibility = visible(toolbar)
        this.keys.visibility = visible(keys)
        this.emoji.visibility = visible(emoji)
        this.search.visibility = visible(search)
        this.preview.visibility = visible(preview)
        this.dictation.visibility = visible(dictation)

        // With the search strip (twice as tall as the toolbar) the keys sit lower and the window grows.
        val keysTop = if (search) searchHeight - headroom else 0
        (this.keys.layoutParams as LayoutParams).topMargin = keysTop
        (body.layoutParams as LayoutParams).height = this.keys.totalHeightPx + keysTop
        body.requestLayout()
    }

    private companion object {
        const val MIN_BOTTOM_DP = 52
    }

    private fun visible(on: Boolean) = if (on) View.VISIBLE else View.GONE
}
