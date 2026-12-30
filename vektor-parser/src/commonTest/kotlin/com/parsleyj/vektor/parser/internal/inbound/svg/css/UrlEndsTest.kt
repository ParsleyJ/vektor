package com.parsleyj.vektor.parser.internal.inbound.svg.css

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UrlEndsTest {
    @Test
    fun `a url ends at its own parenthesis or at the first one`() {
        assertEquals(8, UrlEnds("url(a(b))").endOf(3), "balanced")
        assertEquals(9, UrlEnds("url(a\\)(b);c").endOf(3), "never balanced, the first one escaped")
        assertEquals(6, UrlEnds("url(ab").endOf(3), "never closed")
    }

    @Test
    fun `many urls that never balance are read once`() {
        val text = CountingText("url(();".repeat(REPEATS))
        val urls = UrlEnds(text)
        for (start in 0 until text.length step "url(();".length) {
            assertEquals(start + 5, urls.endOf(start + 3))
        }
        assertTrue(text.reads <= 2 * text.length, "${text.reads} characters read of ${text.length}")
    }
}

private const val REPEATS = 60_000

/** A text that counts how many of its characters are read. */
private class CountingText(
    private val text: String,
) : CharSequence by text {
    var reads: Long = 0
        private set

    override fun get(index: Int): Char {
        reads++
        return text[index]
    }
}
