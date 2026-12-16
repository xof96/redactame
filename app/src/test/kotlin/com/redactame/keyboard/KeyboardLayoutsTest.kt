package com.redactame.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {

    @Test
    fun `every row of every page fills the same width`() {
        for (page in KeyboardPage.entries) {
            val rows = KeyboardLayouts.rows(page, FieldKind.TEXT)
            assertEquals(4, rows.size)
            rows.forEach { row -> assertEquals(10f, row.sumOf { it.weight.toDouble() }.toFloat(), 0.001f) }
        }
    }

    @Test
    fun `the letters page is the Spanish QWERTY with an n with tilde`() {
        val rows = KeyboardLayouts.rows(KeyboardPage.LETTERS, FieldKind.TEXT)
        fun letters(row: List<Key>) = row.filterIsInstance<Key.Text>().joinToString("") { it.value }
        assertEquals("qwertyuiop", letters(rows[0]))
        assertEquals("asdfghjklñ", letters(rows[1]))
        assertEquals("zxcvbnm", letters(rows[2]))
    }

    @Test
    fun `vowels offer their accents and the top row offers digits`() {
        val rows = KeyboardLayouts.rows(KeyboardPage.LETTERS, FieldKind.TEXT)
        val top = rows[0].filterIsInstance<Key.Text>().associateBy { it.value }
        assertTrue("é" in top.getValue("e").popups)
        assertEquals("1", top.getValue("q").popups.last())
        assertEquals("0", top.getValue("p").popups.last())
        val n = rows[2].filterIsInstance<Key.Text>().first { it.value == "n" }
        assertTrue("ñ" in n.popups)
    }

    @Test
    fun `an email field gets an at sign next to the space bar`() {
        val bottom = KeyboardLayouts.rows(KeyboardPage.LETTERS, FieldKind.EMAIL)[3]
        assertEquals("@", (bottom[1] as Key.Text).value)
    }
}
