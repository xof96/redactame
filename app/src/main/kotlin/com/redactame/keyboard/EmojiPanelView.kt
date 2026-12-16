package com.redactame.keyboard

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.redactame.R

/**
 * The emoji page: a scrolling grid by category, recent emojis first, with a bottom bar to go back
 * to the letters, start a search, jump between categories and delete. Holding an emoji that has
 * skin tones opens the variants, and the choice is remembered for the next time.
 */
class EmojiPanelView(context: Context, private val theme: KeyboardTheme) : FrameLayout(context) {

    var onEmoji: (String) -> Unit = {}
    var onBackspace: () -> Unit = {}
    var onBack: () -> Unit = {}
    var onSearch: () -> Unit = {}

    private sealed interface Item {
        class Header(val title: String) : Item
        class Entry(val emoji: Emoji?, val char: String) : Item
    }

    private val items = mutableListOf<Item>()
    private val sectionStarts = mutableListOf<Int>()
    private var selectedTab = -1

    private val grid = RecyclerView(context)
    private val layoutManager = GridLayoutManager(context, COLUMNS)
    private val adapter = EmojiAdapter()
    private val tabBar = LinearLayout(context)
    private val variantPopup = LinearLayout(context)
    private val scrim = View(context)

    init {
        setBackgroundColor(theme.background)

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (items[position] is Item.Header) COLUMNS else 1
        }
        grid.layoutManager = layoutManager
        grid.adapter = adapter
        grid.overScrollMode = OVER_SCROLL_NEVER
        grid.setPadding(dp(4), 0, dp(4), 0)
        grid.clipToPadding = false
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = highlightCurrentTab()
        })
        column.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(buildBottomBar(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(46)))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        scrim.visibility = GONE
        scrim.setOnClickListener { hideVariants() }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        variantPopup.apply {
            visibility = GONE
            orientation = LinearLayout.HORIZONTAL
            background = roundedRect(theme.popup, dpf(12f))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            elevation = dpf(6f)
        }
        addView(variantPopup, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** Rebuilds the grid. Called whenever the panel is shown, so the recents are up to date. */
    fun refresh() {
        hideVariants()
        items.clear()
        sectionStarts.clear()
        val recents = EmojiData.recents(context)
        val categories = EmojiData.categories
        if (recents.isNotEmpty()) {
            sectionStarts.add(items.size)
            items.add(Item.Header("Recientes"))
            recents.forEach { items.add(Item.Entry(null, it)) }
        } else {
            sectionStarts.add(items.size)
        }
        categories.forEach { category ->
            sectionStarts.add(items.size)
            items.add(Item.Header(titleOf(category.id)))
            category.emojis.forEach { items.add(Item.Entry(it, EmojiData.preferred(context, it))) }
        }
        adapter.notifyDataSetChanged()
        buildTabs(categories)
        grid.scrollToPosition(if (recents.isNotEmpty()) 0 else sectionStarts.getOrElse(1) { 0 })
        highlightCurrentTab()
    }

    private fun titleOf(id: String) = when (id) {
        "smileys" -> "Caritas y emociones"
        "people" -> "Personas y cuerpo"
        "animals" -> "Animales y naturaleza"
        "food" -> "Comida y bebida"
        "travel" -> "Viajes y lugares"
        "activities" -> "Actividades"
        "objects" -> "Objetos"
        "symbols" -> "Símbolos"
        else -> "Banderas"
    }

    // --- Bottom bar --------------------------------------------------------------------

    private fun buildBottomBar(): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(2))
            addView(barText("ABC", 52) { onBack() })
            addView(barIcon(R.drawable.ic_search) { onSearch() })
            tabBar.orientation = LinearLayout.HORIZONTAL
            tabBar.gravity = Gravity.CENTER_VERTICAL
            addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = OVER_SCROLL_NEVER
                    addView(tabBar)
                },
                LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f),
            )
            addView(barIcon(R.drawable.ic_backspace).also { it.onHoldRepeat { onBackspace() } })
        }

    private fun barText(label: String, widthDp: Int, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(theme.icon)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            background = rippleRect(theme.functionKey, theme.pressed, dpf(10f))
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(38)).apply { marginEnd = dp(4) }
            setOnClickListener { onClick() }
        }

    private fun barIcon(res: Int, onClick: (() -> Unit)? = null) =
        ImageView(context).apply {
            setImageResource(res)
            setColorFilter(theme.icon)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rippleRect(0, theme.pressed, dpf(10f))
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(38))
            onClick?.let { setOnClickListener { _ -> it() } }
        }

    private fun buildTabs(categories: List<EmojiCategory>) {
        tabBar.removeAllViews()
        tabViews.clear()
        tabStarts.clear()
        val hasRecents = EmojiData.recents(context).isNotEmpty()
        if (hasRecents) addTab(R.drawable.ic_recent, null, sectionStarts[0])
        categories.forEachIndexed { i, category ->
            addTab(null, category.tabIcon, sectionStarts[i + 1])
        }
        selectedTab = -1
    }

    private fun addTab(icon: Int?, emoji: String?, position: Int) {
        val tab: View = if (icon != null) {
            ImageView(context).apply {
                setImageResource(icon)
                setColorFilter(theme.icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(9), dp(9), dp(9), dp(9))
            }
        } else {
            TextView(context).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            }
        }
        tab.layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(2) }
        tab.setOnClickListener { layoutManager.scrollToPositionWithOffset(position, 0) }
        tabBar.addView(tab)
        tabViews.add(tab)
        tabStarts.add(position)
    }

    private val tabViews = mutableListOf<View>()
    private val tabStarts = mutableListOf<Int>()

    private fun highlightCurrentTab() {
        if (tabViews.isEmpty()) return
        val first = layoutManager.findFirstVisibleItemPosition()
        var current = 0
        tabStarts.forEachIndexed { i, start -> if (start <= first) current = i }
        if (current == selectedTab) return
        selectedTab = current
        tabViews.forEachIndexed { i, view ->
            view.background = if (i == current) roundedRect(theme.accentSoft, dpf(10f)) else null
        }
    }

    // --- Skin tone variants ------------------------------------------------------------

    private fun showVariants(anchor: View, emoji: Emoji) {
        variantPopup.removeAllViews()
        (listOf(emoji.char) + emoji.variants).forEach { variant ->
            variantPopup.addView(
                TextView(context).apply {
                    text = variant
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(48))
                    setOnClickListener {
                        EmojiData.rememberTone(context, emoji, variant)
                        hideVariants()
                        emitEmoji(variant)
                        refreshTones()
                    }
                },
            )
        }
        val here = IntArray(2)
        val there = IntArray(2)
        getLocationInWindow(here)
        anchor.getLocationInWindow(there)
        val width = dp(44) * (emoji.variants.size + 1) + dp(8)
        val x = (there[0] - here[0] + anchor.width / 2 - width / 2).coerceIn(dp(4), this.width - width - dp(4))
        val above = there[1] - here[1] - dp(58)
        variantPopup.x = x.toFloat()
        variantPopup.y = if (above >= 0) above.toFloat() else (there[1] - here[1] + anchor.height).toFloat()
        scrim.visibility = VISIBLE
        variantPopup.visibility = VISIBLE
    }

    private fun hideVariants() {
        scrim.visibility = GONE
        variantPopup.visibility = GONE
    }

    private fun refreshTones() {
        items.forEachIndexed { i, item ->
            if (item is Item.Entry && item.emoji != null) {
                items[i] = Item.Entry(item.emoji, EmojiData.preferred(context, item.emoji))
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun emitEmoji(char: String) {
        EmojiData.addRecent(context, char)
        onEmoji(char)
    }

    // --- Grid ----------------------------------------------------------------------------

    private inner class EmojiAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size

        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = TextView(context).apply {
                gravity = if (viewType == 0) Gravity.CENTER_VERTICAL else Gravity.CENTER
                if (viewType == 0) {
                    setTextColor(theme.hint)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(4), 0, 0)
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32))
                } else {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 27f)
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
                }
            }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val view = holder.itemView as TextView
            when (val item = items[position]) {
                is Item.Header -> view.text = item.title
                is Item.Entry -> {
                    view.text = item.char
                    view.setOnClickListener { emitEmoji(item.char) }
                    if (item.emoji != null && item.emoji.variants.isNotEmpty()) {
                        view.setOnLongClickListener {
                            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            showVariants(view, item.emoji)
                            true
                        }
                    } else {
                        view.setOnLongClickListener(null)
                    }
                }
            }
        }
    }

    private companion object {
        const val COLUMNS = 8
    }
}
