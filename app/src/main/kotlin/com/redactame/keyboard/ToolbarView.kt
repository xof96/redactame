package com.redactame.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.redactame.R
import com.redactame.domain.model.Language

/**
 * The strip above the keys where Redactame's own actions live: dictate with the microphone, choose
 * the language the text will come out in, and rewrite what is in the field.
 */
class ToolbarView(context: Context, private val theme: KeyboardTheme) : LinearLayout(context) {

    var onDictate: () -> Unit = {}
    var onRewrite: () -> Unit = {}
    var onTargetChanged: (Language) -> Unit = {}

    private val chips = mutableListOf<Pair<TextView, Language>>()
    private val actions = mutableListOf<View>()
    private var target = Language.SPANISH

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(theme.background)
        setPadding(dp(8), 0, dp(10), 0)

        addView(iconButton(R.drawable.ic_mic) { onDictate() }.also { actions.add(it) })
        addView(TextView(context).apply {
            text = "→"
            setTextColor(theme.hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(6), 0, dp(6), 0)
        })
        addView(
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                background = roundedRect(theme.functionKey, dpf(16f))
                setPadding(dp(3), dp(3), dp(3), dp(3))
                Language.entries.forEach { addView(chip(it)) }
            },
        )
        addView(View(context), LayoutParams(0, 1, 1f))
        addView(rewriteButton().also { actions.add(it) })
        refreshChips()
    }

    fun setTarget(language: Language) {
        target = language
        refreshChips()
    }

    /** Dictation and rewriting are turned off in password fields. */
    fun setActionsEnabled(enabled: Boolean) {
        actions.forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.35f
        }
    }

    private fun iconButton(res: Int, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            setColorFilter(theme.icon)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = rippleRect(0, theme.pressed, dpf(20f))
            layoutParams = LayoutParams(dp(40), dp(40))
            contentDescription = "Dictar"
            setOnClickListener { onClick() }
        }

    private fun chip(language: Language): TextView =
        TextView(context).apply {
            text = language.code.uppercase()
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(11), dp(5), dp(11), dp(5))
            setOnClickListener {
                target = language
                refreshChips()
                onTargetChanged(language)
            }
            chips.add(this to language)
        }

    private fun refreshChips() {
        chips.forEach { (chip, language) ->
            val selected = language == target
            chip.setTextColor(if (selected) theme.onAccent else theme.icon)
            chip.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            chip.background = if (selected) roundedRect(theme.accent, dpf(13f)) else null
        }
    }

    private fun rewriteButton(): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(14), 0)
            background = rippleRect(theme.accent, theme.onAccent and 0x55FFFFFF, dpf(18f))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(36))
            contentDescription = "Redactar"
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_sparkle)
                setColorFilter(theme.onAccent)
                layoutParams = LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) }
            })
            addView(TextView(context).apply {
                text = "Redactar"
                setTextColor(theme.onAccent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            setOnClickListener { onRewrite() }
        }
}
