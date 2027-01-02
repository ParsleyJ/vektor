package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.internal.domain.withId
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.fail

/**
 * Tests for viewport-culled projection.
 *
 * Five test groups mirror the plan's §3 specifications:
 *
 * (3.1) In-view correctness UNCHANGED — the master correctness net.
 *
 * (3.2a) Off-canvas node skipped — node B whose geometry is fully outside
 *   the viewport must NOT appear in output.
 *
 * (3.2b) Partial-overlap NOT culled — guard rule: a node straddling the
 *   edge stays.
 *
 * (3.2c) Stroke-halo NOT culled — geometry outside viewport but stroke
 *   outset crosses the boundary → keep.
 *
 * (3.3) Scroll-back correctness — using a shared cache, project
 *   with viewport A that excludes node X (X culled → null cached under
 *   bucket(A)), then project with viewport B that includes X, and assert X
 *   is present and correct. The test locks the cache-trap fix: the
 *   viewport-bucket 4th key axis must make B recompute.
 *
 * (3.4) Count surrogate benchmark — a flat N-leaf doc with a viewport
 *   covering ~10% of leaves: assert the projected-leaf count ≈ in-view
 *   count and is independent of N.
 *
 * House rules enforced throughout:
 * - No `!!`: use `.let { assertNotNull(it, ...) }` or `assertNotNull(x).let`.
 * - Sealed narrowers: exhaustive `when`, no `else`.
 * - No local functions: all helpers are file-level `private fun`.
 * - No closures over mutable `var`s.
 */
class ViewportCulledProjectionTest {
    // -------------------------------------------------------------------------
    // Test helpers — mirror IncrementalProjectionTest conventions
    // -------------------------------------------------------------------------

    /**
     * Expected number of projected leaves for both N=1000 and N=4000
     * when the viewport covers x∈[0,100) of a 1-unit-pitch flat layout.
     *
     * Leaves cx=0.5 through cx=99.5 (indices 0..99): 100 leaves.
     */
    private val expectedInViewLeafCount = 100

    @Test
    fun `in-view - null viewport and default call are equal no-arg default is null`() {
        // A doc with two circles in the viewBox.
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                circle(cx = 30f, cy = 50f, r = 10f)
                circle(cx = 70f, cy = 50f, r = 10f)
            }

        val defaultTree = VektorPipeline.renderTree(document = doc)
        val explicitNull = VektorPipeline.renderTree(document = doc, viewport = null)

        assertEquals(
            expected = defaultTree,
            actual = explicitNull,
            message = "renderTree() and renderTree(viewport = null) must produce identical output",
        )
    }

    // -------------------------------------------------------------------------
    // (3.1) In-view correctness UNCHANGED
    //
    //   - renderTree() (null viewport) == renderTree(viewport = null)   → trivially equal
    //   - renderTree(viewport = hugeRect) == renderTree()               → nothing culls
    //
    // Both are the master guard: they must stay green.
    // -------------------------------------------------------------------------

    @Test
    fun `in-view - viewport covering the whole viewBox equals null-viewport output`() {
        // viewBox is 100×100. The "huge" viewport completely covers it.
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                circle(cx = 30f, cy = 50f, r = 10f)
                circle(cx = 70f, cy = 50f, r = 10f)
            }

        // A viewport that exactly matches the viewBox: nothing can be outside it.
        val coveringViewport = Rect(x = 0f, y = 0f, width = 100f, height = 100f)

        val noViewportTree = VektorPipeline.renderTree(document = doc)
        val coveringTree = VektorPipeline.renderTree(document = doc, viewport = coveringViewport)

        assertEquals(
            expected = noViewportTree,
            actual = coveringTree,
            message =
                "a viewport that covers the whole viewBox must produce the same tree as no viewport. " +
                    "PASSES at scaffold (isCulled stub never culls).",
        )
    }

    @Test
    fun `off-canvas - leaf fully outside viewport is absent from projected output`() {
        lateinit var leafA: SvgCircle
        lateinit var leafB: SvgCircle

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                // Leaf A: centre cx=30, r=10 → geometry [20,40)×[40,60) — in viewport [0,80)×[0,100)
                leafA = circle(cx = 30f, cy = 50f, r = 10f)
                // Leaf B: centre cx=170, r=10 → geometry [160,180)×[40,60) — outside viewport on x
                leafB = circle(cx = 170f, cy = 50f, r = 10f)
            }

        // Viewport covers only the left 80 units of the 200-wide viewBox.
        val viewport = Rect(x = 0f, y = 0f, width = 80f, height = 100f)

        val projected = VektorPipeline.renderTree(document = doc, viewport = viewport)
        val nodeIds = collectPathLikeNodeIds(renderables = projected)

        assertNotNull(
            actual = nodeIds.firstOrNull { it == leafA.nodeId },
            message = "leaf A (cx=30, inside viewport) must be present in projected output",
        )

        // The core assertion: B must be absent when culling works.
        val leafBPresent = nodeIds.any { it == leafB.nodeId }
        assertEquals(
            expected = false,
            actual = leafBPresent,
            message =
                "leaf B (cx=170, fully outside viewport x=[0,80)) must NOT appear in projected output. " +
                    "FAILS now: isCulled stub always returns false, so B is projected.",
        )
    }

    // -------------------------------------------------------------------------
    // (3.2a) Off-canvas node skipped
    //
    // Fixture:
    //   viewBox = 0 0 200 100
    //   Leaf A: circle at cx=30, cy=50, r=10   → bounds [20,40)×[40,60) — INSIDE viewport [0,80)×[0,100)
    //   Leaf B: circle at cx=170, cy=50, r=10  → bounds [160,180)×[40,60) — OUTSIDE viewport [0,80)×[0,100)
    //
    // Viewport: Rect(x=0, y=0, width=80, height=100)  → covers x∈[0,80), y∈[0,100)
    // Leaf A's bounds [20,40) × [40,60) intersect viewport → kept.
    // Leaf B's bounds [160,180) × [40,60) do NOT intersect viewport [0,80) on x → culled.
    // -------------------------------------------------------------------------

    @Test
    fun `partial-overlap - leaf straddling the viewport edge is NOT culled`() {
        lateinit var leafC: SvgCircle

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                // cx=80, r=15 → geometry x∈[65,95); viewport x∈[0,80) → overlap at [65,80)
                leafC = circle(cx = 80f, cy = 50f, r = 15f)
            }

        val viewport = Rect(x = 0f, y = 0f, width = 80f, height = 100f)

        val projected = VektorPipeline.renderTree(document = doc, viewport = viewport)
        val nodeIds = collectPathLikeNodeIds(renderables = projected)

        assertNotNull(
            actual = nodeIds.firstOrNull { it == leafC.nodeId },
            message =
                "leaf C (cx=80, r=15, geometry x=[65,95)) straddles the viewport edge at x=80 " +
                    "and must NOT be culled — partial overlap means visible. " +
                    "PASSES at scaffold (no cull).",
        )
    }

    // -------------------------------------------------------------------------
    // (3.2b) Partial-overlap NOT culled — guard
    //
    // Fixture:
    //   viewBox = 0 0 200 100
    //   Leaf C: circle at cx=80, cy=50, r=15  → geometry bounds [65,95)×[35,65)
    //   Viewport: Rect(x=0, y=0, width=80, height=100) → x∈[0,80)
    //
    // Leaf C's bounds x∈[65,95) overlaps viewport x∈[0,80) (overlap at [65,80)).
    // So C straddles the edge and must NOT be culled.
    // -------------------------------------------------------------------------

    @Test
    fun `stroke-halo - leaf whose geometry is outside but stroke crosses viewport edge is NOT culled`() {
        lateinit var leafD: SvgCircle

        val strokeWidth = 20f
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                // cx=88, r=3 → geometry x∈[85,91) — fully outside viewport x∈[0,80)
                // stroke outset by strokeWidth/2=10 → stroke bounds x∈[75,101)
                // stroke bounds DO intersect viewport [0,80): overlap at [75,80) → keep
                leafD =
                    circle(
                        cx = 88f,
                        cy = 50f,
                        r = 3f,
                        style =
                            Style(
                                stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                                strokeWidth = strokeWidth,
                            ),
                    )
            }

        // Viewport covers only x∈[0,80): leaf D's geometry [85,91) is outside,
        // but its stroke bounds [75,101) straddle the edge.
        val viewport = Rect(x = 0f, y = 0f, width = 80f, height = 100f)

        val projected = VektorPipeline.renderTree(document = doc, viewport = viewport)
        val nodeIds = collectPathLikeNodeIds(renderables = projected)

        assertNotNull(
            actual = nodeIds.firstOrNull { it == leafD.nodeId },
            message =
                "leaf D (cx=88, r=3, strokeWidth=20): geometry x=[85,91) is outside viewport " +
                    "but stroke bounds x=[75,101) cross into viewport [0,80). " +
                    "The stroke-halo cull guard (plan §2.5) must keep D. " +
                    "PASSES at scaffold (no cull).",
        )
    }

    // -------------------------------------------------------------------------
    // (3.2c) Stroke-halo NOT culled — guard
    //
    // Fixture:
    //   viewBox = 0 0 200 100
    //   Leaf D: circle at cx=95, cy=50, r=5, strokeWidth=20
    //     → geometry bounds [90,100)×[45,55) — just outside viewport x∈[0,80)
    //       (geometry left edge = 90, which is > 80, so geometry is fully outside)
    //     → stroke outset by strokeWidth/2 = 10 → stroke bounds [80,110)×[35,65)
    //       → stroke left edge = 80 — exactly touching — per intersect, touching
    //         edge returns null (half-open); we need the stroke to actually cross in.
    //
    // To be safe: cx=94, r=4, strokeWidth=20 → geometry x∈[90,98) → stroke bounds
    //   x∈[80,108) → stroke left edge = 80, still touching at x=80 and intersect
    //   returns null for [0,80) ∩ [80,...).
    //
    // Let's go to cx=93, r=3, strokeWidth=20:
    //   geometry [90,96) → stroke outset by 10 → stroke bounds [80,106)×[37,63)
    //   Viewport [0,80): stroke.x=80, viewport.right=80 → maxOf(0,80)=80, minOf(80,80)=80
    //   → r<=l → null (touching, not overlapping).
    //
    // Need the stroke to actually cross the boundary: cx=88, r=3, strokeWidth=20
    //   → geometry [85,91)×[47,53) — geometry fully outside viewport x∈[0,80)
    //   → stroke outset by 10 → stroke bounds [75,101)×[37,63)
    //   → intersect with [0,80): l=max(0,75)=75, r=min(80,101)=80 → r>l → overlap!
    //
    // So with cx=88, r=3, strokeWidth=20:
    //   - geometry [85,91) is entirely outside viewport [0,80) → naive geometry cull would skip D
    //   - stroke bounds [75,101) DO intersect viewport [0,80) → D must NOT be culled
    //
    // Guard: the stroke-halo cull rule (plan §2.5) must keep D.
    // -------------------------------------------------------------------------

    @Test
    fun `scroll-back - node culled in viewport A is correctly projected in viewport B same cache`() {
        lateinit var nodeX: SvgCircle
        lateinit var nodeY: SvgCircle // a stable "always visible" anchor

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                // Node Y: always in the left viewport — anchor for "output is non-empty"
                nodeY = circle(cx = 30f, cy = 50f, r = 10f)
                // Node X: cx=150, r=10 → geometry [140,160)×[40,60)
                nodeX = circle(cx = 150f, cy = 50f, r = 10f)
            }

        val cache = ProjectionCache()

        // Step 1: viewport A covers x∈[0,80) — excludes node X at [140,160).
        val viewportA = Rect(x = 0f, y = 0f, width = 80f, height = 100f)
        val step1Output = projectWith(cache = cache, doc = doc, viewport = viewportA)
        val step1Ids = collectPathLikeNodeIds(renderables = step1Output)

        // Gate: X must be absent after step 1 (it was culled under viewport A).
        val xAbsentInStep1 = step1Ids.none { it == nodeX.nodeId }
        assertEquals(
            expected = true,
            actual = xAbsentInStep1,
            message =
                "step 1 (viewport A): node X (cx=150) must be absent — it is outside viewport x=[0,80). " +
                    "FAILS now: isCulled stub always returns false, so X is projected.",
        )

        // Step 2: viewport B covers x∈[100,200) — includes node X.
        val viewportB = Rect(x = 100f, y = 0f, width = 100f, height = 100f)
        val step2Output = projectWith(cache = cache, doc = doc, viewport = viewportB)
        val step2Ids = collectPathLikeNodeIds(renderables = step2Output)

        // Gate: X must be present after step 2 (scroll-back correctness).
        assertNotNull(
            actual = step2Ids.firstOrNull { it == nodeX.nodeId },
            message =
                "step 2 (viewport B): node X (cx=150) must be present — viewport B covers x=[100,200). " +
                    "Fails if the cache served the stale null from step 1 (missing viewport-bucket axis). " +
                    "Also fails now because step 1 did not cull X (isCulled stub).",
        )

        // Differential: X in step 2 must equal X in a fresh (no-cache) projection under viewport B.
        val freshStep2 = projectWith(cache = ProjectionCache(maxEntries = 0), doc = doc, viewport = viewportB)
        assertEquals(
            expected = collectPathLikeNodeIds(renderables = freshStep2),
            actual = step2Ids,
            message =
                "scroll-back: the set of projected node IDs under viewport B must equal a fresh " +
                    "no-cache projection under the same viewport. Stale cache → fewer IDs.",
        )
    }

    // -------------------------------------------------------------------------
    // (3.3) ⚠️ SCROLL-BACK CORRECTNESS — the cache-trap gate
    //
    // This is the critical test that locks the cache-correctness fix.
    //
    // Fixture:
    //   viewBox = 0 0 200 100
    //   Node X: circle at cx=150, cy=50, r=10 → geometry [140,160)×[40,60)
    //
    // Step 1 — project with viewport A = Rect(0,0,80,100), excluding X.
    //   X is outside A → should be culled → null cached under bucket(A).
    //
    // Step 2 — project the SAME doc, SAME cache, with viewport B = Rect(100,0,100,100).
    //   B covers x∈[100,200): X at [140,160) is fully inside B.
    //   X must appear in the output with correct projection (not the stale null from step 1).
    //
    // Why the viewport-bucket key axis matters:
    //   - If the key axis is missing (option a), step 2 serves the stale null → FAIL.
    //   - If the key axis is present (option b), step 2 recomputes → PASS.
    // -------------------------------------------------------------------------

    @Test
    fun `count surrogate - N=1000 flat doc projected with 10pct viewport yields in-view-only count`() {
        val n = 1000
        val doc = buildFlatLeafDoc(n = n)
        // Viewport covers x∈[0,100) — the first ~10% of the 1000-unit viewBox.
        val viewport = Rect(x = 0f, y = 0f, width = 100f, height = 20f)

        val projected = VektorPipeline.renderTree(document = doc, viewport = viewport)
        val leafCount = countPathLikes(renderables = projected)

        assertEquals(
            expected = expectedInViewLeafCount,
            actual = leafCount,
            message =
                "N=$n flat doc with viewport x=[0,100): expected $expectedInViewLeafCount in-view leaves. " +
                    "FAILS now: isCulled stub → all $n leaves projected (count=$leafCount). " +
                    "FLAG FOR GREEN: confirm expected count = $expectedInViewLeafCount.",
        )
    }

    // -------------------------------------------------------------------------
    // (3.4) Count surrogate benchmark
    //
    // Fixture layout:
    //   viewBox = 0 0 1000 20; leaf pitch = 1 unit (cx = 0.5, 1.5, 2.5, ... at y=10, r=0.4)
    //   N leaves span x∈[0, N). Viewport covers x∈[0, 100) → ~10% of N.
    //   In-view leaves: circles with cx∈[0.5, 99.5) (cull bound [cx-r, cx+r) ⊆ [0.1, 99.9)).
    //   Leaves at cx=0.5 through cx=99.5 → 100 in-view leaves.
    //   Leaf at cx=100.4 has bounds [100, 100.8) → does NOT intersect viewport [0,100) → culled.
    //
    // Expected: projectWith(viewport=[0,100)) returns exactly 100 PathLike leaves.
    //
    // Independence check: N=1000 and N=4000 both yield 100 projected leaves with
    // a viewport of [0,100).
    //
    // The exact expected count is 100 leaves (cx=0.5 through cx=99.5), which
    // matches the geometry: r=0.4 → bounds [cx-0.4, cx+0.4). For cx=99.5:
    // bounds [99.1, 99.9) ⊂ [0,100) → in-view. For cx=100.5: bounds [100.1, 100.9) →
    // not intersecting [0,100) → culled. So exactly 100 leaves are in-view.
    // -------------------------------------------------------------------------

    @Test
    fun `count surrogate - projected leaf count is independent of N N=1000 vs N=4000`() {
        val viewport = Rect(x = 0f, y = 0f, width = 100f, height = 20f)

        val doc1000 = buildFlatLeafDoc(n = 1000)
        val count1000 = countPathLikes(renderables = VektorPipeline.renderTree(document = doc1000, viewport = viewport))

        val doc4000 = buildFlatLeafDoc(n = 4000)
        val count4000 = countPathLikes(renderables = VektorPipeline.renderTree(document = doc4000, viewport = viewport))

        assertEquals(
            expected = count1000,
            actual = count4000,
            message =
                "N=1000 and N=4000 must yield the same projected-leaf count under the same 10%-covering viewport. " +
                    "FAILS now: no cull → count1000=$count1000, count4000=$count4000 (both equal N). " +
                    "With culling: both should equal $expectedInViewLeafCount.",
        )
    }

    @Test
    fun `mask content and a feImage target are culled where their transform-origin puts them`() {
        val view = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
        val upperLeft = Build.rect(x = 0f, y = 0f, width = 30f, height = 30f)
        val halfTurn = Affine.scale(sx = -1f, sy = -1f)
        val origin =
            Style(
                transformOrigin =
                    TransformOrigin(
                        x = OriginComponent.Percent(fraction = 0.5f),
                        y = OriginComponent.Percent(fraction = 0.5f),
                    ),
            )
        val turned =
            mapOf(
                "shape" to
                    upperLeft
                        .withStyleOf(style = origin)
                        .withTransform(transform = halfTurn)
                        .withId(id = "t"),
                "group" to
                    Build.g(children = persistentListOf(upperLeft), style = origin, transform = halfTurn, id = "t"),
            )
        for (content in turned) {
            val masked = maskedLowerRight(content = content.value)
            val filtered = filteredLowerRight(target = content.value)

            assertEquals(
                expected = VektorPipeline.renderTree(document = masked),
                actual = VektorPipeline.renderTree(document = masked, viewport = view),
                message = "mask, ${content.key}",
            )
            assertEquals(
                expected = VektorPipeline.renderTree(document = filtered),
                actual = VektorPipeline.renderTree(document = filtered, viewport = view),
                message = "feImage, ${content.key}",
            )
        }
    }

    @Test
    fun `a transform on the root element counts for what is in view and for a non-scaling stroke`() {
        val fromRight = Affine(a = 0.5f, b = 0f, c = 0f, d = 0.5f, e = -100f, f = 0f)
        val movedIn = Build.rect(x = 210f, y = 10f, width = 30f, height = 30f, style = HAIRLINE)
        val movedOut = Build.rect(x = 10f, y = 10f, width = 30f, height = 30f, style = HAIRLINE)
        val onRoot =
            Build.svg(
                viewBox = VIEW,
                children = persistentListOf(movedIn, movedOut),
                transform = fromRight,
            )
        val onGroup =
            Build.svg(
                viewBox = VIEW,
                children =
                    persistentListOf(
                        Build.g(children = persistentListOf(movedIn, movedOut), transform = fromRight),
                    ),
            )

        val shapes =
            VektorPipeline
                .renderTree(
                    document = Build.document(root = onRoot),
                    viewport = VIEW,
                ).flatMap { node -> shapesIn(node = node) }
        val inGroup =
            VektorPipeline.renderTree(document = Build.document(root = onGroup), viewport = VIEW).flatMap { node ->
                shapesIn(node = node)
            }

        assertEquals(expected = listOf(element = movedIn.nodeId), actual = shapes.map { shape -> shape.nodeId })
        assertEquals(expected = inGroup, actual = shapes)
    }

    /**
     * Run [doc] through the full cascade/expand/project pipeline with
     * a specific [cache] and optional [viewport], built by constructor so the
     * same counting cache is used throughout.
     */
    private fun projectWith(
        cache: ProjectionCache,
        doc: SvgDocument,
        viewport: Rect? = null,
    ): List<Renderable> =
        VektorPipeline(
            expandUses = InliningExpandUses(),
            cascadeStyle = InheritingCascadeStyle(),
            projectGeometry = BasicShapesProjectGeometry(cache = cache),
            fitToCanvas = RootFitToCanvas(),
        ).renderTree(document = doc, viewport = viewport)

    /**
     * Recursively collect every [PathLike.nodeId] from the projected tree.
     * Used to assert presence/absence of leaves without caring about tree
     * depth.
     */
    private fun collectPathLikeNodeIds(renderables: List<Renderable>): Set<NodeId> =
        CollectPathLikeNodeIds.from(renderables = renderables)
}

// =============================================================================
// File-level private helpers (no local funs, no closures over mutable var)
// =============================================================================

private val VIEW: Rect = Rect(x = 0f, y = 0f, width = 100f, height = 100f)

private val HAIRLINE: Style =
    Style(
        stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
        strokeWidth = 1f,
        vectorEffect = VectorEffect.NonScalingStroke,
    )

private fun shapesIn(node: Renderable): List<PathLike> =
    when (node) {
        is PathLike -> listOf(element = node)

        is Container -> node.children.flatMap { child -> shapesIn(node = child) }

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> emptyList()
    }

/** The lower right 30 units of a 100 unit canvas, behind a mask that holds [content]. */
private fun maskedLowerRight(content: SvgNode): SvgDocument =
    svgDocOf(
        Build.mask(children = persistentListOf(content), id = "m"),
        Build.rect(x = 70f, y = 70f, width = 30f, height = 30f, style = Style(mask = MaskValue.Ref(id = "m"))),
        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
    )

/** The lower right 30 units of a 100 unit canvas, replaced by a filter that draws [target], whose id is "t". */
private fun filteredLowerRight(target: SvgNode): SvgDocument {
    val image =
        FilterPrimitive.Image(
            href = "#t",
            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
            image = ImageRef.Unresolved(href = "#t"),
        )
    return svgDocOf(
        Build.defs(children = persistentListOf(target)),
        Build.filter(id = "f", primitives = persistentListOf(image)),
        Build.rect(x = 70f, y = 70f, width = 30f, height = 30f, style = Style(filter = FilterValue.Ref(id = "f"))),
        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
    )
}

/**
 * Build a flat doc of [n] circles, one per unit of x-space.
 *
 * viewBox = 0 0 [n] 20; each circle at cx=(i+0.5), cy=10, r=0.4.
 * Pitch = 1 unit. In-view count for a viewport Rect(0,0,100,20) = 100 leaves
 * (cx=0.5..99.5, bounds fully inside [0,100)).
 *
 * A file-level `private fun` per house rules — no local fun, no mutable var
 * accumulation (the DSL builder accumulates internally).
 */
private fun buildFlatLeafDoc(n: Int): SvgDocument =
    svgDoc(viewBox = Rect(x = 0f, y = 0f, width = n.toFloat(), height = 20f)) {
        repeat(times = n) { i ->
            circle(cx = (i.toFloat() + 0.5f), cy = 10f, r = 0.4f)
        }
    }

/**
 * Recursively count [PathLike] leaves in a projected tree.
 *
 * A file-level `private fun` per house rules. Visits [Container] children
 * recursively via [countPathLikesInList].
 */
private fun countPathLikes(renderables: List<Renderable>): Int = countPathLikesInList(renderables = renderables)

/**
 * Inner recursion for [countPathLikes]. Separated as a named file-level
 * function per house rules (no local fun).
 */
private fun countPathLikesInList(renderables: List<Renderable>): Int {
    var total = 0
    for (r in renderables) {
        when (r) {
            is PathLike -> total += 1

            is Container -> total += countPathLikesInList(renderables = r.children)

            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> Unit
        }
    }
    return total
}

/**
 * Accumulates [PathLike.nodeId]s from a projected tree, depth-first.
 *
 * Declared as an object with a factory method so the recursive traversal
 * uses a member function on the accumulator rather than a local fun or
 * closure over mutable state — house rules compliant.
 */
private object CollectPathLikeNodeIds {
    /** Collect all [PathLike.nodeId]s from [renderables] into a [Set]. */
    fun from(renderables: List<Renderable>): Set<NodeId> {
        val acc = mutableSetOf<NodeId>()
        collectInto(renderables = renderables, acc = acc)
        return acc
    }

    /**
     * Recursively accumulate into [acc]. A member function (not a local
     * fun) per house rules.
     */
    private fun collectInto(
        renderables: List<Renderable>,
        acc: MutableSet<NodeId>,
    ) {
        for (r in renderables) {
            when (r) {
                is PathLike -> acc.add(element = r.nodeId)

                is Container -> collectInto(renderables = r.children, acc = acc)

                is ImageLike,
                is TextLike,
                is SlotMarker,
                -> Unit
            }
        }
    }
}
