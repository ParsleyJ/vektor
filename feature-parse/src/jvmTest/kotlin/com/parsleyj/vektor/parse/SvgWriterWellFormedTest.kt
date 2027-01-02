package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.SvgWriteResult
import com.parsleyj.vektor.write.writeSvg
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

private fun rectDoc(): SvgDocument =
    runBlocking {
        VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1"/></svg>""").doc
    }

private fun writeChecked(doc: SvgDocument): SvgWriteResult = writeSvg(doc = doc).also { assertWellFormed(svg = it.svg) }

/** ADR-0027 §2: whatever the edit API puts in the model, the output is strictly well-formed. */
class SvgWriterWellFormedTest {
    @Test
    fun `non-ASCII data keys are reported and left out`() {
        for (key in listOf("a×b", "a　b", "a→b", "ab")) {
            val written =
                writeChecked(doc = rectDoc().set(svgId = "r", attr = Attributes.data(name = key), value = "1"))
            assertFalse(actual = "data-a" in written.svg, message = written.svg)
            assertEquals(expected = 1, actual = written.issues.size, message = "$key: ${written.issues}")
        }
    }

    @Test
    fun `a lone surrogate in a data value is replaced and reported`() {
        val written =
            writeChecked(doc = rectDoc().set(svgId = "r", attr = Attributes.data(name = "q"), value = "x\uD800y"))
        assertTrue(actual = "x�y" in written.svg, message = written.svg)
        assertEquals(expected = 1, actual = written.issues.size, message = written.issues.toString())
    }

    @Test
    fun `a valid surrogate pair is kept`() {
        val written = writeChecked(doc = rectDoc().set(svgId = "r", attr = Attributes.data(name = "q"), value = "x😀y"))
        assertTrue(actual = "x😀y" in written.svg, message = written.svg)
        assertEquals(expected = emptyList(), actual = written.issues)
    }

    @Test
    fun `a lone surrogate in title text is replaced and reported`() {
        val doc = runBlocking { VektorParser.parse(xml = "<svg><title>a\uDC00b</title></svg>").doc }
        val written = writeChecked(doc = doc)
        assertTrue(actual = "a�b" in written.svg, message = written.svg)
        assertEquals(expected = 1, actual = written.issues.size, message = written.issues.toString())
    }

    @Test
    fun `NaN as an id and a reference round-trips with no issue`() {
        val doc =
            runBlocking {
                VektorParser
                    .parse(
                        xml =
                            """<svg><linearGradient id="NaN"><stop offset="0" stop-color="red"/></linearGradient>""" +
                                """<rect width="1" height="1" fill="url(#NaN)"/></svg>""",
                    ).doc
            }
        val written = writeChecked(doc = doc)
        assertEquals(expected = emptyList(), actual = written.issues)
        assertEquals(
            expected = doc.structure(),
            actual = runBlocking { VektorParser.parse(xml = written.svg).doc }.structure(),
        )
    }

    @Test
    fun `a NaN number is dropped and reported`() {
        val doc = rectDoc().set(svgId = "r", attr = Attributes.Style, value = Style(strokeWidth = Float.NaN))
        val written = writeChecked(doc = doc)
        assertFalse(actual = "stroke-width" in written.svg, message = written.svg)
        assertTrue(
            actual =
                written.issues
                    .single()
                    .message
                    .contains(other = "'stroke-width'"),
            message = written.issues.toString(),
        )
    }

    @Test
    fun `a NaN colour channel is dropped and reported`() {
        for (c in listOf(
            Color.Resolved(r = Float.NaN, g = 0f, b = 0f, a = 1f),
            Color.Resolved(r = 0f, g = 0f, b = 0f, a = Float.NaN),
        )) {
            val written =
                writeChecked(
                    doc =
                        rectDoc().set(
                            svgId = "r",
                            attr = Attributes.Style,
                            value = Style(fill = Paint.Solid(color = c)),
                        ),
                )
            assertFalse(actual = "fill" in written.svg, message = written.svg)
            assertTrue(
                actual =
                    written.issues
                        .single()
                        .message
                        .contains(other = "'fill'"),
                message = written.issues.toString(),
            )
        }
    }

    @Test
    fun `an empty data key is reported and left out`() {
        val written =
            writeChecked(
                doc =
                    rectDoc().set(
                        svgId = "r",
                        attr = Attributes.Data,
                        value =
                            persistentMapOf("" to "1"),
                    ),
            )
        assertFalse(actual = "data-" in written.svg, message = written.svg)
        assertEquals(expected = 1, actual = written.issues.size, message = written.issues.toString())
    }
}
