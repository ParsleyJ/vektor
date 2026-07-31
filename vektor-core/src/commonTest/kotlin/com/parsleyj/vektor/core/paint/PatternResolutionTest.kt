package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.resolvePaintServer
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Tests for `<pattern>` paint-server resolution (issue #71, groups 1–9):
 * cycle/self-reference guard, basic tile projection, patternUnits /
 * patternContentUnits, fill+stroke independence, nested patterns, degenerate
 * sizes, singular transforms, and defs-epoch invalidation.
 *
 * House rules:
 * - No `!!` — use `.let(::assertNotNull)`, `assertIs`, or `requireNotNull`.
 * - Sealed hierarchies: exhaustive `when`, no `else`.
 * - No local functions — all helpers are file-level `private fun`.
 */
class PatternResolutionTest {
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
        val (paint, issues) = resolvePat(doc)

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
            SvgDocument.wrap(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(patA, patB, refRect),
                ),
            )

        val (paint, issues) = resolvePat(doc, refId = "a")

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

    // =========================================================================
    // 2. BASIC TILE — fill url(#pat) with a 2-shape tile
    // =========================================================================

    @Test
    fun `fill url ref to pat with a 2-shape tile resolves to Pattern with tile size 2`() {
        val tileR = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val tileC = Build.circle(cx = 5f, cy = 5f, r = 3f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                tileChildren = listOf(tileR, tileC),
            )
        val (paint, issues) = resolvePat(doc)

        assertTrue(issues.isEmpty(), "clean pattern must not warn; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "fill=url(#pat) must resolve to ResolvedPaint.Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            2,
            pattern.tile.size,
            "projected tile must contain 2 Renderables.",
        )
    }

    /** @covers SVG11.13.3.02 */
    @Test
    fun `tile Renderable carries localBounds reflecting the child geometry`() {
        val tileChild = Build.rect(x = 1f, y = 2f, width = 4f, height = 3f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                tileChildren = listOf(tileChild),
            )
        val (paint, _) = resolvePat(doc)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(pattern.tile.single())
        assertTrue(
            tilePath.localBounds.width >= 4f && tilePath.localBounds.height >= 3f,
            "tile PathLike.localBounds must enclose the 4×3 child geometry.",
        )
    }

    @Test
    fun `tileRect reflects pattern width and height in user-space units`() {
        val doc =
            docWithPattern(
                width = Length(20f, LengthUnit.USER),
                height = Length(15f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val (paint, _) = resolvePat(doc)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(20f, pattern.tileRect.width, "tileRect.width must equal 20u")
        assertEquals(15f, pattern.tileRect.height, "tileRect.height must equal 15u")
    }

    // =========================================================================
    // 3. patternUnits: objectBoundingBox vs userSpaceOnUse
    // =========================================================================

    /** @covers SVG11.13.3.01 */
    @Test
    fun `patternUnits objectBoundingBox - transform folds the bbox map`() {
        // Default patternUnits is OBB; bounds = Rect(10,20,40,30).
        // Expected: transform == translate(10,20) * scale(40,30).
        val doc =
            docWithPattern(
                width = Length(0.25f, LengthUnit.USER),
                height = Length(0.25f, LengthUnit.USER),
                // patternUnits null → defaults to objectBoundingBox
            )
        val bounds = Rect(10f, 20f, 40f, 30f)
        val (paint, _) = resolvePat(doc, bounds = bounds)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val expectedCtm = Affine.translate(bounds.x, bounds.y) * Affine.scale(bounds.width, bounds.height)
        assertEquals(
            expectedCtm,
            pattern.transform,
            "OBB: transform must be translate(bx,by)*scale(bw,bh). " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    @Test
    fun `patternUnits objectBoundingBox - tileRect carries fraction values`() {
        val bounds = Rect(10f, 20f, 40f, 30f)
        val doc =
            docWithPattern(
                width = Length(0.5f, LengthUnit.USER),
                height = Length(0.25f, LengthUnit.USER),
            )
        val (paint, _) = resolvePat(doc, bounds = bounds)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(0.5f, pattern.tileRect.width, "OBB tileRect.width must be 0.5 fraction")
        assertEquals(0.25f, pattern.tileRect.height, "OBB tileRect.height must be 0.25 fraction")
    }

    @Test
    fun `patternUnits userSpaceOnUse - transform is just patternTransform`() {
        val translate = Affine.translate(3f, 7f)
        val doc =
            docWithPattern(
                width = Length(20f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                patternTransform = translate,
            )
        val (paint, _) = resolvePat(doc)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            translate,
            pattern.transform,
            "userSpaceOnUse: transform must equal patternTransform alone. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    // =========================================================================
    // 4. patternContentUnits objectBoundingBox → tile coords scaled into bbox
    // =========================================================================

    @Test
    fun `patternContentUnits objectBoundingBox scales tile child coords into bbox`() {
        // Tile child: rect (0,0,1,1) in OBB → maps to the full 40×30 host bbox.
        val tileChild = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)
        val bounds = Rect(10f, 20f, 40f, 30f)
        val doc =
            docWithPattern(
                width = Length(1f, LengthUnit.USER),
                height = Length(1f, LengthUnit.USER),
                patternContentUnits = PatternContentUnits.OBJECT_BOUNDING_BOX,
                tileChildren = listOf(tileChild),
            )
        val (paint, _) = resolvePat(doc, bounds = bounds)
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(pattern.tile.single())
        val mappedBounds = tilePath.ctm.apply(tilePath.localBounds)
        assertTrue(
            mappedBounds.width >= 39f,
            "OBB contentUnits: mapped width must approach bbox.w (40).",
        )
        assertTrue(
            mappedBounds.height >= 29f,
            "OBB contentUnits: mapped height must approach bbox.h (30).",
        )
    }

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
            SvgDocument.wrap(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = doc.renderTree(onIssue = { issues += it })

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
            SvgDocument.wrap(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = doc.renderTree(onIssue = { issues += it })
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
            SvgDocument.wrap(
                Build.svg(
                    viewBox = Rect(0f, 0f, 200f, 100f),
                    children = persistentListOf(innerPat, outerPat, refRect),
                ),
            )
        val (paint, issues) = resolvePat(doc, refId = "outer")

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
    // 7. MISSING REF + ZERO/ABSENT SIZE
    // =========================================================================

    @Test
    fun `missing url ref resolves to None with a Warning`() {
        val doc = SvgDocument.wrap(Build.svg(viewBox = Rect(0f, 0f, 100f, 100f), children = persistentListOf()))
        val (paint, issues) = resolvePat(doc, refId = "nope")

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
        val (paint, issues) = resolvePat(doc)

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
        val (paint, issues) = resolvePat(doc)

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
        val (paint, issues) = resolvePat(doc)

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
        val (paint, issues) = resolvePat(doc)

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
                    SvgDocument.wrap(
                        Build.svg(
                            viewBox = Rect(0f, 0f, 200f, 100f),
                            children = persistentListOf(patternNode, refRect),
                        ),
                    )
                }

        val (paint1, _) = resolvePat(doc)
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

        val (paint2, _) = resolvePat(mutatedDoc)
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
            SvgDocument.wrap(
                Build.svg(
                    viewBox = Rect(0f, 0f, 100f, 100f),
                    children = persistentListOf(pat, refRect),
                ),
            )
        val issues = mutableListOf<SvgIssue>()
        val renderables = doc.renderTree(onIssue = { issues += it })

        assertTrue(issues.isEmpty(), "E2E must not warn; got $issues")
        val root = asContainer(renderables.single())
        val leaf = asPathLike(root.children.single())

        assertIs<ResolvedPaint.Pattern>(
            leaf.fill,
            "E2E: leaf.fill must be ResolvedPaint.Pattern. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    // =========================================================================
    // 10. Tile <image> and expanded <use> in projectTileChild (STR-7 / #187)
    // =========================================================================

    @Test
    fun `pattern tile with an image child projects an image bearing renderable`() {
        // Arrange: tile = [SvgImage with Resolved href]. The image is already
        // resolved (simulating post-loadAssets state).  Construct it directly via
        // Build.image(href = ImageRef.Resolved(...)) so we bypass loadAssets.
        val stubKey = StubKeyForPatternTest(ByteArray(0))
        val tileImage =
            Build.image(
                href = ImageRef.Resolved(key = stubKey, width = 8, height = 8),
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
            )
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileImage),
            )

        val (paint, issues) = resolvePat(doc)

        // FAILS at current code: projectTileChild returns null for SvgImage,
        // so tile is empty → resolvePattern may still return Pattern but tile.size == 0.
        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "pattern with resolved image tile must project to ResolvedPaint.Pattern",
            )
        assertTrue(
            pattern.tile.isNotEmpty(),
            "projected tile must contain at least one Renderable for the image child; was empty",
        )
        // Assert that the tile contains an ImageLike (proves projectTileChild handles SvgImage).
        val hasImageLike =
            pattern.tile.any { r ->
                when (r) {
                    is ImageLike -> true

                    is PathLike,
                    is Container,
                    is TextLike,
                    is SlotMarker,
                    -> false
                }
            }
        assertTrue(
            hasImageLike,
            "tile must contain an ImageLike Renderable for the resolved <image> child; " +
                "tile was ${pattern.tile.map { it::class.simpleName }}",
        )
    }

    @Test
    fun `pattern tile image honors element opacity`() {
        // Arrange: tile = [SvgImage with opacity=0.5]. The image is pre-resolved
        // (simulating post-loadAssets state) so projectTileImage can reach it.
        // projectTileImage currently leaves ImageLike.opacity at 1f (bug: it
        // omits the resolved.opacity field that tilePath/buildTileContainer apply),
        // so this test must fail with expected=0.5 but was=1.0.
        val stubKey = StubKeyForPatternTest(ByteArray(0))
        val tileImage =
            Build.image(
                href = ImageRef.Resolved(key = stubKey, width = 8, height = 8),
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(opacity = 0.5f),
            )
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileImage),
            )

        val (paint, issues) = resolvePat(doc)

        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "pattern with opacity=0.5 image tile must resolve to ResolvedPaint.Pattern",
            )
        val imageLike =
            pattern.tile
                .firstOrNull { r ->
                    when (r) {
                        is ImageLike -> true

                        is PathLike,
                        is Container,
                        is TextLike,
                        is SlotMarker,
                        -> false
                    }
                }.let(::assertNotNull)
        // Cast is safe: the when above confirmed it is ImageLike.
        val imageLikeNode = assertIs<ImageLike>(imageLike)
        assertEquals(
            0.5f,
            imageLikeNode.opacity,
            "ImageLike.opacity must equal the element opacity (0.5f); " +
                "projectTileImage currently drops it, leaving 1f. " +
                "FAILS at current code: expected 0.5 but was 1.0",
        )
    }

    /** @covers SVG11.13.3.03, SVG11.13.3.04, SVG11.13.3.05 */
    @Test
    fun `pattern tile with an expanded shape still tiles with patternUnits userSpaceOnUse`() {
        // Arrange: tile = [SvgRect] (a use-expanded shape, already inlined).
        // After the GREEN change, ExpandUses will replace the tile SvgUse with a shape;
        // here we feed a shape directly to pin that tileRect + transform are unchanged.
        val tileRect = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileRect),
            )

        val (paint, issues) = resolvePat(doc)

        // This PASSES at current code already (shape tiles work) and must keep passing.
        // It locks: tileRect = Rect(0,0,10,10) and transform = Affine.identity().
        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "shape tile must still resolve to Pattern after the tile-use expansion lands",
            )
        assertEquals(
            Rect(0f, 0f, 10f, 10f),
            pattern.tileRect,
            "tileRect must be unchanged for userSpaceOnUse pattern",
        )
        assertEquals(
            Affine.identity(),
            pattern.transform,
            "transform must be Affine.identity() for userSpaceOnUse with no patternTransform",
        )
    }
}

// =============================================================================
// File-level private helpers (house rule: no local functions)
// =============================================================================

/**
 * Build a [SvgDocument] containing a `<pattern id="pat">` node (with
 * [tileChildren]) and a probe rect that references it via `fill="url(#pat)"`.
 * The rect occupies (10, 20, 40, 30) so OBB assertions match the [resolvePat]
 * default [bounds].
 */
private fun docWithPattern(
    width: Length? = Length(10f, LengthUnit.USER),
    height: Length? = Length(10f, LengthUnit.USER),
    x: Length? = null,
    y: Length? = null,
    patternUnits: PatternUnits? = null,
    patternContentUnits: PatternContentUnits? = null,
    patternTransform: Affine? = null,
    href: String? = null,
    id: String = "pat",
    tileChildren: List<SvgNode> = emptyList(),
): SvgDocument {
    val pat =
        Build.pattern(
            id = id,
            tile = tileChildren.toPersistentList(),
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
            href = href,
        )
    val refRect =
        Build.rect(
            x = 10f,
            y = 20f,
            width = 40f,
            height = 30f,
            style = Style(fill = Paint.Ref(id)),
        )
    return SvgDocument.wrap(
        Build.svg(
            viewBox = Rect(0f, 0f, 200f, 100f),
            children = persistentListOf(pat, refRect),
        ),
    )
}

/**
 * Resolve `url(#[refId])` from [doc] against [bounds] and collect issues.
 */
private fun resolvePat(
    doc: SvgDocument,
    refId: String = "pat",
    bounds: Rect = Rect(10f, 20f, 40f, 30f),
    alpha: Float = 1f,
    visited: Set<String> = emptySet(),
): Pair<ResolvedPaint, List<SvgIssue>> {
    val issues = mutableListOf<SvgIssue>()
    val paint =
        resolvePaintServer(
            doc = doc,
            refId = refId,
            bounds = bounds,
            alpha = alpha,
            currentColor = TestColors.BLACK,
            onIssue = { issues += it },
            visited = visited,
        )
    return paint to issues
}

/**
 * Narrow a [Renderable] to [Container] with a clear failure message.
 * Exhaustive over the sealed hierarchy — no `else`.
 */
private fun asContainer(node: Renderable): Container =
    when (node) {
        is Container -> node

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail("expected Container, got ${node::class.simpleName}")
    }

/**
 * Narrow a [Renderable] to [PathLike] with a clear failure message.
 * Exhaustive over the sealed hierarchy — no `else`.
 */
private fun asPathLike(node: Renderable): PathLike =
    when (node) {
        is PathLike -> node

        is Container,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail("expected PathLike, got ${node::class.simpleName}")
    }

/**
 * A minimal [ImageRef.CustomKey] for the tile-image projection tests —
 * distinct from StubKey in [ImageAssetsTest] to avoid any cross-test coupling.
 * Not sealed: any foreign decoder mints its own [ImageRef.CustomKey] subtype,
 * and the built-in renderer treats one it does not recognise as lenient-skip.
 */
private class StubKeyForPatternTest(
    val bytes: ByteArray,
) : ImageRef.CustomKey
