package com.redactame.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.redactame.R

/**
 * The strip above the keys while searching for an emoji: the text typed so far and, under it, the
 * matches in a row. The letters are typed on the regular keys below, and they end up here instead
 * of in the text field.
 */
class EmojiSearchView(context: Context, private val theme: KeyboardTheme) : LinearLayout(context) {

    var onBack: () -> Unit = {}
    var onPick: (String) -> Unit = {}

    private val query: TextView
    private val results = LinearLayout(context)

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.background)

        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(10), dp(3))
        }
        top.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(theme.icon)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rippleRect(0, theme.pressed, dpf(20f))
            contentDescription = "Volver a los emojis"
            setOnClickListener { onBack() }
        }, LayoutParams(dp(40), dp(38)))
        query = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedRect(theme.card, dpf(19f))
            maxLines = 1
        }
        top.addView(query, LayoutParams(0, dp(38), 1f).apply { marginStart = dp(6) })
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, dp(46)))

        addView(
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(results)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, dp(46)),
        )
        update("", emptyList())
    }

    fun update(text: String, found: List<Emoji>) {
        if (text.isEmpty()) {
            query.text = "Buscar emoji"
            query.setTextColor(theme.hint)
        } else {
            query.text = text
            query.setTextColor(theme.text)
        }
        results.removeAllViews()
        if (text.isNotEmpty() && found.isEmpty()) {
            results.addView(hintText("Sin resultados"))
        } else if (text.isEmpty()) {
            results.addView(hintText("Escribe en el teclado, por ejemplo \"corazón\" o \"pizza\""))
        }
        found.forEach { emoji ->
            results.addView(
                TextView(context).apply {
                    val shown = EmojiData.preferred(context, emoji)
                    this.text = shown
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    layoutParams = LayoutParams(dp(46), dp(46))
                    setOnClickListener { onPick(shown) }
                },
            )
        }
    }

    private fun hintText(message: String): View =
        TextView(context).apply {
            text = message
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(theme.hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(46))
        }
}
