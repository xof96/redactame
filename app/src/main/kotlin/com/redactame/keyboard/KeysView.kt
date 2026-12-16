package com.redactame.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import androidx.core.util.valueIterator
import com.redactame.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The keys, drawn by hand on one canvas. A single view (instead of one view per key) lets several
 * fingers type at once, lets a finger slide from one key to another, and makes the previews and
 * the long-press alternatives cheap to draw above the keys.
 *
 * The top [HEADROOM] of the view holds no keys. It is empty on purpose: the preview bubble of the
 * top row is drawn there, over the toolbar that sits behind this view. Touches on that strip pass
 * through to the toolbar.
 */
class KeysView(context: Context, private val theme: KeyboardTheme) : View(context) {

    var onAction: (KeyAction) -> Unit = {}

    var page = KeyboardPage.LETTERS
        private set
    var shift = ShiftState.OFF
        private set

    private var field = FieldKind.TEXT
    private var enter = EnterKind.NEWLINE

    private class Cell(val key: Key, val rect: RectF, val row: Int)

    private class Popup(val items: List<String>, val rects: List<RectF>, val frame: RectF, var selected: Int)

    private inner class Pointer(var cell: Cell, var lastX: Float) {
        var popup: Popup? = null
        var longPressed = false
        var consumed = false
        var swiped = false
        var swipeRemainder = 0f
        var longPress: Runnable? = null
        var repeat: Runnable? = null
    }

    private var rows: List<List<Cell>> = emptyList()
    private val pointers = SparseArray<Pointer>()
    private var lastShiftTap = 0L

    private val headroom = dp(HEADROOM_DP)
    private val pitch = dp(52)
    private val topPad = dp(4)
    private val bottomPad = dp(6)
    private val sidePad = dp(3)
    private val keyInsetX = dpf(2.5f)
    private val keyInsetY = dpf(3f)
    private val radius = dpf(9f)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpf(1f)
        color = theme.border
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = theme.text
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = theme.hint
        textSize = dpf(10.5f)
    }
    private val icons = HashMap<Int, Drawable>()

    val totalHeightPx: Int get() = headroom + topPad + 4 * pitch + bottomPad

    /** Sets up the keyboard for a new text field. */
    fun configure(page: KeyboardPage, field: FieldKind, enter: EnterKind) {
        this.page = page
        this.field = field
        this.enter = enter
        shift = ShiftState.OFF
        cancelAll()
        rebuild()
    }

    /** Called after every edit so the shift key follows the sentence (capital after a period). */
    fun setAutoShift(shouldCapitalize: Boolean) {
        if (shift == ShiftState.LOCKED) return
        val next = if (shouldCapitalize) ShiftState.ONCE else ShiftState.OFF
        if (next != shift) {
            shift = next
            invalidate()
        }
    }

    private fun setPage(target: KeyboardPage) {
        page = target
        rebuild()
    }

    // --- Layout ------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, widthMeasureSpec), totalHeightPx)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rebuild()
    }

    private fun rebuild() {
        val width = this.width.toFloat()
        if (width <= 0f) return
        rows = KeyboardLayouts.rows(page, field).mapIndexed { r, keys ->
            val total = keys.sumOf { it.weight.toDouble() }.toFloat()
            val top = (headroom + topPad + r * pitch).toFloat()
            var x = sidePad.toFloat()
            keys.map { key ->
                val w = (width - 2 * sidePad) * key.weight / total
                Cell(key, RectF(x, top, x + w, top + pitch), r).also { x += w }
            }
        }
        invalidate()
    }

    private fun findCell(x: Float, y: Float): Cell {
        val rowIndex = ((y - headroom - topPad) / pitch).toInt().coerceIn(0, rows.size - 1)
        val row = rows[rowIndex]
        return row.firstOrNull { x < it.rect.right } ?: row.last()
    }

    // --- Drawing -----------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val pressed = pointers.valueIterator().asSequence().map { it.cell }.toSet()
        rows.forEach { row -> row.forEach { drawKey(canvas, it, it in pressed) } }
        pointers.valueIterator().forEach { p ->
            val popup = p.popup
            if (popup != null) drawPopup(canvas, popup) else drawBubble(canvas, p.cell)
        }
    }

    private fun keyRect(cell: Cell) = RectF(
        cell.rect.left + keyInsetX, cell.rect.top + keyInsetY,
        cell.rect.right - keyInsetX, cell.rect.bottom - keyInsetY,
    )

    private fun drawKey(canvas: Canvas, cell: Cell, pressed: Boolean) {
        val key = cell.key
        val rect = keyRect(cell)
        val (background, foreground) = colorsFor(key)
        fill.color = if (pressed) pressedColor(background, key) else background
        canvas.drawRoundRect(rect, radius, radius, fill)

        when (key) {
            is Key.Text -> {
                drawLabel(canvas, rect, labelOf(key), foreground, 22f)
                hintOf(key)?.let { canvas.drawText(it, rect.right - dpf(9f), rect.top + dpf(14f), hintPaint) }
            }
            is Key.Space -> drawLabel(canvas, rect, "Español (LA)", theme.hint, 13f)
            is Key.Page -> drawLabel(canvas, rect, key.label, foreground, 15f, bold = true)
            is Key.Shift -> {
                drawIcon(canvas, rect, R.drawable.ic_shift, foreground)
                if (shift == ShiftState.LOCKED) {
                    fill.color = foreground
                    canvas.drawRoundRect(
                        rect.centerX() - dpf(7f), rect.bottom - dpf(11f),
                        rect.centerX() + dpf(7f), rect.bottom - dpf(9f), dpf(1f), dpf(1f), fill,
                    )
                }
            }
            is Key.Backspace -> drawIcon(canvas, rect, R.drawable.ic_backspace, foreground)
            is Key.Emoji -> drawIcon(canvas, rect, R.drawable.ic_emoji, foreground)
            is Key.Enter -> drawIcon(canvas, rect, enterIcon(), foreground)
        }
    }

    private fun colorsFor(key: Key): Pair<Int, Int> = when (key) {
        is Key.Text, is Key.Space -> theme.key to theme.text
        is Key.Enter -> theme.accent to theme.onAccent
        is Key.Shift -> when (shift) {
            ShiftState.OFF -> theme.functionKey to theme.icon
            ShiftState.ONCE -> theme.accentSoft to theme.accent
            ShiftState.LOCKED -> theme.accent to theme.onAccent
        }
        else -> theme.functionKey to theme.icon
    }

    private fun pressedColor(background: Int, key: Key): Int =
        if (key is Key.Enter || (key is Key.Shift && shift == ShiftState.LOCKED)) {
            ColorUtils.blendARGB(background, Color.BLACK, 0.18f)
        } else {
            theme.pressed
        }

    private fun enterIcon(): Int = when (enter) {
        EnterKind.NEWLINE -> R.drawable.ic_return
        EnterKind.GO, EnterKind.NEXT -> R.drawable.ic_arrow_right
        EnterKind.SEARCH -> R.drawable.ic_search
        EnterKind.SEND -> R.drawable.ic_send
        EnterKind.DONE -> R.drawable.ic_check
    }

    private fun labelOf(key: Key.Text): String =
        if (page == KeyboardPage.LETTERS && shift != ShiftState.OFF && key.isLetter) key.value.uppercase() else key.value

    /** Gboard shows the digit that a long press gives, small in the corner of the top row. */
    private fun hintOf(key: Key.Text): String? =
        if (page == KeyboardPage.LETTERS && key.popups.lastOrNull()?.singleOrNull()?.isDigit() == true) key.popups.last() else null

    private fun drawLabel(canvas: Canvas, rect: RectF, text: String, color: Int, sizeSp: Float, bold: Boolean = false) {
        labelPaint.color = color
        labelPaint.textSize = dpf(sizeSp)
        labelPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val baseline = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2
        canvas.drawText(text, rect.centerX(), baseline, labelPaint)
    }

    private fun drawIcon(canvas: Canvas, rect: RectF, res: Int, color: Int) {
        val icon = icons.getOrPut(res) { context.getDrawable(res)!!.mutate() }
        val half = dp(11)
        icon.setBounds(
            (rect.centerX() - half).toInt(), (rect.centerY() - half).toInt(),
            (rect.centerX() + half).toInt(), (rect.centerY() + half).toInt(),
        )
        icon.setTint(color)
        icon.draw(canvas)
    }

    private fun drawBubble(canvas: Canvas, cell: Cell) {
        val key = cell.key as? Key.Text ?: return
        val keyRect = keyRect(cell)
        val width = max(keyRect.width() * 1.25f, dpf(52f))
        val height = dpf(50f)
        val left = (keyRect.centerX() - width / 2).coerceIn(dpf(2f), this.width - width - dpf(2f))
        val rect = RectF(left, keyRect.top + dpf(2f) - height, left + width, keyRect.top + dpf(2f))
        fill.color = theme.popup
        canvas.drawRoundRect(rect, radius * 1.4f, radius * 1.4f, fill)
        canvas.drawRoundRect(rect, radius * 1.4f, radius * 1.4f, stroke)
        drawLabel(canvas, rect, labelOf(key), theme.text, 28f)
    }

    private fun drawPopup(canvas: Canvas, popup: Popup) {
        fill.color = theme.popup
        canvas.drawRoundRect(popup.frame, radius * 1.4f, radius * 1.4f, fill)
        canvas.drawRoundRect(popup.frame, radius * 1.4f, radius * 1.4f, stroke)
        popup.items.forEachIndexed { i, item ->
            val rect = popup.rects[i]
            if (i == popup.selected) {
                fill.color = theme.accent
                canvas.drawRoundRect(rect, radius, radius, fill)
            }
            drawLabel(canvas, rect, item, if (i == popup.selected) theme.onAccent else theme.text, 24f)
        }
    }

    // --- Touch -------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The empty strip on top belongs to the toolbar behind this view.
                if (event.y < headroom) return false
                pointerDown(event.getPointerId(0), event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                if (event.getY(i) >= headroom) pointerDown(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) pointerMove(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pointerUp(event.getPointerId(event.actionIndex), event.getX(event.actionIndex))
            }
            MotionEvent.ACTION_CANCEL -> cancelAll()
        }
        return true
    }

    private fun pointerDown(id: Int, x: Float, y: Float) {
        val pointer = Pointer(findCell(x, y), x)
        pointers.put(id, pointer)
        pressed(pointer)
        invalidate()
    }

    /** Starts what a finger on [pointer]'s key should do while it is still down. */
    private fun pressed(pointer: Pointer) {
        feedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val key = pointer.cell.key
        when (key) {
            is Key.Backspace -> {
                pointer.consumed = true
                onAction(KeyAction.Backspace)
                scheduleRepeat(pointer)
            }
            is Key.Text -> if (key.popups.isNotEmpty()) scheduleLongPress(pointer)
            is Key.Space, is Key.Emoji -> scheduleLongPress(pointer)
            else -> Unit
        }
    }

    private fun pointerMove(id: Int, x: Float, y: Float) {
        val pointer = pointers.get(id) ?: return
        val popup = pointer.popup
        if (popup != null) {
            val index = popup.rects.indices.minByOrNull { abs(popup.rects[it].centerX() - x) } ?: 0
            if (index != popup.selected) {
                popup.selected = index
                feedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
            }
            return
        }
        val key = pointer.cell.key
        if (key is Key.Space) {
            val dx = x - pointer.lastX
            pointer.lastX = x
            if (pointer.swiped || abs(x - pointer.cell.rect.centerX()) > touchSlop) {
                cancelLongPress(pointer)
                pointer.swipeRemainder += dx
                val step = dpf(14f)
                while (abs(pointer.swipeRemainder) >= step) {
                    val direction = if (pointer.swipeRemainder > 0) 1 else -1
                    pointer.swipeRemainder -= direction * step
                    pointer.swiped = true
                    onAction(KeyAction.MoveCursor(direction))
                }
            }
            return
        }
        if (key is Key.Text) {
            // Sliding to a neighbouring key before lifting types that key instead.
            val target = findCell(x, y)
            if (target !== pointer.cell && target.key is Key.Text && !pointer.longPressed) {
                cancelLongPress(pointer)
                pointer.cell = target
                pressed(pointer)
                invalidate()
            }
        }
    }

    private fun pointerUp(id: Int, x: Float) {
        val pointer = pointers.get(id) ?: return
        pointers.remove(id)
        cancelLongPress(pointer)
        cancelRepeat(pointer)

        val popup = pointer.popup
        if (popup != null) {
            emitText(styled(popup.items[popup.selected]))
        } else if (!pointer.longPressed && !pointer.consumed && !pointer.swiped) {
            when (val key = pointer.cell.key) {
                is Key.Text -> emitText(labelOf(key))
                is Key.Space -> onAction(KeyAction.Space)
                is Key.Enter -> onAction(KeyAction.Enter)
                is Key.Emoji -> onAction(KeyAction.ShowEmoji)
                is Key.Page -> setPage(key.target)
                is Key.Shift -> tapShift()
                is Key.Backspace -> Unit
            }
        }
        invalidate()
    }

    private fun cancelAll() {
        pointers.valueIterator().forEach { cancelLongPress(it); cancelRepeat(it) }
        pointers.clear()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelAll()
        super.onDetachedFromWindow()
    }

    private fun tapShift() {
        val now = SystemClock.uptimeMillis()
        shift = when (shift) {
            ShiftState.OFF -> ShiftState.ONCE
            ShiftState.ONCE -> if (now - lastShiftTap < DOUBLE_TAP_MS) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTap = now
    }

    private fun emitText(value: String) {
        if (shift == ShiftState.ONCE) shift = ShiftState.OFF
        onAction(KeyAction.Text(value))
    }

    /** Capitalizes an alternative from a long press when shift is on. */
    private fun styled(item: String): String =
        if (page == KeyboardPage.LETTERS && shift != ShiftState.OFF && item != "ß" && item.any { it.isLetter() }) {
            item.uppercase()
        } else {
            item
        }

    // --- Long press and key repeat -----------------------------------------------------

    private fun scheduleLongPress(pointer: Pointer) {
        val task = Runnable {
            val key = pointer.cell.key
            pointer.longPress = null
            when {
                key is Key.Text && key.popups.isNotEmpty() -> {
                    pointer.popup = buildPopup(pointer.cell, key.popups.map(::styled))
                    feedback(HapticFeedbackConstants.LONG_PRESS)
                }
                key is Key.Space || key is Key.Emoji -> {
                    pointer.longPressed = true
                    feedback(HapticFeedbackConstants.LONG_PRESS)
                    onAction(KeyAction.PickKeyboard)
                }
            }
            invalidate()
        }
        pointer.longPress = task
        postDelayed(task, LONG_PRESS_MS)
    }

    private fun cancelLongPress(pointer: Pointer) {
        pointer.longPress?.let { removeCallbacks(it) }
        pointer.longPress = null
    }

    private fun scheduleRepeat(pointer: Pointer) {
        var count = 0
        val task = object : Runnable {
            override fun run() {
                onAction(KeyAction.Backspace)
                count++
                postDelayed(this, if (count < 12) REPEAT_MS else REPEAT_FAST_MS)
            }
        }
        pointer.repeat = task
        postDelayed(task, REPEAT_DELAY_MS)
    }

    private fun cancelRepeat(pointer: Pointer) {
        pointer.repeat?.let { removeCallbacks(it) }
        pointer.repeat = null
    }

    /**
     * Lays the alternatives out in a row above the key, the first one right above it. The row grows
     * toward the middle of the screen so it always fits.
     */
    private fun buildPopup(cell: Cell, items: List<String>): Popup {
        val keyRect = keyRect(cell)
        val margin = dpf(4f)
        val itemWidth = min(dpf(44f), (width - 2 * margin) / items.size)
        val itemHeight = dpf(46f)
        val growRight = keyRect.centerX() < width / 2f
        val total = itemWidth * items.size
        var start = if (growRight) keyRect.centerX() - itemWidth / 2 else keyRect.centerX() + itemWidth / 2 - total
        start = start.coerceIn(margin, width - margin - total)
        val bottom = keyRect.top + dpf(2f)
        val top = bottom - itemHeight
        val rects = items.indices.map { i ->
            val slot = if (growRight) i else items.size - 1 - i
            RectF(start + slot * itemWidth, top, start + (slot + 1) * itemWidth, bottom)
        }
        val frame = RectF(start - dpf(4f), top - dpf(4f), start + total + dpf(4f), bottom + dpf(4f))
        return Popup(items, rects, frame, selected = 0)
    }

    private fun feedback(type: Int) {
        performHapticFeedback(type)
        if (type == HapticFeedbackConstants.KEYBOARD_TAP) playSoundEffect(SoundEffectConstants.CLICK)
    }

    companion object {
        /** Empty strip above the first row. The toolbar behind it has the same height. */
        const val HEADROOM_DP = 46

        private const val LONG_PRESS_MS = 320L
        private const val REPEAT_DELAY_MS = 380L
        private const val REPEAT_MS = 70L
        private const val REPEAT_FAST_MS = 35L
        private const val DOUBLE_TAP_MS = 350L
    }
}
