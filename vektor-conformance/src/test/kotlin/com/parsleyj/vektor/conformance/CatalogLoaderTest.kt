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
        val chapter = parseChapter(sample)
        assertEquals(9, chapter.chapter)
        assertEquals("Basic Shapes", chapter.title)
        assertEquals("SVG 1.1 (Second Edition)", chapter.edition)
        assertEquals(3, chapter.requirements.size)

        val rounded = chapter.requirements.first { it.id == RequirementId("SVG11.9.2.09") }
        assertEquals("9.2", rounded.section)
        assertEquals("RectElement", rounded.anchor)
        assertEquals(Level.MUST, rounded.level)
        assertEquals("set both rx and ry to 0.", rounded.text)
        assertEquals("abc123", rounded.textSha)
        assertEquals(Status.Implemented, rounded.status)
        assertEquals("0008", rounded.adr)
    }

    @Test
    fun `maps each status token to its sealed type`() {
        val reqs = parseChapter(sample).requirements.associateBy { it.id.value }
        assertEquals(Status.Implemented, reqs.getValue("SVG11.9.2.09").status)
        assertEquals(Status.Partial, reqs.getValue("SVG11.9.2.05").status)
        assertEquals(Status.OutOfScope, reqs.getValue("SVG11.9.9.99").status)
    }

    @Test
    fun `ERROR level parses and optional fields default`() {
        val negative = parseChapter(sample).requirements.first { it.id == RequirementId("SVG11.9.2.05") }
        assertEquals(Level.ERROR, negative.level)
        assertNull(negative.textSha, "text_sha is optional")
        assertNull(negative.adr, "adr is optional")
        assertEquals("VeKTor follows SVG2.", negative.notes)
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
        val ex = assertFailsWith<IllegalArgumentException> { parseChapter(bad) }
        assertTrue("bogus" in ex.message.let(::assertNotNull), "message should name the unknown field")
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
        val ex = assertFailsWith<IllegalArgumentException> { parseChapter(bad) }
        assertTrue("text" in ex.message.let(::assertNotNull))
    }

    @Test
    fun `unknown status token is rejected`() {
        assertFailsWith<IllegalArgumentException> { Status.fromToken("wishlist") }
    }
}
