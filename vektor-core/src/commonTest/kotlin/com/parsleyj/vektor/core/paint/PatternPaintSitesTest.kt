package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.replace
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
 * (plus the renderTree E2E smoke): the same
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style =
                    Style(
                        fill = Paint.Ref(id = "pat"),
                        stroke = Paint.Ref(id = "pat"),
                        strokeWidth = 2f,
                    ),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                        children = persistentListOf(pat, refRect),
                    ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(document = doc, onIssue = { issues += it })

        assertTrue(actual = issues.isEmpty(), message = "no issues expected; got $issues")
        val root = asContainer(node = renderables.single())
        val leaf = asPathLike(node = root.children.single())

        assertIs<ResolvedPaint.Pattern>(
            value = leaf.fill,
            message =
                "fill=url(#pat) must resolve to Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
        )
        val stroke = leaf.stroke.let { assertNotNull(actual = it, message = "stroke must be non-null") }
        assertIs<ResolvedPaint.Pattern>(
            value = stroke.paint,
            message =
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style =
                    Style(
                        fill = Paint.Ref(id = "pat"),
                        stroke = Paint.Ref(id = "pat"),
                        strokeWidth = 2f,
                    ),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                        children = persistentListOf(pat, refRect),
                    ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(document = doc, onIssue = { issues += it })
        val root = asContainer(node = renderables.single())
        val leaf = asPathLike(node = root.children.single())

        val fillPat = assertIs<ResolvedPaint.Pattern>(value = leaf.fill)
        val strokePat = assertIs<ResolvedPaint.Pattern>(value = leaf.stroke.let { assertNotNull(actual = it) }.paint)
        assertEquals(
            expected = fillPat.tile.size,
            actual = strokePat.tile.size,
            message =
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
                style = Style(fill = Paint.Ref(id = "inner")),
            )
        val innerPat =
            Build.pattern(
                id = "inner",
                tile = persistentListOf(innerTileRect),
                width = Length(value = 5f, unit = LengthUnit.USER),
                height = Length(value = 5f, unit = LengthUnit.USER),
            )
        val outerPat =
            Build.pattern(
                id = "outer",
                tile = persistentListOf(innerTileChild),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 10f,
                y = 20f,
                width = 40f,
                height = 30f,
                style = Style(fill = Paint.Ref(id = "outer")),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                        children = persistentListOf(innerPat, outerPat, refRect),
                    ),
            )
        val resolution = resolvePat(doc = doc, refId = "outer")
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(actual = issues.isEmpty(), message = "nested non-cyclic pattern must not warn; got $issues")
        val outerPattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message =
                    "outer fill must resolve to Pattern. " +
                        "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            expected = 1,
            actual = outerPattern.tile.size,
            message = "outer tile must have 1 projected Renderable.",
        )
        val innerLeaf = asPathLike(node = outerPattern.tile.single())
        assertIs<ResolvedPaint.Pattern>(
            value = innerLeaf.fill,
            message = "inner tile rect filled with url(#inner) must carry nested Pattern.",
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
                style = Style(fill = Paint.Ref(id = "pat")),
            )

        val doc =
            Build
                .document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                        // Place the pattern via the defs block; defs {} uses a
                        // ContainerScope whose .children list is internal.
                        // We build the defs manually and insert it.
                    }
                }.let { baseDoc ->
                    // Swap out the root with one whose children include the pattern.
                    patternNode =
                        Build.pattern(
                            id = "pat",
                            width = Length(value = 10f, unit = LengthUnit.USER),
                            height = Length(value = 10f, unit = LengthUnit.USER),
                            patternUnits = PatternUnits.USER_SPACE_ON_USE,
                        )
                    SvgDocument.fromRoot(
                        root =
                            Build.svg(
                                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                                children = persistentListOf(patternNode, refRect),
                            ),
                    )
                }

        val paint1 = resolvePat(doc = doc).paint
        val tileRect1 =
            assertIs<ResolvedPaint.Pattern>(
                value = paint1,
                message =
                    "first projection must produce Pattern. " +
                        "FAILS at scaffold: resolvePattern stub returns None.",
            ).tileRect

        val updatedPattern =
            Build.pattern(
                id = "pat",
                width = Length(value = 20f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val mutatedDoc = doc.replace(nodeId = patternNode.nodeId, new = updatedPattern)

        val paint2 = resolvePat(doc = mutatedDoc).paint
        val tileRect2 =
            assertIs<ResolvedPaint.Pattern>(
                value = paint2,
                message =
                    "second projection must produce Pattern. " +
                        "FAILS at scaffold: resolvePattern stub returns None.",
            ).tileRect

        assertEquals(expected = 10f, actual = tileRect1.width, message = "first projection: tileRect.width must be 10")
        assertEquals(
            expected = 20f,
            actual = tileRect2.width,
            message =
                "after replacing the pattern node, tileRect.width must change to 20. " +
                    "Pins defs-epoch invalidation. " +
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val refRect =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 100f,
                height = 100f,
                style = Style(fill = Paint.Ref(id = "pat")),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(pat, refRect),
                    ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = VektorPipeline.renderTree(document = doc, onIssue = { issues += it })

        assertTrue(actual = issues.isEmpty(), message = "E2E must not warn; got $issues")
        val root = asContainer(node = renderables.single())
        val leaf = asPathLike(node = root.children.single())

        assertIs<ResolvedPaint.Pattern>(
            value = leaf.fill,
            message =
                "E2E: leaf.fill must be ResolvedPaint.Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }
}
