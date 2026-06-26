package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgMixBlendMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `mix-blend-mode` coercion (PAI-7 #181).
 *
 * Covers:
 * - Pure coercion via [parseSvgMixBlendMode] for all 16 CSS keywords.
 * - Case-insensitivity.
 * - Rejection of non-blend keywords (null).
 * - End-to-end CSS-only gating: the property must NOT be parsed from a
 *   bare presentation attribute (`mix-blend-mode="overlay"` is ignored),
 *   but MUST be parsed from a `style=""` declaration.
 *
 * **Why tests fail at scaffold:**
 * [parseSvgMixBlendMode] is stubbed to return `null` unconditionally, so
 * every test asserting a non-null [BlendMode] fails with
 * "expected X but got null". The CSS-only attribute-ignored guard passes
 * at scaffold (the presentation-attribute surface skips `cssOnly` handlers).
 */
class MixBlendModeCoercionTest {
    // =========================================================================
    // parseSvgMixBlendMode — all 16 keywords
    // =========================================================================

    @Test
    fun `normal maps to Normal`() {
        val result = parseSvgMixBlendMode("normal")
        assertEquals(
            BlendMode.Normal,
            result,
            "\"normal\" must coerce to BlendMode.Normal; got $result",
        )
    }

    @Test
    fun `multiply maps to Multiply`() {
        val result = parseSvgMixBlendMode("multiply")
        assertEquals(
            BlendMode.Multiply,
            result,
            "\"multiply\" must coerce to BlendMode.Multiply; got $result",
        )
    }

    @Test
    fun `screen maps to Screen`() {
        val result = parseSvgMixBlendMode("screen")
        assertEquals(
            BlendMode.Screen,
            result,
            "\"screen\" must coerce to BlendMode.Screen; got $result",
        )
    }

    @Test
    fun `overlay maps to Overlay`() {
        val result = parseSvgMixBlendMode("overlay")
        assertEquals(
            BlendMode.Overlay,
            result,
            "\"overlay\" must coerce to BlendMode.Overlay; got $result",
        )
    }

    @Test
    fun `darken maps to Darken`() {
        val result = parseSvgMixBlendMode("darken")
        assertEquals(
            BlendMode.Darken,
            result,
            "\"darken\" must coerce to BlendMode.Darken; got $result",
        )
    }

    @Test
    fun `lighten maps to Lighten`() {
        val result = parseSvgMixBlendMode("lighten")
        assertEquals(
            BlendMode.Lighten,
            result,
            "\"lighten\" must coerce to BlendMode.Lighten; got $result",
        )
    }

    @Test
    fun `color-dodge maps to ColorDodge`() {
        val result = parseSvgMixBlendMode("color-dodge")
        assertEquals(
            BlendMode.ColorDodge,
            result,
            "\"color-dodge\" must coerce to BlendMode.ColorDodge; got $result",
        )
    }

    @Test
    fun `color-burn maps to ColorBurn`() {
        val result = parseSvgMixBlendMode("color-burn")
        assertEquals(
            BlendMode.ColorBurn,
            result,
            "\"color-burn\" must coerce to BlendMode.ColorBurn; got $result",
        )
    }

    @Test
    fun `hard-light maps to HardLight`() {
        val result = parseSvgMixBlendMode("hard-light")
        assertEquals(
            BlendMode.HardLight,
            result,
            "\"hard-light\" must coerce to BlendMode.HardLight; got $result",
        )
    }

    @Test
    fun `soft-light maps to SoftLight`() {
        val result = parseSvgMixBlendMode("soft-light")
        assertEquals(
            BlendMode.SoftLight,
            result,
            "\"soft-light\" must coerce to BlendMode.SoftLight; got $result",
        )
    }

    @Test
    fun `difference maps to Difference`() {
        val result = parseSvgMixBlendMode("difference")
        assertEquals(
            BlendMode.Difference,
            result,
            "\"difference\" must coerce to BlendMode.Difference; got $result",
        )
    }

    @Test
    fun `exclusion maps to Exclusion`() {
        val result = parseSvgMixBlendMode("exclusion")
        assertEquals(
            BlendMode.Exclusion,
            result,
            "\"exclusion\" must coerce to BlendMode.Exclusion; got $result",
        )
    }

    @Test
    fun `hue maps to Hue`() {
        val result = parseSvgMixBlendMode("hue")
        assertEquals(
            BlendMode.Hue,
            result,
            "\"hue\" must coerce to BlendMode.Hue; got $result",
        )
    }

    @Test
    fun `saturation maps to Saturation`() {
        val result = parseSvgMixBlendMode("saturation")
        assertEquals(
            BlendMode.Saturation,
            result,
            "\"saturation\" must coerce to BlendMode.Saturation; got $result",
        )
    }

    @Test
    fun `color maps to Color`() {
        val result = parseSvgMixBlendMode("color")
        assertEquals(
            BlendMode.Color,
            result,
            "\"color\" must coerce to BlendMode.Color; got $result",
        )
    }

    @Test
    fun `luminosity maps to Luminosity`() {
        val result = parseSvgMixBlendMode("luminosity")
        assertEquals(
            BlendMode.Luminosity,
            result,
            "\"luminosity\" must coerce to BlendMode.Luminosity; got $result",
        )
    }

    // =========================================================================
    // Case-insensitivity
    // =========================================================================

    @Test
    fun `MULTIPLY uppercase is case insensitive`() {
        val result = parseSvgMixBlendMode("MULTIPLY")
        assertEquals(
            BlendMode.Multiply,
            result,
            "\"MULTIPLY\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection cases
    // =========================================================================

    @Test
    fun `xor is not a blend keyword so yields null`() {
        val result = parseSvgMixBlendMode("xor")
        assertNull(
            result,
            "\"xor\" is not a valid CSS mix-blend-mode keyword and must return null; got $result",
        )
    }

    @Test
    fun `blank yields null`() {
        val result = parseSvgMixBlendMode("")
        assertNull(
            result,
            "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgMixBlendMode("inherit")
        assertNull(
            result,
            "\"inherit\" must return null (non-inherited; caller unsets the field); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgMixBlendMode("bogus-mode")
        assertNull(
            result,
            "\"bogus-mode\" is not a valid keyword and must return null; got $result",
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
     *
     * GREEN-AT-SCAFFOLD: the cssOnly skip is already wired in the handler table;
     * the stub coercer never fires from the presentation-attribute path.
     * Regression guard — must stay GREEN after implementation.
     */
    @Test
    fun `mix-blend-mode presentation attribute is ignored as it is CSS only`() =
        runTest {
            val result = parse("""<svg><rect width="10" height="10" mix-blend-mode="overlay"/></svg>""")
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertNull(
                style.mixBlendMode,
                "mix-blend-mode must NOT be honoured as a presentation attribute; " +
                    "style.mixBlendMode must be null; got ${style.mixBlendMode}",
            )
        }

    /**
     * `mix-blend-mode: overlay` in a `style=""` declaration MUST be honoured.
     *
     * RED at scaffold: [parseSvgMixBlendMode] returns null so the declaration is
     * effectively ignored and `style.mixBlendMode` stays null instead of Overlay.
     */
    @Test
    fun `mix-blend-mode in style attribute is honored`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" style="mix-blend-mode:overlay"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                BlendMode.Overlay,
                style.mixBlendMode,
                "style=\"mix-blend-mode:overlay\" must parse to BlendMode.Overlay; " +
                    "got ${style.mixBlendMode}",
            )
        }

    /**
     * A bare `isolation="isolate"` attribute is NOT a valid presentation
     * attribute for SVG (cssOnly). It must be ignored, leaving `isolation == null`.
     *
     * GREEN-AT-SCAFFOLD: cssOnly skip is already wired. Regression guard.
     */
    @Test
    fun `isolation presentation attribute is ignored as it is CSS only`() =
        runTest {
            val result = parse("""<svg><rect width="10" height="10" isolation="isolate"/></svg>""")
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertNull(
                style.isolation,
                "isolation must NOT be honoured as a presentation attribute; " +
                    "style.isolation must be null; got ${style.isolation}",
            )
        }

    /**
     * `isolation: isolate` in a `style=""` declaration MUST be honoured.
     *
     * RED at scaffold: [parseSvgIsolation] returns null so the declaration is
     * effectively ignored and `style.isolation` stays null instead of ISOLATE.
     */
    @Test
    fun `isolation in style attribute is honored`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" style="isolation:isolate"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                Isolation.ISOLATE,
                style.isolation,
                "style=\"isolation:isolate\" must parse to Isolation.ISOLATE; " +
                    "got ${style.isolation}",
            )
        }
}
