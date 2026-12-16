package com.redactame.setup

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.redactame.keyboard.EmojiData
import com.redactame.keyboard.EnterKind
import com.redactame.keyboard.FieldKind
import com.redactame.keyboard.KeyboardPage
import com.redactame.keyboard.KeyboardTheme
import com.redactame.keyboard.RedactameInputView
import java.io.File

/**
 * A plain setup screen for the developer builds: it links to the keyboard settings, opens the
 * keyboard picker, shows whether the on-device model is installed, and offers a text field to try
 * the keyboard in. The real settings UI (default language, style) comes later.
 */
class SetupActivity : Activity() {

    private lateinit var modelStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, p)
        }

        root.addView(TextView(this).apply {
            text = "Redactame"
            textSize = 24f
        })

        root.addView(TextView(this).apply {
            text = buildString {
                appendLine("1. Activa Redactame en los ajustes de teclado.")
                appendLine("2. Toca un campo de texto y elige el teclado Redactame.")
                append("3. Escribe, y usa Redactar para pulir el texto con el modelo del teléfono.")
            }
            setPadding(0, dp(12), 0, dp(12))
        })

        modelStatus = TextView(this).apply { setPadding(0, 0, 0, dp(12)) }
        root.addView(modelStatus)

        root.addView(Button(this).apply {
            text = "Abrir ajustes de teclado"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })

        root.addView(Button(this).apply {
            text = "Cambiar de teclado"
            setOnClickListener {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        })

        root.addView(EditText(this).apply {
            hint = "Toca aquí y escribe con Redactame"
            minLines = 4
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        })

        val screen = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        screen.addView(ScrollView(this).apply { addView(root) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        // Development aid: draws the keyboard inside this screen, for screenshots over adb
        // (the system does not let adb switch the active keyboard).
        if (intent.getBooleanExtra("embed_keyboard", false)) {
            val view = RedactameInputView(this, KeyboardTheme.from(this))
            when (intent.getStringExtra("page")) {
                "symbols" -> view.keys.configure(KeyboardPage.SYMBOLS, FieldKind.TEXT, EnterKind.NEWLINE)
                "more" -> view.keys.configure(KeyboardPage.MORE_SYMBOLS, FieldKind.TEXT, EnterKind.NEWLINE)
                "emoji" -> EmojiData.load(this) { view.showEmoji() }
                "search" -> EmojiData.load(this) {
                    view.showEmojiSearch()
                    view.search.update("coraz", EmojiData.search("coraz"))
                }
            }
            screen.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setContentView(screen)
    }

    override fun onResume() {
        super.onResume()
        val model = File(filesDir, MODEL_FILE)
        modelStatus.text = if (model.isFile) {
            "Modelo instalado: ${model.length() / (1024 * 1024)} MB"
        } else {
            "Falta el modelo $MODEL_FILE en la carpeta privada de la app."
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val MODEL_FILE = "v4-q4.gguf"
    }
}
