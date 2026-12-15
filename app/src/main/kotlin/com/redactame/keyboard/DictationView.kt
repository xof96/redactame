package com.redactame.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The "listening" panel shown while dictating. It displays the live transcript and a cancel
 * button. It only shows what the service feeds it: when the final text arrives, the service
 * moves on to the rewrite.
 */
class DictationView(context: Context, private val theme: KeyboardTheme) : LinearLayout(context) {

    var onCancel: () -> Unit = {}

    private val partial: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.background)
        setPadding(dp(14), dp(12), dp(14), dp(10))

        addView(
            TextView(context).apply {
                text = "Escuchando… habla en español"
                setTextColor(theme.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, android.graphics.Typeface.BOLD)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) },
        )

        partial = TextView(context).apply {
            setTextColor(theme.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(0f, 1.1f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        addView(
            ScrollView(context).apply {
                background = roundedRect(theme.card, dpf(14f))
                addView(partial)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f),
        )

        addView(
            TextView(context).apply {
                text = "Cancelar"
                gravity = Gravity.CENTER
                setTextColor(theme.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(null, android.graphics.Typeface.BOLD)
                minHeight = dp(46)
                background = rippleRect(theme.functionKey, theme.pressed, dpf(23f))
                setOnClickListener { onCancel() }
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) },
        )
    }

    fun reset() {
        partial.text = ""
    }

    fun setPartial(text: String) {
        partial.text = text
    }
}
