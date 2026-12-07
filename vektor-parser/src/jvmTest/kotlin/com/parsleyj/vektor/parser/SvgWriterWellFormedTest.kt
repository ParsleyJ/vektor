package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.SvgWriteResult
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.runBlocking
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Parse [svg] with a strict JAXP parser; throws on ill-formed markup. */
private fun assertWellFormed(svg: String) {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    factory.newDocumentBuilder().parse(InputSource(StringReader(svg)))
}

private fun rectDoc(): SvgDocument = runBlocking { VektorParser.parse("""<svg><rect id="r" width="1" height="1"/></svg>""").doc }

private fun writeChecked(doc: SvgDocument): SvgWriteResult = writeSvg(doc).also { assertWellFormed(it.svg) }

/** ADR-0027 §2: whatever the edit API puts in the model, the output is strictly well-formed. */
class SvgWriterWellFormedTest {
    @Test
    fun `non-ASCII data keys are reported and left out`() {
        for (key in listOf("a×b", "a　b", "a→b", "ab")) {
            val written = writeChecked(rectDoc().set("r", Attributes.data(key), "1"))
            assertFalse("data-a" in written.svg, written.svg)
            assertEquals(1, written.issues.size, "$key: ${written.issues}")
        }
    }

    @Test
    fun `a lone surrogate in a data value is replaced and reported`() {
        val written = writeChecked(rectDoc().set("r", Attributes.data("q"), "x\uD800y"))
        assertTrue("x�y" in written.svg, written.svg)
        assertEquals(1, written.issues.size, written.issues.toString())
    }

    @Test
    fun `a valid surrogate pair is kept`() {
        val written = writeChecked(rectDoc().set("r", Attributes.data("q"), "x😀y"))
        assertTrue("x😀y" in written.svg, written.svg)
        assertEquals(emptyList(), written.issues)
    }

    @Test
    fun `a lone surrogate in title text is replaced and reported`() {
        val doc = runBlocking { VektorParser.parse("<svg><title>a\uDC00b</title></svg>").doc }
        val written = writeChecked(doc)
        assertTrue("a�b" in written.svg, written.svg)
        assertEquals(1, written.issues.size, written.issues.toString())
    }

    @Test
    fun `NaN as an id and a reference round-trips with no issue`() {
        val doc =
            runBlocking {
                VektorParser
                    .parse(
                        """<svg><linearGradient id="NaN"><stop offset="0" stop-color="red"/></linearGradient>""" +
                            """<rect width="1" height="1" fill="url(#NaN)"/></svg>""",
                    ).doc
            }
        val written = writeChecked(doc)
        assertEquals(emptyList(), written.issues)
        assertEquals(doc.structure(), runBlocking { VektorParser.parse(written.svg).doc }.structure())
    }

    @Test
    fun `a NaN number is dropped and reported`() {
        val doc = rectDoc().set("r", Attributes.Style, Style(strokeWidth = Float.NaN))
        val written = writeChecked(doc)
        assertFalse("stroke-width" in written.svg, written.svg)
        assertTrue(
            written.issues
                .single()
                .message
                .contains("'stroke-width'"),
            written.issues.toString(),
        )
    }

    @Test
    fun `a NaN colour channel is dropped and reported`() {
        for (c in listOf(Color.Resolved(Float.NaN, 0f, 0f, 1f), Color.Resolved(0f, 0f, 0f, Float.NaN))) {
            val written = writeChecked(rectDoc().set("r", Attributes.Style, Style(fill = Paint.Solid(c))))
            assertFalse("fill" in written.svg, written.svg)
            assertTrue(
                written.issues
                    .single()
                    .message
                    .contains("'fill'"),
                written.issues.toString(),
            )
        }
    }

    @Test
    fun `an empty data key is reported and left out`() {
        val written = writeChecked(rectDoc().set("r", Attributes.Data, persistentMapOf("" to "1")))
        assertFalse("data-" in written.svg, written.svg)
        assertEquals(1, written.issues.size, written.issues.toString())
    }
}
