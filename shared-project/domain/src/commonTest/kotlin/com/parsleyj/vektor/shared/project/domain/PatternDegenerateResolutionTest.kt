package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.paint.ResolvedPaint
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
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(),
                    ),
            )
        val resolution = resolvePat(doc = doc, refId = "nope")
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(expected = ResolvedPaint.None, actual = paint, message = "missing url(#nope) must resolve to None")
        assertEquals(
            expected = 1,
            actual = issues.count { it.severity == Severity.Warning },
            message = "missing url ref must emit exactly one Warning",
        )
    }

    @Test
    fun `pattern with zero width resolves to None with a Warning`() {
        val doc =
            docWithPattern(
                width = Length(value = 0f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(expected = ResolvedPaint.None, actual = paint, message = "zero width must resolve to None")
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message = "zero width must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    @Test
    fun `pattern with zero height resolves to None with a Warning`() {
        val doc =
            docWithPattern(
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 0f, unit = LengthUnit.USER),
            )
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(expected = ResolvedPaint.None, actual = paint, message = "zero height must resolve to None")
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message = "zero height must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    /** @covers SVG11.13.3.08 */
    @Test
    fun `pattern with null width resolves to None with a Warning`() {
        // null width (unset, no href fallback) = empty pattern
        val doc =
            docWithPattern(
                width = null,
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(expected = ResolvedPaint.None, actual = paint, message = "absent width must resolve to None")
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message = "absent width must emit a Warning. FAILS at scaffold: stub returns None without Warning.",
        )
    }

    // =========================================================================
    // 8. SINGULAR patternTransform → None + Warning
    // =========================================================================

    @Test
    fun `singular patternTransform resolves to None with a Warning`() {
        val singular = Affine(a = 0f, b = 0f, c = 0f, d = 0f, e = 0f, f = 0f)
        val doc =
            docWithPattern(
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternTransform = singular,
            )
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertEquals(
            expected = ResolvedPaint.None,
            actual = paint,
            message = "singular patternTransform must resolve to None",
        )
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message =
                "singular patternTransform must emit a Warning. " +
                    "FAILS at scaffold: stub returns None without Warning.",
        )
    }

    @Test
    fun `patternTransform that flattens the tile resolves to None in any box`() {
        val flattening =
            listOf(
                Affine(a = 1f, b = 3f, c = 2f, d = 6f, e = 0f, f = 0f),
                Affine(a = .7f, b = .3f, c = 1.4f, d = .6f, e = 3f, f = 5f),
                Affine.scale(sx = 0f, sy = 1f),
                Affine.scale(sx = 1f, sy = 0f),
            )
        for (patternTransform in flattening) {
            val resolution =
                resolvePat(
                    doc = boxTileDoc(patternTransform = patternTransform),
                    bounds = Rect(x = 33.3f, y = 50.7f, width = 77.7f, height = 51.1f),
                )
            assertEquals(expected = ResolvedPaint.None, actual = resolution.paint, message = "$patternTransform")
            assertEquals(
                expected = 1,
                actual =
                    resolution.issues.count {
                        it.severity == Severity.Warning
                    },
                message = "$patternTransform",
            )
        }
    }

    @Test
    fun `bounding box units on a box without width or height resolve to None`() {
        for (bounds in listOf(
            Rect(x = 10f, y = 20f, width = 0f, height = 30f),
            Rect(x = 10f, y = 20f, width = 40f, height = 0f),
        )) {
            assertEquals(
                expected = ResolvedPaint.None,
                actual = resolvePat(doc = boxTileDoc(patternTransform = Affine.identity()), bounds = bounds).paint,
                message = "$bounds",
            )
        }
    }
}

private fun boxTileDoc(patternTransform: Affine): SvgDocument =
    docWithPattern(
        x = Length(value = .1f, unit = LengthUnit.USER),
        y = Length(value = .2f, unit = LengthUnit.USER),
        width = Length(value = .25f, unit = LengthUnit.USER),
        height = Length(value = .6f, unit = LengthUnit.USER),
        patternTransform = patternTransform,
    )
