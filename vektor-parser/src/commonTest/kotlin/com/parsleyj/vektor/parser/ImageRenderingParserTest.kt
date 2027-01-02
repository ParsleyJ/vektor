package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgImageRendering
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `image-rendering` attribute coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgImageRendering] (unit level): the 7 canonical
 *   keywords collapse to two modes, blank and unknown resolve to null.
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class ImageRenderingParserTest {
    // =========================================================================
    // parseSvgImageRendering — pure coercion unit tests
    // =========================================================================

    @Test
    fun `auto optimizeQuality smooth and high-quality all coerce to Smooth`() {
        for (keyword in listOf("auto", "optimizeQuality", "smooth", "high-quality")) {
            val result = parseSvgImageRendering(raw = keyword)
            assertEquals(
                expected = ImageRendering.Smooth,
                actual = result,
                message = "\"$keyword\" must coerce to ImageRendering.Smooth; got $result",
            )
        }
    }

    @Test
    fun `optimizeSpeed crisp-edges and pixelated all coerce to Pixelated`() {
        for (keyword in listOf("optimizeSpeed", "crisp-edges", "pixelated")) {
            val result = parseSvgImageRendering(raw = keyword)
            assertEquals(
                expected = ImageRendering.Pixelated,
                actual = result,
                message = "\"$keyword\" must coerce to ImageRendering.Pixelated; got $result",
            )
        }
    }

    @Test
    fun `blank input coerces to null`() {
        val result = parseSvgImageRendering(raw = "")
        assertNull(
            actual = result,
            message = "blank image-rendering must coerce to null (unset → inherits); got $result",
        )
    }

    @Test
    fun `unknown keyword coerces to null`() {
        val result = parseSvgImageRendering(raw = "bogus-value")
        assertNull(
            actual = result,
            message = "an unknown image-rendering keyword must coerce to null (unset); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute is parsed and wired onto SvgImage.style
    // =========================================================================

    @Test
    fun `image-rendering presentation attribute on image element is wired to style`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><image href="data:x" width="10" height="10" image-rendering="optimizeSpeed"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child image; issues: ${result.issues}",
            )
            val style = assertIs<SvgImage>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = ImageRendering.Pixelated,
                actual = style.imageRendering,
                message =
                    "image-rendering=\"optimizeSpeed\" presentation attribute must coerce to Pixelated " +
                        "and be wired onto SvgImage.style.imageRendering; got ${style.imageRendering}",
            )
        }

    // =========================================================================
    // End-to-end: style="" overrides presentation attribute
    // =========================================================================

    @Test
    fun `image-rendering in a style attribute overrides the presentation attribute`() =
        runTest {
            // presentation attribute: image-rendering="optimizeQuality" (would coerce to Smooth)
            // style="" declaration: image-rendering:pixelated (wins, per CSS cascade)
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><image href="data:x" width="10" height="10" """ +
                            """image-rendering="optimizeQuality" style="image-rendering:pixelated"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child image; issues: ${result.issues}",
            )
            val style = assertIs<SvgImage>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = ImageRendering.Pixelated,
                actual = style.imageRendering,
                message =
                    "style=\"image-rendering:pixelated\" must win over image-rendering=\"optimizeQuality\" " +
                        "presentation attribute; got ${style.imageRendering}",
            )
        }
}
