package com.redactame.setup

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.util.Log
import android.os.SystemClock
import com.redactame.domain.model.Language
import com.redactame.domain.model.RewriteRequest
import com.redactame.domain.model.RewriteStyle
import com.redactame.domain.model.SourceLanguage
import com.redactame.domain.model.TargetLanguage
import com.redactame.llm.LlamaCppRewriteEngine
import java.io.File

/**
 * A throwaway developer harness for Milestone 1: it links to keyboard settings, opens
 * the input-method picker, and offers a text field to type into. It is built with plain
 * Views on purpose — the real settings UI (default language, style) will be Compose in a
 * later milestone, and there is no reason to pull in the Compose toolchain yet.
 */
class SetupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Thread {
            val engine = LlamaCppRewriteEngine(File(filesDir, "v4-q4.gguf"))
            val cases = listOf(
                RewriteRequest("coucou Loïc, je te confirme le dossier pour vendredi",
                    SourceLanguage.Known(Language.FRENCH), TargetLanguage.Fixed(Language.SPANISH), RewriteStyle.PROFESSIONAL),
                RewriteRequest("oye eh este mañana no puedo ir a la reunión de las 10 porque tengo dentista pero si quieres nos vemos en la tarde como a las 4 o 5",
                    SourceLanguage.Auto, TargetLanguage.Fixed(Language.ENGLISH), RewriteStyle.PROFESSIONAL),
            )
            for (case in cases) {
                val t0 = SystemClock.elapsedRealtime()
                val result = kotlinx.coroutines.runBlocking { engine.rewrite(case) }
                Log.i("Redactame", "result=$result in ${SystemClock.elapsedRealtime() - t0} ms")
            }
            engine.release()
        }.start()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, p)
        }

        root.addView(TextView(this).apply {
            text = "Redactame — Milestone 1"
            textSize = 22f
        })

        root.addView(TextView(this).apply {
            text = buildString {
                appendLine("1. Enable Redactame in keyboard settings.")
                appendLine("2. Tap a text field and switch to the Redactame keyboard.")
                append("3. Try typing below.")
            }
            setPadding(0, dp(12), 0, dp(16))
        })

        root.addView(Button(this).apply {
            text = "Open keyboard settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })

        root.addView(Button(this).apply {
            text = "Switch keyboard"
            setOnClickListener {
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showInputMethodPicker()
            }
        })

        root.addView(EditText(this).apply {
            hint = "Tap here and type with Redactame"
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        })

        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
