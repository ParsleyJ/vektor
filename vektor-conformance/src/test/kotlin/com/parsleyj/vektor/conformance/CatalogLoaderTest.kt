package com.parsleyj.vektor.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogLoaderTest {
    private val sample =
        """
        [meta]
        chapter = 9
        title = "Basic Shapes"
        spec_url = "https://www.w3.org/TR/SVG11/shapes.html"
        edition = "SVG 1.1 (Second Edition)"

        [req]
        "SVG11.9.2.09" = { section = "9.2", anchor = "RectElement", level = "MUST", text = "set both rx and ry to 0.", text_sha = "abc123", status = "implemented", notes = "", adr = "0008" }
        "SVG11.9.2.05" = { section = "9.2", anchor = "RectElement", level = "ERROR", text = "A negative value is an error.", status = "partial", notes = "VeKTor follows SVG2." }
        "SVG11.9.9.99" = { section = "9.9", level = "MAY", text = "informative note", status = "out-of-scope", notes = "not a rendering rule" }
        """.trimIndent()

    @Test
    fun `parses meta and all requirement fields`() {
        val chapter = parseChapter(text = sample)
        assertEquals(expected = 9, actual = chapter.chapter)
        assertEquals(expected = "Basic Shapes", actual = chapter.title)
        assertEquals(expected = "SVG 1.1 (Second Edition)", actual = chapter.edition)
        assertEquals(expected = 3, actual = chapter.requirements.size)

        val rounded = chapter.requirements.first { it.id == RequirementId(value = "SVG11.9.2.09") }
        assertEquals(expected = "9.2", actual = rounded.section)
        assertEquals(expected = "RectElement", actual = rounded.anchor)
        assertEquals(expected = Level.MUST, actual = rounded.level)
        assertEquals(expected = "set both rx and ry to 0.", actual = rounded.text)
        assertEquals(expected = "abc123", actual = rounded.textSha)
        assertEquals(expected = Status.Implemented, actual = rounded.status)
        assertEquals(expected = "0008", actual = rounded.adr)
    }

    @Test
    fun `maps each status token to its sealed type`() {
        val reqs = parseChapter(text = sample).requirements.associateBy { it.id.value }
        assertEquals(expected = Status.Implemented, actual = reqs.getValue(key = "SVG11.9.2.09").status)
        assertEquals(expected = Status.Partial, actual = reqs.getValue(key = "SVG11.9.2.05").status)
        assertEquals(expected = Status.OutOfScope, actual = reqs.getValue(key = "SVG11.9.9.99").status)
    }

    @Test
    fun `ERROR level parses and optional fields default`() {
        val negative = parseChapter(text = sample).requirements.first { it.id == RequirementId(value = "SVG11.9.2.05") }
        assertEquals(expected = Level.ERROR, actual = negative.level)
        assertNull(actual = negative.textSha, message = "text_sha is optional")
        assertNull(actual = negative.adr, message = "adr is optional")
        assertEquals(expected = "VeKTor follows SVG2.", actual = negative.notes)
    }

    @Test
    fun `unknown requirement field is a schema error`() {
        val bad =
            """
            [meta]
            chapter = 1
            title = "t"
            spec_url = "u"
            edition = "e"
            [req]
            "SVG11.1.1.01" = { section = "1.1", level = "MUST", text = "x", status = "implemented", bogus = "y" }
            """.trimIndent()
        val ex = assertFailsWith<IllegalArgumentException> { parseChapter(text = bad) }
        assertTrue(
            actual = "bogus" in ex.message.let(block = ::assertNotNull),
            message = "message should name the unknown field",
        )
    }

    @Test
    fun `missing required field is a schema error`() {
        val bad =
            """
            [meta]
            chapter = 1
            title = "t"
            spec_url = "u"
            edition = "e"
            [req]
            "SVG11.1.1.01" = { section = "1.1", level = "MUST", status = "implemented" }
            """.trimIndent()
        val ex = assertFailsWith<IllegalArgumentException> { parseChapter(text = bad) }
        assertTrue(actual = "text" in ex.message.let(block = ::assertNotNull))
    }

    @Test
    fun `unknown status token is rejected`() {
        assertFailsWith<IllegalArgumentException> { Status.fromToken(token = "wishlist") }
    }
}
