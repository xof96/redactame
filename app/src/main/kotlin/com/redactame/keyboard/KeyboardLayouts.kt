package com.redactame.keyboard

/** The three pages of keys: letters, numbers with common symbols, and more symbols. */
enum class KeyboardPage { LETTERS, SYMBOLS, MORE_SYMBOLS }

/** What the field accepts, which changes a couple of keys (an email needs an at sign). */
enum class FieldKind { TEXT, EMAIL, URI }

/** What the Enter key does in the current field, which decides its icon. */
enum class EnterKind { NEWLINE, GO, SEARCH, SEND, NEXT, DONE }

enum class ShiftState { OFF, ONCE, LOCKED }

/** A key on the surface. [weight] is its share of the row width. */
sealed class Key(val weight: Float) {
    /** A key that types text. [popups] are the alternatives shown when it is held down. */
    class Text(val value: String, val popups: List<String> = emptyList(), weight: Float = 1f) : Key(weight) {
        val isLetter: Boolean get() = value.length == 1 && value[0].isLetter()
    }

    class Shift(weight: Float = 1.5f) : Key(weight)
    class Backspace(weight: Float = 1.5f) : Key(weight)
    class Enter(weight: Float = 1.5f) : Key(weight)
    class Space(weight: Float = 4f) : Key(weight)
    class Emoji(weight: Float = 1f) : Key(weight)
    class Page(val target: KeyboardPage, val label: String, weight: Float = 1.5f) : Key(weight)
}

/**
 * The key layout follows Gboard's Spanish (Latin America) keyboard: QWERTY with the Ñ on the
 * second row, accents and digits under a long press, and the usual two symbol pages.
 */
object KeyboardLayouts {

    private val accents = mapOf(
        'a' to listOf("á", "à", "â", "ä", "ã", "æ"),
        'e' to listOf("é", "è", "ê", "ë"),
        'i' to listOf("í", "ì", "î", "ï"),
        'o' to listOf("ó", "ò", "ô", "ö", "õ", "œ"),
        'u' to listOf("ú", "ù", "û", "ü"),
        'n' to listOf("ñ"),
        'c' to listOf("ç"),
        'y' to listOf("ý", "ÿ"),
        's' to listOf("ß"),
    )

    private fun letter(c: Char, digit: String? = null): Key.Text =
        Key.Text(c.toString(), (accents[c] ?: emptyList()) + listOfNotNull(digit))

    private fun symbol(value: String, vararg alternatives: String): Key.Text =
        Key.Text(value, alternatives.toList())

    fun rows(page: KeyboardPage, field: FieldKind): List<List<Key>> = when (page) {
        KeyboardPage.LETTERS -> listOf(
            "qwertyuiop".mapIndexed { i, c -> letter(c, ((i + 1) % 10).toString()) },
            "asdfghjkl".map { letter(it) } + Key.Text("ñ"),
            buildList {
                add(Key.Shift())
                "zxcvbnm".forEach { add(letter(it)) }
                add(Key.Backspace())
            },
            bottomRow(Key.Page(KeyboardPage.SYMBOLS, "?123"), field),
        )

        KeyboardPage.SYMBOLS -> listOf(
            "1234567890".map { Key.Text(it.toString()) },
            listOf(
                symbol("@"), symbol("#", "№"), symbol("$", "€", "£", "¥", "¢"), symbol("_"),
                symbol("&", "§"), symbol("-", "–", "—", "•"), symbol("+", "±"),
                symbol("(", "[", "{", "<"), symbol(")", "]", "}", ">"), symbol("/", "\\"),
            ),
            buildList {
                add(Key.Page(KeyboardPage.MORE_SYMBOLS, "=\\<"))
                add(symbol("*", "†", "‡", "★"))
                add(symbol("\"", "“", "”", "«", "»"))
                add(symbol("'", "‘", "’"))
                add(symbol(":"))
                add(symbol(";"))
                add(symbol("!", "¡"))
                add(symbol("?", "¿"))
                add(Key.Backspace())
            },
            bottomRow(Key.Page(KeyboardPage.LETTERS, "ABC"), field),
        )

        KeyboardPage.MORE_SYMBOLS -> listOf(
            listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").map { Key.Text(it) },
            listOf(
                symbol("£"), symbol("¢"), symbol("€"), symbol("¥"), symbol("^"),
                symbol("°"), symbol("=", "≠", "≈"), symbol("{"), symbol("}"), symbol("\\"),
            ),
            buildList {
                add(Key.Page(KeyboardPage.SYMBOLS, "?123"))
                listOf("%", "©", "®", "™", "✓", "[", "]").forEach { add(Key.Text(it)) }
                add(Key.Backspace())
            },
            bottomRow(Key.Page(KeyboardPage.LETTERS, "ABC"), field),
        )
    }

    private fun bottomRow(pageKey: Key.Page, field: FieldKind): List<Key> {
        val comma = when (field) {
            FieldKind.EMAIL -> symbol("@", "_", "-")
            FieldKind.URI -> symbol("/", ".com", "-")
            FieldKind.TEXT -> symbol(",", "¿", "¡")
        }
        val period = Key.Text(".", listOf("?", "!", ":", ";", "…", "-", "(", ")"))
        return listOf(pageKey, comma, Key.Emoji(), Key.Space(), period, Key.Enter())
    }
}

/**
 * The effect of a key press. The keyboard view emits these; the service is the only place that
 * touches the text field. Shift and page changes stay inside the view.
 */
sealed interface KeyAction {
    data class Text(val value: String) : KeyAction
    data object Backspace : KeyAction
    data object Space : KeyAction
    data object Enter : KeyAction
    data class MoveCursor(val delta: Int) : KeyAction
    data object ShowEmoji : KeyAction
    data object PickKeyboard : KeyAction
}
