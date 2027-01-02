package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMixBlendMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `mix-blend-mode` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgMixBlendMode] for all 16 CSS keywords.
 * - Case-insensitivity.
 * - Rejection of non-blend keywords (null).
 * - End-to-end CSS-only gating: the property must NOT be parsed from a
 *   bare presentation attribute (`mix-blend-mode="overlay"` is ignored),
 *   but MUST be parsed from a `style=""` declaration.
 */
class MixBlendModeCoercionTest {
    // =========================================================================
    // parseSvgMixBlendMode — all 16 keywords
    // =========================================================================

    @Test
    fun `normal maps to Normal`() {
        val result = parseSvgMixBlendMode(raw = "normal")
        assertEquals(
            expected = BlendMode.Normal,
            actual = result,
            message = "\"normal\" must coerce to BlendMode.Normal; got $result",
        )
    }

    @Test
    fun `multiply maps to Multiply`() {
        val result = parseSvgMixBlendMode(raw = "multiply")
        assertEquals(
            expected = BlendMode.Multiply,
            actual = result,
            message = "\"multiply\" must coerce to BlendMode.Multiply; got $result",
        )
    }

    @Test
    fun `screen maps to Screen`() {
        val result = parseSvgMixBlendMode(raw = "screen")
        assertEquals(
            expected = BlendMode.Screen,
            actual = result,
            message = "\"screen\" must coerce to BlendMode.Screen; got $result",
        )
    }

    @Test
    fun `overlay maps to Overlay`() {
        val result = parseSvgMixBlendMode(raw = "overlay")
        assertEquals(
            expected = BlendMode.Overlay,
            actual = result,
            message = "\"overlay\" must coerce to BlendMode.Overlay; got $result",
        )
    }

    @Test
    fun `darken maps to Darken`() {
        val result = parseSvgMixBlendMode(raw = "darken")
        assertEquals(
            expected = BlendMode.Darken,
            actual = result,
            message = "\"darken\" must coerce to BlendMode.Darken; got $result",
        )
    }

    @Test
    fun `lighten maps to Lighten`() {
        val result = parseSvgMixBlendMode(raw = "lighten")
        assertEquals(
            expected = BlendMode.Lighten,
            actual = result,
            message = "\"lighten\" must coerce to BlendMode.Lighten; got $result",
        )
    }

    @Test
    fun `color-dodge maps to ColorDodge`() {
        val result = parseSvgMixBlendMode(raw = "color-dodge")
        assertEquals(
            expected = BlendMode.ColorDodge,
            actual = result,
            message = "\"color-dodge\" must coerce to BlendMode.ColorDodge; got $result",
        )
    }

    @Test
    fun `color-burn maps to ColorBurn`() {
        val result = parseSvgMixBlendMode(raw = "color-burn")
        assertEquals(
            expected = BlendMode.ColorBurn,
            actual = result,
            message = "\"color-burn\" must coerce to BlendMode.ColorBurn; got $result",
        )
    }

    @Test
    fun `hard-light maps to HardLight`() {
        val result = parseSvgMixBlendMode(raw = "hard-light")
        assertEquals(
            expected = BlendMode.HardLight,
            actual = result,
            message = "\"hard-light\" must coerce to BlendMode.HardLight; got $result",
        )
    }

    @Test
    fun `soft-light maps to SoftLight`() {
        val result = parseSvgMixBlendMode(raw = "soft-light")
        assertEquals(
            expected = BlendMode.SoftLight,
            actual = result,
            message = "\"soft-light\" must coerce to BlendMode.SoftLight; got $result",
        )
    }

    @Test
    fun `difference maps to Difference`() {
        val result = parseSvgMixBlendMode(raw = "difference")
        assertEquals(
            expected = BlendMode.Difference,
            actual = result,
            message = "\"difference\" must coerce to BlendMode.Difference; got $result",
        )
    }

    @Test
    fun `exclusion maps to Exclusion`() {
        val result = parseSvgMixBlendMode(raw = "exclusion")
        assertEquals(
            expected = BlendMode.Exclusion,
            actual = result,
            message = "\"exclusion\" must coerce to BlendMode.Exclusion; got $result",
        )
    }

    @Test
    fun `hue maps to Hue`() {
        val result = parseSvgMixBlendMode(raw = "hue")
        assertEquals(
            expected = BlendMode.Hue,
            actual = result,
            message = "\"hue\" must coerce to BlendMode.Hue; got $result",
        )
    }

    @Test
    fun `saturation maps to Saturation`() {
        val result = parseSvgMixBlendMode(raw = "saturation")
        assertEquals(
            expected = BlendMode.Saturation,
            actual = result,
            message = "\"saturation\" must coerce to BlendMode.Saturation; got $result",
        )
    }

    @Test
    fun `color maps to Color`() {
        val result = parseSvgMixBlendMode(raw = "color")
        assertEquals(
            expected = BlendMode.Color,
            actual = result,
            message = "\"color\" must coerce to BlendMode.Color; got $result",
        )
    }

    @Test
    fun `luminosity maps to Luminosity`() {
        val result = parseSvgMixBlendMode(raw = "luminosity")
        assertEquals(
            expected = BlendMode.Luminosity,
            actual = result,
            message = "\"luminosity\" must coerce to BlendMode.Luminosity; got $result",
        )
    }

    // =========================================================================
    // Case-insensitivity
    // =========================================================================

    @Test
    fun `MULTIPLY uppercase is case insensitive`() {
        val result = parseSvgMixBlendMode(raw = "MULTIPLY")
        assertEquals(
            expected = BlendMode.Multiply,
            actual = result,
            message = "\"MULTIPLY\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `xor is not a blend keyword so yields null`() {
        val result = parseSvgMixBlendMode(raw = "xor")
        assertNull(
            actual = result,
            message = "\"xor\" is not a valid CSS mix-blend-mode keyword and must return null; got $result",
        )
    }

    @Test
    fun `blank yields null`() {
        val result = parseSvgMixBlendMode(raw = "")
        assertNull(
            actual = result,
            message = "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgMixBlendMode(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgMixBlendMode(raw = "bogus-mode")
        assertNull(
            actual = result,
            message = "\"bogus-mode\" is not a valid keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: CSS-only gating
    // The presentation-attribute form must be IGNORED because mix-blend-mode
    // has no presentation-attribute form in SVG (cssOnly = true in the handler
    // table). The style="" form must be honoured.
    // =========================================================================

    /**
     * A bare `mix-blend-mode="overlay"` attribute is NOT a valid presentation
     * attribute for SVG.  The [StyleAttributeReader.readPresentationOnly] loop
     * skips all cssOnly handlers, so the value must never reach the coercer.
     */
    @Test
    fun `mix-blend-mode presentation attribute is ignored as it is CSS only`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" mix-blend-mode="overlay"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertNull(
                actual = style.mixBlendMode,
                message =
                    "mix-blend-mode must NOT be honoured as a presentation attribute; " +
                        "style.mixBlendMode must be null; got ${style.mixBlendMode}",
            )
        }

    /**
     * `mix-blend-mode: overlay` in a `style=""` declaration MUST be honoured.
     */
    @Test
    fun `mix-blend-mode in style attribute is honored`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="mix-blend-mode:overlay"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = BlendMode.Overlay,
                actual = style.mixBlendMode,
                message =
                    "style=\"mix-blend-mode:overlay\" must parse to BlendMode.Overlay; " +
                        "got ${style.mixBlendMode}",
            )
        }

    /**
     * A bare `isolation="isolate"` attribute is NOT a valid presentation
     * attribute for SVG (cssOnly). It must be ignored, leaving `isolation == null`.
     */
    @Test
    fun `isolation presentation attribute is ignored as it is CSS only`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="10" height="10" isolation="isolate"/></svg>""")
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertNull(
                actual = style.isolation,
                message =
                    "isolation must NOT be honoured as a presentation attribute; " +
                        "style.isolation must be null; got ${style.isolation}",
            )
        }

    /**
     * `isolation: isolate` in a `style=""` declaration MUST be honoured.
     */
    @Test
    fun `isolation in style attribute is honored`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="isolation:isolate"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = Isolation.ISOLATE,
                actual = style.isolation,
                message =
                    "style=\"isolation:isolate\" must parse to Isolation.ISOLATE; " +
                        "got ${style.isolation}",
            )
        }
}
