package com.parsleyj.vektor.parser.internal.inbound.svg.css

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UrlEndsTest {
    @Test
    fun `a url ends at its own parenthesis or at the first one`() {
        assertEquals(expected = 8, actual = UrlEnds(text = "url(a(b))").endOf(open = 3), message = "balanced")
        assertEquals(
            expected = 9,
            actual = UrlEnds(text = "url(a\\)(b);c").endOf(open = 3),
            message = "never balanced, the first one escaped",
        )
        assertEquals(expected = 6, actual = UrlEnds(text = "url(ab").endOf(open = 3), message = "never closed")
    }

    @Test
    fun `many urls that never balance are read once`() {
        val text = CountingText(text = "url(();".repeat(n = REPEATS))
        val urls = UrlEnds(text = text)
        for (start in 0 until text.length step "url(();".length) {
            assertEquals(expected = start + 5, actual = urls.endOf(open = start + 3))
        }
        assertTrue(actual = text.reads <= 2 * text.length, message = "${text.reads} characters read of ${text.length}")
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
