package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBaselineShift
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `baseline-shift` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgBaselineShift] (unit level).
 * - End-to-end round-trip through [parse] for the presentation attribute
 *   and `style=""` override, mirroring [LetterSpacingParseTest].
 *
 * `"inherit"` → null is a known limitation: `baseline-shift` is NOT
 * inherited, so explicit-inherit on a non-inherited property is treated
 * as unset (no special handling in the styleProp plumbing).
 */
class BaselineShiftParseTest {
    // =========================================================================
    // parseSvgBaselineShift — pure coercion unit tests
    // =========================================================================

    @Test
    fun `baseline keyword maps to Baseline`() {
        val result = parseSvgBaselineShift(raw = "baseline")
        assertIs<BaselineShift.Baseline>(
            value = result,
            message = "\"baseline\" must coerce to BaselineShift.Baseline; got $result",
        )
    }

    @Test
    fun `sub keyword maps to Sub`() {
        val result = parseSvgBaselineShift(raw = "sub")
        assertIs<BaselineShift.Sub>(
            value = result,
            message = "\"sub\" must coerce to BaselineShift.Sub; got $result",
        )
    }

    @Test
    fun `super keyword maps to Super`() {
        val result = parseSvgBaselineShift(raw = "super")
        assertIs<BaselineShift.Super>(
            value = result,
            message = "\"super\" must coerce to BaselineShift.Super; got $result",
        )
    }

    @Test
    fun `Super keyword is case-insensitive - capital S maps to Super`() {
        val result = parseSvgBaselineShift(raw = "Super")
        assertIs<BaselineShift.Super>(
            value = result,
            message = "\"Super\" (capital S) must coerce to BaselineShift.Super (case-insensitive); got $result",
        )
    }

    @Test
    fun `BASELINE keyword is case-insensitive`() {
        val result = parseSvgBaselineShift(raw = "BASELINE")
        assertIs<BaselineShift.Baseline>(
            value = result,
            message = "\"BASELINE\" must coerce to BaselineShift.Baseline (case-insensitive); got $result",
        )
    }

    @Test
    fun `bare positive integer maps to Length in user units`() {
        val result = parseSvgBaselineShift(raw = "5")
        assertIs<BaselineShift.Length>(
            value = result,
            message = "\"5\" (unitless) must coerce to BaselineShift.Length; got $result",
        )
        assertEquals(
            expected = 5f,
            actual = result.userUnits,
            message = "\"5\" must yield Length(userUnits=5f); got ${result.userUnits}",
        )
    }

    @Test
    fun `bare negative integer maps to Length with negative user units`() {
        val result = parseSvgBaselineShift(raw = "-10")
        assertIs<BaselineShift.Length>(
            value = result,
            message = "\"-10\" must coerce to BaselineShift.Length; got $result",
        )
        assertEquals(
            expected = -10f,
            actual = result.userUnits,
            message = "\"-10\" must yield Length(userUnits=-10f); got ${result.userUnits}",
        )
    }

    @Test
    fun `2mm maps to Length approximately 7 point 56 user units`() {
        // 2mm at CSS 96 dpi = 2 × 96 / 25.4 ≈ 7.559 user units.
        val result = parseSvgBaselineShift(raw = "2mm")
        assertIs<BaselineShift.Length>(
            value = result,
            message = "\"2mm\" must coerce to BaselineShift.Length; got $result",
        )
        val expected = 2f * 96f / 25.4f // ≈ 7.559
        assertEquals(
            expected = expected,
            actual = result.userUnits,
            absoluteTolerance = 0.02f,
            message = "\"2mm\" must yield Length(userUnits≈${expected}f); got ${result.userUnits}",
        )
    }

    @Test
    fun `50 percent maps to Percentage with fraction 0 point 5`() {
        val result = parseSvgBaselineShift(raw = "50%")
        assertIs<BaselineShift.Percentage>(
            value = result,
            message = "\"50%\" must coerce to BaselineShift.Percentage; got $result",
        )
        assertEquals(
            expected = 0.5f,
            actual = result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"50%\" must yield Percentage(fraction=0.5f); got ${result.fraction}",
        )
    }

    @Test
    fun `negative 25 percent maps to Percentage with fraction negative 0 point 25`() {
        val result = parseSvgBaselineShift(raw = "-25%")
        assertIs<BaselineShift.Percentage>(
            value = result,
            message = "\"-25%\" must coerce to BaselineShift.Percentage; got $result",
        )
        assertEquals(
            expected = -0.25f,
            actual = result.fraction,
            absoluteTolerance = 0.001f,
            message = "\"-25%\" must yield Percentage(fraction=-0.25f); got ${result.fraction}",
        )
    }

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgBaselineShift(raw = "qwe")
        assertNull(
            actual = result,
            message = "\"qwe\" is not a valid baseline-shift value; must return null; got $result",
        )
    }

    @Test
    fun `inherit returns null - non-inherited property has no inherit plumbing`() {
        // baseline-shift is NOT inherited. The styleProp plumbing has no
        // special "inherit" path for non-inherited props, so "inherit"
        // is treated the same as an unrecognised token — returns null (unset).
        val result = parseSvgBaselineShift(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" on a non-inherited property must return null (known limitation); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `baseline-shift presentation attribute super on text element is parsed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" baseline-shift="super">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertIs<BaselineShift.Super>(
                value = style.baselineShift,
                message =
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
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0" style="baseline-shift:super">Hi</text></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertIs<BaselineShift.Super>(
                value = style.baselineShift,
                message =
                    "style=\"baseline-shift:super\" must parse to BaselineShift.Super; " +
                        "got ${style.baselineShift}",
            )
        }
}
