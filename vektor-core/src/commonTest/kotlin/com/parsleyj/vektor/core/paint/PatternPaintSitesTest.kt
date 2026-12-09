package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asPathLike
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — paint sites and document plumbing
 * (issue #71, groups 5, 6 and 9, plus the renderTree E2E smoke): the same
 * pattern on fill and stroke, nested patterns, and defs-epoch invalidation.
 *
 * Split from the original PatternResolutionTest by scenario; shared fixture
 * helpers live in PatternResolutionTestSupport.kt.
 */
class PatternPaintSitesTest {
    // =========================================================================
    // 5. Same pattern referenced by BOTH fill and stroke
    // =========================================================================

    @Test
    fun `same pattern on fill and stroke both resolve to Pattern`() {
        val tileChild = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileChild),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style =
                    Style(
                        fill = Paint.Ref("pat"),
                        stroke = Paint.Ref("pat"),
                        strokeWidth = 2f,
                    ),
            )
        val doc =
            SvgDocument.fromRoot(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(doc, onIssue = { issues += it })

        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val root = asContainer(renderables.single())
        val leaf = asPathLike(root.children.single())

        assertIs<ResolvedPaint.Pattern>(
            leaf.fill,
            "fill=url(#pat) must resolve to Pattern. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
        val stroke = leaf.stroke.let { assertNotNull(it, "stroke must be non-null") }
        assertIs<ResolvedPaint.Pattern>(
            stroke.paint,
            "stroke=url(#pat) must resolve to Pattern. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    @Test
    fun `fill and stroke Pattern resolutions have matching tile sizes - no shared mutable bleed`() {
        val tileChild = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileChild),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style =
                    Style(
                        fill = Paint.Ref("pat"),
                        stroke = Paint.Ref("pat"),
                        strokeWidth = 2f,
                    ),
            )
        val doc =
            SvgDocument.fromRoot(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(doc, onIssue = { issues += it })
        val root = asContainer(renderables.single())
        val leaf = asPathLike(root.children.single())

        val fillPat = assertIs<ResolvedPaint.Pattern>(leaf.fill)
        val strokePat = assertIs<ResolvedPaint.Pattern>(leaf.stroke.let { assertNotNull(it) }.paint)
        assertEquals(
            fillPat.tile.size,
            strokePat.tile.size,
            "fill and stroke Pattern tile sizes must match (no shared mutable bleed). " +
                "FAILS at scaffold: both resolve to None.",
        )
    }

    // =========================================================================
    // 6. NESTED PATTERN (ruling D)
    //    Inner tile Renderable carries a nested ResolvedPaint.Pattern.
    // =========================================================================

    @Test
    fun `nested non-cyclic pattern - inner tile carries nested ResolvedPaint Pattern`() {
        val innerTileRect = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val innerTileChild =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 5f,
                height = 5f,
                style = Style(fill = Paint.Ref("inner")),
            )
        val innerPat =
            Build.pattern(
                id = "inner",
                tile = persistentListOf(innerTileRect),
                width = Length(5f, LengthUnit.USER),
                height = Length(5f, LengthUnit.USER),
            )
        val outerPat =
            Build.pattern(
                id = "outer",
                tile = persistentListOf(innerTileChild),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style = Style(fill = Paint.Ref("outer")),
            )
        val doc =
            SvgDocument.fromRoot(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(innerPat, outerPat, refRect),
                ),
            )
        val resolution = resolvePat(doc, refId = "outer")
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(issues.isEmpty(), "nested non-cyclic pattern must not warn; got $issues")
        val outerPattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "outer fill must resolve to Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            1,
            outerPattern.tile.size,
            "outer tile must have 1 projected Renderable.",
        )
        val innerLeaf = asPathLike(outerPattern.tile.single())
        assertIs<ResolvedPaint.Pattern>(
            innerLeaf.fill,
            "inner tile rect filled with url(#inner) must carry nested Pattern.",
        )
    }
    // =========================================================================
    // 9. DEFS-EPOCH INVALIDATION
    //    Replace a SvgPattern node → defsEpoch bumps → tileRect changes.
    // =========================================================================

    @Test
    fun `replacing SvgPattern node changes the resolved tileRect on next projection`() {
        // We use doc.replace (which mints a new NodeId for the replacement) to
        // change the pattern's width from 10 to 20.  A new NodeId → new
        // hashCode → defsEpoch changes → the referencing rect is re-projected
        // and carries the new tileRect.
        lateinit var patternNode: SvgPattern

        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style = Style(fill = Paint.Ref("pat")),
            )

        val doc =
            Build
                .document {
                    svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                        // Place the pattern via the defs block; defs {} uses a
                        // ContainerScope whose .children list is internal.
                        // We build the defs manually and insert it.
                    }
                }.let { baseDoc ->
                    // Swap out the root with one whose children include the pattern.
                    patternNode =
                        Build.pattern(
                            id = "pat",
                            width = Length(10f, LengthUnit.USER),
                            height = Length(10f, LengthUnit.USER),
                            patternUnits = PatternUnits.USER_SPACE_ON_USE,
                        )
                    SvgDocument.fromRoot(
                        Build.svg(
                            viewBox = Rect(0f, 0f, 200f, 100f),
                            children = persistentListOf(patternNode, refRect),
                        ),
                    )
                }

        val paint1 = resolvePat(doc).paint
        val tileRect1 =
            assertIs<ResolvedPaint.Pattern>(
                paint1,
                "first projection must produce Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
            ).tileRect

        val updatedPattern =
            Build.pattern(
                id = "pat",
                width = Length(20f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val mutatedDoc = doc.replace(patternNode.nodeId, updatedPattern)

        val paint2 = resolvePat(mutatedDoc).paint
        val tileRect2 =
            assertIs<ResolvedPaint.Pattern>(
                paint2,
                "second projection must produce Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
            ).tileRect

        assertEquals(10f, tileRect1.width, "first projection: tileRect.width must be 10")
        assertEquals(
            20f,
            tileRect2.width,
            "after replacing the pattern node, tileRect.width must change to 20. " +
                "Pins defs-epoch site #12. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    // =========================================================================
    // Integration: renderTree E2E
    // =========================================================================

    @Test
    fun `renderTree E2E - leaf with pattern fill projects a Pattern paint`() {
        val tileChild = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileChild),
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 100f,
                height = 100f,
                style = Style(fill = Paint.Ref("pat")),
            )
        val doc =
            SvgDocument.fromRoot(
                Build.svg(
                    viewBox = Rect(0f, 0f, 100f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(doc, onIssue = { issues += it })

        assertTrue(issues.isEmpty(), "E2E must not warn; got $issues")
        val root = asContainer(renderables.single())
        val leaf = asPathLike(root.children.single())

        assertIs<ResolvedPaint.Pattern>(
            leaf.fill,
            "E2E: leaf.fill must be ResolvedPaint.Pattern. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }
}
