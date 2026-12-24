package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.ResolvedPaint
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — degenerate inputs: missing refs,
 * zero/absent tile sizes, and singular `patternTransform`s all
 * resolve to None with a Warning.
 *
 * Split from the original PatternResolutionTest by scenario; shared fixture
 * helpers live in PatternResolutionTestSupport.kt.
 */
class PatternDegenerateResolutionTest {
    // =========================================================================
    // 7. MISSING REF + ZERO/ABSENT SIZE
    // =========================================================================

    @Test
    fun `missing url ref resolves to None with a Warning`() {
        val doc = SvgDocument.fromRoot(Build.svg(viewBox = Rect(0f, 0f, 100f, 100f), children = persistentListOf()))
        val resolution = resolvePat(doc, refId = "nope")
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(ResolvedPaint.None, paint, "missing url(#nope) must resolve to None")
        assertEquals(
            1,
            issues.count { it.severity == Severity.Warning },
            "missing url ref must emit exactly one Warning",
        )
    }

    @Test
    fun `pattern with zero width resolves to None with a Warning`() {
        val doc =
            docWithPattern(
                width = Length(0f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(ResolvedPaint.None, paint, "zero width must resolve to None")
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "zero width must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    @Test
    fun `pattern with zero height resolves to None with a Warning`() {
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(0f, LengthUnit.USER),
            )
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(ResolvedPaint.None, paint, "zero height must resolve to None")
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "zero height must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    /** @covers SVG11.13.3.08 */
    @Test
    fun `pattern with null width resolves to None with a Warning`() {
        // null width (unset, no href fallback) = empty pattern
        val doc =
            docWithPattern(
                width = null,
                height = Length(10f, LengthUnit.USER),
            )
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(ResolvedPaint.None, paint, "absent width must resolve to None")
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "absent width must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    // =========================================================================
    // 8. SINGULAR patternTransform → None + Warning
    // =========================================================================

    @Test
    fun `singular patternTransform resolves to None with a Warning`() {
        val singular = Affine(0f, 0f, 0f, 0f, 0f, 0f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternTransform = singular,
            )
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(
            ResolvedPaint.None,
            paint,
            "singular patternTransform must resolve to None",
        )
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "singular patternTransform must emit a Warning. " +
                "FAILS at scaffold: stub returns None without Warning.",
        )
    }

    @Test
    fun `patternTransform that flattens the tile resolves to None in any box`() {
        val flattening =
            listOf(
                Affine(1f, 3f, 2f, 6f, 0f, 0f),
                Affine(.7f, .3f, 1.4f, .6f, 3f, 5f),
                Affine.scale(0f, 1f),
                Affine.scale(1f, 0f),
            )
        for (patternTransform in flattening) {
            val resolution = resolvePat(boxTileDoc(patternTransform), bounds = Rect(33.3f, 50.7f, 77.7f, 51.1f))
            assertEquals(ResolvedPaint.None, resolution.paint, "$patternTransform")
            assertEquals(1, resolution.issues.count { it.severity == Severity.Warning }, "$patternTransform")
        }
    }

    @Test
    fun `bounding box units on a box without width or height resolve to None`() {
        for (bounds in listOf(Rect(10f, 20f, 0f, 30f), Rect(10f, 20f, 40f, 0f))) {
            assertEquals(ResolvedPaint.None, resolvePat(boxTileDoc(Affine.identity()), bounds = bounds).paint, "$bounds")
        }
    }
}

private fun boxTileDoc(patternTransform: Affine): SvgDocument =
    docWithPattern(
        x = Length(.1f, LengthUnit.USER),
        y = Length(.2f, LengthUnit.USER),
        width = Length(.25f, LengthUnit.USER),
        height = Length(.6f, LengthUnit.USER),
        patternTransform = patternTransform,
    )
