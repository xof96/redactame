package com.redactame.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

/** Colors of the keyboard. One light and one dark set, picked from the system setting. */
data class KeyboardTheme(
    val background: Int,
    val key: Int,
    val functionKey: Int,
    val pressed: Int,
    val accent: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val text: Int,
    val hint: Int,
    val icon: Int,
    val popup: Int,
    val border: Int,
    val card: Int,
) {
    companion object {
        private val LIGHT = KeyboardTheme(
            background = Color.parseColor("#EDEFF5"),
            key = Color.WHITE,
            functionKey = Color.parseColor("#D8DCE8"),
            pressed = Color.parseColor("#C5CBDC"),
            accent = Color.parseColor("#5B4BDB"),
            onAccent = Color.WHITE,
            accentSoft = Color.parseColor("#E2DEFA"),
            text = Color.parseColor("#1D2230"),
            hint = Color.parseColor("#8A91A3"),
            icon = Color.parseColor("#454C5E"),
            popup = Color.WHITE,
            border = Color.parseColor("#CDD2E0"),
            card = Color.WHITE,
        )

        private val DARK = KeyboardTheme(
            background = Color.parseColor("#1A1C22"),
            key = Color.parseColor("#363A43"),
            functionKey = Color.parseColor("#262931"),
            pressed = Color.parseColor("#4A4F5B"),
            accent = Color.parseColor("#8E84FF"),
            onAccent = Color.parseColor("#14112E"),
            accentSoft = Color.parseColor("#33305A"),
            text = Color.parseColor("#ECEEF4"),
            hint = Color.parseColor("#8D93A3"),
            icon = Color.parseColor("#C5CAD7"),
            popup = Color.parseColor("#454955"),
            border = Color.parseColor("#4F5460"),
            card = Color.parseColor("#2B2E36"),
        )

        fun from(context: Context): KeyboardTheme {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT
        }
    }
}
