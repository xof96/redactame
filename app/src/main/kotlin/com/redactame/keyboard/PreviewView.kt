package com.redactame.keyboard

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/**
 * The panel that takes the place of the keys while a rewrite is happening. It has three states:
 * working, the proposed text (insert it or discard it), and an error. Nothing is written to the
 * field until the user taps Insertar, and Redactame never sends anything by itself.
 */
class PreviewView(context: Context, private val theme: KeyboardTheme) : LinearLayout(context) {

    var onInsert: () -> Unit = {}
    var onCancel: () -> Unit = {}

    private val title: TextView
    private val progress: ProgressBar
    private val body: TextView
    private val card: ScrollView
    private val insertButton: TextView
    private val cancelButton: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.background)
        setPadding(dp(14), dp(12), dp(14), dp(10))

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        title = TextView(context).apply {
            setTextColor(theme.hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        progress = ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(theme.accent)
            layoutParams = LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        }
        header.addView(progress)
        header.addView(title)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        body = TextView(context).apply {
            setTextColor(theme.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(0f, 1.1f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        card = ScrollView(context).apply {
            background = roundedRect(theme.card, dpf(14f))
            addView(body)
        }
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val buttons = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        cancelButton = button(theme.functionKey, theme.text) { onCancel() }
        insertButton = button(theme.accent, theme.onAccent) { onInsert() }.apply { text = "Insertar" }
        buttons.addView(cancelButton)
        buttons.addView(insertButton)
        addView(buttons)
    }

    fun showBusy() {
        title.text = "Redactando…"
        progress.visibility = View.VISIBLE
        body.text = "Esto tarda unos segundos la primera vez, mientras el modelo se carga en el teléfono."
        body.setTextColor(theme.hint)
        insertButton.visibility = View.GONE
        cancelButton.text = "Cancelar"
    }

    fun showResult(text: String) {
        title.text = "Texto redactado"
        progress.visibility = View.GONE
        body.text = text
        body.setTextColor(theme.text)
        insertButton.visibility = View.VISIBLE
        cancelButton.text = "Descartar"
    }

    fun showError(message: String) {
        title.text = "No se pudo redactar"
        progress.visibility = View.GONE
        body.text = message
        body.setTextColor(theme.text)
        insertButton.visibility = View.GONE
        cancelButton.text = "Cerrar"
    }

    private fun button(background: Int, textColor: Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(null, android.graphics.Typeface.BOLD)
            minHeight = dp(46)
            this.background = rippleRect(background, theme.pressed, dpf(23f))
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            setOnClickListener { onClick() }
        }
}
