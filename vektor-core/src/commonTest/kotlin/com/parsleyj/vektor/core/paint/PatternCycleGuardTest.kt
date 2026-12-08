package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — cycle / self-reference guard
 * (issue #71, group 1): self-referencing and mutually-referencing patterns
 * must terminate and emit a cyclic Warning.
 *
 * Split from the original PatternResolutionTest by scenario; shared fixture
 * helpers live in PatternResolutionTestSupport.kt.
 */
class PatternCycleGuardTest {
    // =========================================================================
    // 1. CYCLE / SELF-REFERENCE GUARD
    // =========================================================================

    @Test
    fun `self-referencing pattern terminates and emits a cyclic Warning`() {
        // #pat tile contains a rect whose fill is url(#pat) — a direct cycle.
        // Expected: resolution terminates (no stack overflow), the outer paint
        // is still a Pattern (the inner self-fill collapses to None + Warning).
        val innerRect =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(fill = Paint.Ref("pat")),
            )
        val doc = docWithPattern(tileChildren = listOf(innerRect))
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertIs<ResolvedPaint.Pattern>(
            paint,
            "self-referencing pattern must resolve to Pattern (outer), not None. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
        assertTrue(
            issues.any { it.severity == Severity.Warning && "cyclic" in it.message },
            "resolution of the inner self-fill must emit a cyclic Warning.",
        )
    }

    @Test
    fun `mutual cycle A-to-B terminates and emits a cyclic Warning`() {
        // #a tile fills url(#b); #b tile fills url(#a) — mutual cycle.
        val innerA =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(fill = Paint.Ref("b")),
            )
        val innerB =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(fill = Paint.Ref("a")),
            )
        val patA =
            Build.pattern(
                id = "a",
                tile = persistentListOf(innerA),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val patB =
            Build.pattern(
                id = "b",
                tile = persistentListOf(innerB),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style = Style(fill = Paint.Ref("a")),
            )
        val doc =
            SvgDocument.fromRoot(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(patA, patB, refRect),
                ),
            )

        val resolution = resolvePat(doc, refId = "a")
        val paint = resolution.paint
        val issues = resolution.issues

        assertIs<ResolvedPaint.Pattern>(
            paint,
            "mutual-cycle resolution of #a must produce Pattern, not hang. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
        assertTrue(
            issues.any { it.severity == Severity.Warning && "cyclic" in it.message },
            "mutual cycle must emit a cyclic Warning.",
        )
    }
}
