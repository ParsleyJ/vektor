package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgBaselineShift
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `baseline-shift` coercion (TXT-4).
 *
 * Covers:
 * - Pure coercion via [parseSvgBaselineShift] (unit level).
 * - End-to-end round-trip through [parse] for the presentation attribute
 *   and `style=""` override, mirroring [LetterSpacingParseTest].
 *
 * RED until issue #191 GREEN implements the real [parseSvgBaselineShift].
 * The stub always returns `null`, so every test that asserts a non-null
 * value fails for the right reason ("received null instead of expected
 * value"). The two end-to-end tests fail because the parsed
 * `SvgText.style.baselineShift` stays `null` instead of the expected
 * [BaselineShift.Super].
 *
 * `"inherit"` → null is a known v1 limitation: `baseline-shift` is NOT
 * inherited, so explicit-inherit on a non-inherited property is treated
 * as unset (no special handling in the styleProp plumbing for v1).
 */
class BaselineShiftParseTest {
    // =========================================================================
    // parseSvgBaselineShift — pure coercion unit tests
    // =========================================================================

    @Test
    fun `baseline keyword maps to Baseline`() {
        val result = parseSvgBaselineShift("baseline")
        assertIs<BaselineShift.Baseline>(
            result,
            "\"baseline\" must coerce to BaselineShift.Baseline; got $result",
        )
    }

    @Test
    fun `sub keyword maps to Sub`() {
        val result = parseSvgBaselineShift("sub")
        assertIs<BaselineShift.Sub>(
            result,
            "\"sub\" must coerce to BaselineShift.Sub; got $result",
        )
    }

    @Test
    fun `super keyword maps to Super`() {
        val result = parseSvgBaselineShift("super")
        assertIs<BaselineShift.Super>(
            result,
            "\"super\" must coerce to BaselineShift.Super; got $result",
        )
    }

    @Test
    fun `Super keyword is case-insensitive - capital S maps to Super`() {
        val result = parseSvgBaselineShift("Super")
        assertIs<BaselineShift.Super>(
            result,
            "\"Super\" (capital S) must coerce to BaselineShift.Super (case-insensitive); got $result",
        )
    }

    @Test
    fun `BASELINE keyword is case-insensitive`() {
        val result = parseSvgBaselineShift("BASELINE")
        assertIs<BaselineShift.Baseline>(
            result,
            "\"BASELINE\" must coerce to BaselineShift.Baseline (case-insensitive); got $result",
        )
    }

    @Test
    fun `bare positive integer maps to Length in user units`() {
        val result = parseSvgBaselineShift("5")
        assertIs<BaselineShift.Length>(
            result,
            "\"5\" (unitless) must coerce to BaselineShift.Length; got $result",
        )
        assertEquals(
            5f,
            result.userUnits,
            "\"5\" must yield Length(userUnits=5f); got ${result.userUnits}",
        )
    }

    @Test
    fun `bare negative integer maps to Length with negative user units`() {
        val result = parseSvgBaselineShift("-10")
        assertIs<BaselineShift.Length>(
            result,
            "\"-10\" must coerce to BaselineShift.Length; got $result",
        )
        assertEquals(
            -10f,
            result.userUnits,
            "\"-10\" must yield Length(userUnits=-10f); got ${result.userUnits}",
        )
    }

    @Test
    fun `2mm maps to Length approximately 7 point 56 user units`() {
        // 2mm at CSS 96 dpi = 2 × 96 / 25.4 ≈ 7.559 user units.
        val result = parseSvgBaselineShift("2mm")
        assertIs<BaselineShift.Length>(
            result,
            "\"2mm\" must coerce to BaselineShift.Length; got $result",
        )
        val expected = 2f * 96f / 25.4f // ≈ 7.559
        assertEquals(
            expected,
            result.userUnits,
            absoluteTolerance = 0.02f,
            message = "\"2mm\" must yield Length(userUnits≈${expected}f); got ${result.userUnits}",
        )
    }

    @Test
    fun `50 percent maps to Percentage with fraction 0 point 5`() {
        val result = parseSvgBaselineShift("50%")
        assertIs<BaselineShift.Percentage>(
            result,
            "\"50%\" must coerce to BaselineShift.Percentage; got $result",
        )
        assertEquals(
            0.5f,
            result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"50%\" must yield Percentage(fraction=0.5f); got ${result.fraction}",
        )
    }

    @Test
    fun `negative 25 percent maps to Percentage with fraction negative 0 point 25`() {
        val result = parseSvgBaselineShift("-25%")
        assertIs<BaselineShift.Percentage>(
            result,
            "\"-25%\" must coerce to BaselineShift.Percentage; got $result",
        )
        assertEquals(
            -0.25f,
            result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"-25%\" must yield Percentage(fraction=-0.25f); got ${result.fraction}",
        )
    }

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgBaselineShift("qwe")
        assertNull(result, "\"qwe\" is not a valid baseline-shift value; must return null; got $result")
    }

    @Test
    fun `inherit returns null - non-inherited property has no inherit plumbing in v1`() {
        // baseline-shift is NOT inherited. The styleProp plumbing has no
        // special "inherit" path for non-inherited props in v1, so "inherit"
        // is treated the same as an unrecognised token — returns null (unset).
        val result = parseSvgBaselineShift("inherit")
        assertNull(
            result,
            "\"inherit\" on a non-inherited property must return null (v1 known limitation); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `baseline-shift presentation attribute super on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" baseline-shift="super">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertIs<BaselineShift.Super>(
                style.baselineShift,
                "presentation attribute baseline-shift=\"super\" must parse to BaselineShift.Super; " +
                    "got ${style.baselineShift}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `baseline-shift in style attribute super on text element is parsed`() =
        runTest {
            val result =
                parse(
                    """<svg><text x="0" y="0" style="baseline-shift:super">Hi</text></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertIs<BaselineShift.Super>(
                style.baselineShift,
                "style=\"baseline-shift:super\" must parse to BaselineShift.Super; " +
                    "got ${style.baselineShift}",
            )
        }
}
