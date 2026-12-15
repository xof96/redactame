package com.redactame.keyboard

import android.content.Context
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import java.text.Normalizer

/** One emoji, with its five skin tone variants when it has them. */
class Emoji(val char: String, val variants: List<String>, val keywords: List<String>)

class EmojiCategory(val id: String, val tabIcon: String?, val emojis: List<Emoji>)

/**
 * The emoji list, read once from `assets/emoji/emoji.tsv` (see tools/emoji). Emojis the phone's
 * font cannot draw are dropped, so newer emojis never show up as empty boxes. Recent emojis and
 * the skin tone chosen for each emoji are kept in the app's preferences.
 */
object EmojiData {

    private val tabIcons = mapOf(
        "smileys" to "😀", "people" to "👋", "animals" to "🐶", "food" to "🍔", "travel" to "🚗",
        "activities" to "⚽", "objects" to "💡", "symbols" to "🔣", "flags" to "🏁",
    )

    @Volatile
    var categories: List<EmojiCategory> = emptyList()
        private set

    private var loading = false
    private val waiting = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    /** Reads the list on a background thread, once. [onReady] runs on the main thread. */
    fun load(context: Context, onReady: () -> Unit = {}) {
        val app = context.applicationContext
        synchronized(this) {
            if (categories.isNotEmpty()) {
                main.post(onReady)
                return
            }
            waiting.add(onReady)
            if (loading) return
            loading = true
        }
        Thread {
            val result = parse(app)
            synchronized(this) {
                categories = result
                val callbacks = waiting.toList()
                waiting.clear()
                loading = false
                callbacks.forEach { main.post(it) }
            }
        }.start()
    }

    private fun parse(context: Context): List<EmojiCategory> {
        val paint = Paint()
        val result = mutableListOf<EmojiCategory>()
        var id: String? = null
        var items = mutableListOf<Emoji>()
        fun close() {
            id?.let { if (items.isNotEmpty()) result.add(EmojiCategory(it, tabIcons[it], items)) }
            items = mutableListOf()
        }
        context.assets.open("emoji/emoji.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                if (line.startsWith("@")) {
                    close()
                    id = line.substring(1)
                } else if (line.isNotBlank()) {
                    val parts = line.split('\t')
                    val char = parts[0]
                    if (!paint.hasGlyph(char)) return@forEach
                    val variants = parts.getOrElse(1) { "" }.split(' ').filter { it.isNotEmpty() }
                    val usable = if (variants.size == 5 && variants.all { paint.hasGlyph(it) }) variants else emptyList()
                    val keywords = parts.getOrElse(2) { "" }.split('|').map(::normalize).filter { it.isNotEmpty() }
                    items.add(Emoji(char, usable, keywords))
                }
            }
        }
        close()
        return result
    }

    /** Lowercase and without accents, so "corazon" finds "corazón". */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    /** Emojis whose keywords match every word of [query], best matches first. */
    fun search(query: String): List<Emoji> {
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Emoji>>()
        categories.forEach { category ->
            category.emojis.forEach { emoji ->
                var total = 0
                for (token in tokens) {
                    val best = emoji.keywords.maxOfOrNull { score(it, token) } ?: 0
                    if (best == 0) {
                        total = 0
                        break
                    }
                    total += best
                }
                if (total > 0) scored.add(total to emoji)
            }
        }
        return scored.sortedByDescending { it.first }.take(MAX_RESULTS).map { it.second }
    }

    private fun score(keyword: String, token: String): Int = when {
        keyword == token -> 4
        keyword.startsWith(token) -> 3
        keyword.split(' ').any { it.startsWith(token) } -> 2
        token.length >= 3 && keyword.contains(token) -> 1
        else -> 0
    }

    // --- Recents and skin tones ----------------------------------------------------------

    fun recents(context: Context): List<String> =
        prefs(context).getString(KEY_RECENTS, "")!!.split('\n').filter { it.isNotEmpty() }

    fun addRecent(context: Context, emoji: String) {
        val list = (listOf(emoji) + recents(context).filter { it != emoji }).take(MAX_RECENTS)
        prefs(context).edit().putString(KEY_RECENTS, list.joinToString("\n")).apply()
    }

    /** The variant the user picked last for this emoji, or the plain one. */
    fun preferred(context: Context, emoji: Emoji): String =
        if (emoji.variants.isEmpty()) emoji.char else prefs(context).getString(KEY_TONE + emoji.char, null) ?: emoji.char

    fun rememberTone(context: Context, emoji: Emoji, chosen: String) {
        prefs(context).edit().putString(KEY_TONE + emoji.char, chosen).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("redactame", Context.MODE_PRIVATE)

    private const val KEY_RECENTS = "emoji_recents"
    private const val KEY_TONE = "emoji_tone:"
    private const val MAX_RECENTS = 32
    private const val MAX_RESULTS = 80
}
