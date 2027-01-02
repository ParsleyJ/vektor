package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — cycle / self-reference guard:
 * self-referencing and mutually-referencing patterns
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
                style = Style(fill = Paint.Ref(id = "pat")),
            )
        val doc = docWithPattern(tileChildren = listOf(element = innerRect))
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertIs<ResolvedPaint.Pattern>(
            value = paint,
            message =
                "self-referencing pattern must resolve to Pattern (outer), not None. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
        )
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning && "cyclic" in it.message },
            message = "resolution of the inner self-fill must emit a cyclic Warning.",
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
                style = Style(fill = Paint.Ref(id = "b")),
            )
        val innerB =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(fill = Paint.Ref(id = "a")),
            )
        val patA =
            Build.pattern(
                id = "a",
                tile = persistentListOf(innerA),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val patB =
            Build.pattern(
                id = "b",
                tile = persistentListOf(innerB),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style = Style(fill = Paint.Ref(id = "a")),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                        children = persistentListOf(patA, patB, refRect),
                    ),
            )

        val resolution = resolvePat(doc = doc, refId = "a")
        val paint = resolution.paint
        val issues = resolution.issues

        assertIs<ResolvedPaint.Pattern>(
            value = paint,
            message =
                "mutual-cycle resolution of #a must produce Pattern, not hang. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
        )
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning && "cyclic" in it.message },
            message = "mutual cycle must emit a cyclic Warning.",
        )
    }
}
