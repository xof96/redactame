package com.redactame.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View

/** Small helpers shared by the keyboard's views, which are built in code instead of XML. */

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.dpf(value: Float): Float = value * resources.displayMetrics.density

fun View.dp(value: Int): Int = context.dp(value)

fun View.dpf(value: Float): Float = context.dpf(value)

fun roundedRect(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = radiusPx
        setColor(color)
    }

/** A rounded background with a ripple that follows the touch, for buttons made of plain views. */
fun rippleRect(color: Int, rippleColor: Int, radiusPx: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(rippleColor), roundedRect(color, radiusPx), roundedRect(Color.WHITE, radiusPx))

/** Runs [action] on touch down and keeps repeating it while the finger stays down. */
fun View.onHoldRepeat(action: () -> Unit) {
    var repeater: Runnable? = null
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                view.isPressed = true
                view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                action()
                var count = 0
                val task = object : Runnable {
                    override fun run() {
                        action()
                        count++
                        view.postDelayed(this, if (count < 12) 70L else 35L)
                    }
                }
                repeater = task
                view.postDelayed(task, 380L)
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                repeater?.let { view.removeCallbacks(it) }
                repeater = null
            }
        }
        true
    }
}
