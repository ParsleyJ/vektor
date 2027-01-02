package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.internal.domain.withPatternTransform
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.paint.docWithPattern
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
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asPathLike
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * Tests for incremental re-projection memo.
 *
 * Four test groups mirror the plan's §3 test specifications:
 *
 * (3c) Differential correctness: projecting WITH the cache == projecting
 *      WITHOUT the cache (a pass-through cache). These are the master
 *      correctness guard.
 *
 * (3a/3e) SKIP via miss counter: after a single-leaf `doc.set`, the
 *         number of projection bodies executed is O(spine depth), NOT
 *         O(N).
 *
 * (3b) Reference reuse: unchanged sibling subtrees' projected
 *      `Renderable`s are `===` across a post-mutation re-projection.
 *
 * (3d) Definition-change invalidation: mutating a gradient / clipPath
 *      definition (while the referencing shape's subtree ref is unchanged)
 *      forces a re-projection so the output reflects the new definition.
 *
 * House rules enforced throughout:
 * - No `!!`: use `assertNotNull(...).let(::assertNotNull)`, `assertIs`,
 *   or `requireNotNull`.
 * - Sealed hierarchies: exhaustive `when`, no `else`.
 * - No local functions: all helpers are file-level `private fun`.
 * - No closures over mutable `var`s in accumulation helpers.
 */
class IncrementalProjectionTest {
    // -------------------------------------------------------------------------
    // Test helpers
    // -------------------------------------------------------------------------

    /**
     * Width of the sibling array in the SKIP fixture. The skip test asserts
     * that miss count is independent of this value.
     */
    private val skipFixtureWidth = 10

    /**
     * Expected miss count on the second pass after a single-leaf mutation:
     * root + g-group + changed leaf = 3 spine nodes. Unchanged siblings (W-1
     * of them) must be cache hits.
     */
    private val expectedMissesAfterSingleLeafMutation = 3

    // -------------------------------------------------------------------------
    // Differential correctness
    //
    // Projecting WITH the cache must return the same tree as projecting with
    // the zero-capacity (no-memo) cache. These are the master guard.
    // -------------------------------------------------------------------------

    /**
     * Expected miss count for a flat (depth=1) single-leaf mutation:
     * root SvgSvg (always entered) + the changed leaf = 2.
     * All other N-1 leaves are unchanged siblings → cache hits.
     */
    private val expectedMissesForFlatMutation = 2

    @Test
    fun `differential - cached and fresh projections are equal for a simple doc`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                circle(cx = 50f, cy = 50f, r = 20f)
                rect(x = 10f, y = 10f, width = 30f, height = 30f)
            }

        val cachedTree = VektorPipeline.renderTree(document = doc)
        val freshTree = projectFresh(doc = doc)

        assertEquals(
            expected = freshTree,
            actual = cachedTree,
            message = "cached projection must equal fresh (no-memo) projection",
        )
    }

    @Test
    fun `differential - cached and fresh projections are equal after a doc set mutation`() {
        lateinit var targetCircle: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                targetCircle = circle(cx = 50f, cy = 50f, r = 20f)
                rect(x = 10f, y = 10f, width = 30f, height = 30f)
            }

        val mutatedDoc = doc.set(id = targetCircle.nodeId, attr = SvgCircle.R, value = 5f)

        val cachedTree = VektorPipeline.renderTree(document = mutatedDoc)
        val freshTree = projectFresh(doc = mutatedDoc)

        assertEquals(
            expected = freshTree,
            actual = cachedTree,
            message = "after a doc.set, cached projection must equal fresh projection",
        )
    }

    @Test
    fun `differential - cached and fresh projections are equal for a doc with gradient fill`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
                    stop(offset = 1f, color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))
                }
                rect(
                    x = 0f,
                    y = 0f,
                    width = 100f,
                    height = 100f,
                    style = Style(fill = Paint.Ref(id = "g")),
                )
            }

        val cachedTree = VektorPipeline.renderTree(document = doc)
        val freshTree = projectFresh(doc = doc)

        assertEquals(
            expected = freshTree,
            actual = cachedTree,
            message = "cached and fresh projections must be equal for a gradient-fill doc",
        )
    }

    // -------------------------------------------------------------------------
    // SKIP via miss counter
    //
    // Fixture: a depth-2 spine (root svg > g-group > leaf) plus W wide
    // siblings at the leaf's parent. After warm-up, reset misses, mutate
    // one leaf, re-project. Expect miss count == spine depth (2: g + leaf)
    // NOT total nodes (W + 2).
    //
    // D = 2 (the g-container and the mutated leaf both get re-projected)
    // The root SvgSvg node is always re-entered (it is the walk root), so
    // total misses on the second pass should be D + 1 == 3, independent of W.
    //
    // NOTE: confirm the exact constant below against the fixture depth.
    // The spine from root to the mutated leaf is:
    //   SvgSvg (root, always entered) → SvgG (rebuilt) → SvgCircle (changed)
    // = 3 nodes rebuilt on the spine; every sibling SvgCircle should HIT.
    // -------------------------------------------------------------------------

    @Test
    fun `differential - cached and fresh projections are equal for a doc with clip-path`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                clipPath(id = "clip") {
                    rect(x = 10f, y = 10f, width = 40f, height = 40f)
                }
                circle(cx = 50f, cy = 50f, r = 30f, style = Style(clipPath = ClipPathValue.Ref(id = "clip")))
            }

        val cachedTree = VektorPipeline.renderTree(document = doc)
        val freshTree = projectFresh(doc = doc)

        assertEquals(
            expected = freshTree,
            actual = cachedTree,
            message = "cached and fresh projections must be equal for a clip-path doc",
        )
    }

    @Test
    fun `SKIP - single leaf mutation causes only spine-depth misses not O N`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle
        val siblingIds = mutableListOf<SvgCircle>()

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f)) {
                g {
                    mutatedLeaf = circle(cx = 10f, cy = 10f, r = 5f)
                    repeat(times = skipFixtureWidth - 1) { i ->
                        siblingIds.add(
                            element = circle(cx = (20f + i * 15f), cy = 10f, r = 5f),
                        )
                    }
                }
            }

        // Warm-up: project once so the cache is fully populated.
        projectWith(cache = cache, doc = doc)

        // Reset miss counter before the incremental pass.
        cache.resetMisses()

        // Mutate one leaf; rebuild only that spine.
        val mutatedDoc = doc.set(id = mutatedLeaf.nodeId, attr = SvgCircle.R, value = 1f)

        projectWith(cache = cache, doc = mutatedDoc)

        assertEquals(
            expected = expectedMissesAfterSingleLeafMutation,
            actual = cache.misses,
            message =
                "after mutating one leaf, misses should equal spine depth ($expectedMissesAfterSingleLeafMutation), " +
                    "not total nodes (${skipFixtureWidth + 1}). " +
                    "Unchanged siblings must be cache hits. " +
                    "FLAG FOR GREEN: confirm the constant 3 = root + g + changed-leaf.",
        )
    }

    @Test
    fun `SKIP - miss count is independent of sibling count parameterised N=100 vs N=10`() {
        // N=10 (same fixture as above)
        val cacheSmall = ProjectionCache()
        lateinit var mutatedSmall: SvgCircle
        val docSmall =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 500f, height = 100f)) {
                g {
                    mutatedSmall = circle(cx = 10f, cy = 50f, r = 5f)
                    repeat(times = 9) { i -> circle(cx = (30f + i * 20f), cy = 50f, r = 5f) }
                }
            }
        projectWith(cache = cacheSmall, doc = docSmall)
        cacheSmall.resetMisses()
        val mutatedSmallDoc = docSmall.set(id = mutatedSmall.nodeId, attr = SvgCircle.Cx, value = 12f)
        projectWith(cache = cacheSmall, doc = mutatedSmallDoc)
        val missesSmall = cacheSmall.misses

        // N=100
        val cacheLarge = ProjectionCache()
        lateinit var mutatedLarge: SvgCircle
        val docLarge =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 2000f, height = 100f)) {
                g {
                    mutatedLarge = circle(cx = 10f, cy = 50f, r = 5f)
                    repeat(times = 99) { i -> circle(cx = (30f + i * 20f), cy = 50f, r = 5f) }
                }
            }
        projectWith(cache = cacheLarge, doc = docLarge)
        cacheLarge.resetMisses()
        val mutatedLargeDoc = docLarge.set(id = mutatedLarge.nodeId, attr = SvgCircle.Cx, value = 12f)
        projectWith(cache = cacheLarge, doc = mutatedLargeDoc)
        val missesLarge = cacheLarge.misses

        assertEquals(
            expected = missesSmall,
            actual = missesLarge,
            message =
                "miss count must be the same regardless of sibling count: " +
                    "N=10 got $missesSmall misses, N=100 got $missesLarge misses. " +
                    "O(depth) means the count is a function of depth, not N.",
        )
    }

    @Test
    fun `reference reuse - unchanged sibling subtree Renderable is === across re-projection`() {
        val cache = ProjectionCache()
        lateinit var mutatedCircle: SvgCircle
        lateinit var stableCircle: SvgCircle

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                mutatedCircle = circle(cx = 10f, cy = 50f, r = 5f)
                stableCircle = circle(cx = 60f, cy = 50f, r = 5f)
            }

        // Warm-up: first projection.
        val firstTree = projectWith(cache = cache, doc = doc)
        val firstRoot = asContainer(node = firstTree.single())
        // The second child of the root container is the stable circle.
        // It projects to a PathLike. Verify it has the right nodeId via
        // exhaustive when (no `as?`).
        val stableRenderable1: PathLike =
            firstRoot.children
                .map { asPathLike(node = it) }
                .firstOrNull { it.nodeId == stableCircle.nodeId }
                .let { assertNotNull(actual = it, message = "stable circle not found in first projection") }

        // Mutate only the OTHER circle.
        val mutatedDoc = doc.set(id = mutatedCircle.nodeId, attr = SvgCircle.Cx, value = 20f)

        // Second projection.
        val secondTree = projectWith(cache = cache, doc = mutatedDoc)
        val secondRoot = asContainer(node = secondTree.single())
        val stableRenderable2: PathLike =
            secondRoot.children
                .map { asPathLike(node = it) }
                .firstOrNull { it.nodeId == stableCircle.nodeId }
                .let { assertNotNull(actual = it, message = "stable circle not found in second projection") }

        assertSame(
            expected = stableRenderable1,
            actual = stableRenderable2,
            message =
                "the unchanged sibling's projected PathLike must be the SAME instance (===) " +
                    "proving the subtree was not re-projected. " +
                    "FAILS at scaffold: the pass-through cache always creates new instances.",
        )
    }

    // -------------------------------------------------------------------------
    // Reference reuse
    //
    // Fixture: root svg with two children (a g-group holding a mutated leaf
    // + the leaf-under-test-for-reuse). After warm-up, capture the sibling's
    // projected Renderable. Mutate the OTHER sibling. Re-project. Assert the
    // unchanged sibling's Renderable is the same instance (===).
    // -------------------------------------------------------------------------

    @Test
    fun `reference reuse - unchanged nested container subtree is === across re-projection`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle
        lateinit var stableGroup: SvgG

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
                mutatedLeaf = circle(cx = 10f, cy = 50f, r = 5f)
                // stableGroup is a separate branch — nothing inside it changes.
                stableGroup =
                    g {
                        circle(cx = 100f, cy = 50f, r = 10f)
                        circle(cx = 150f, cy = 50f, r = 10f)
                    }
            }

        // Warm-up.
        val firstTree = projectWith(cache = cache, doc = doc)
        val firstRoot = asContainer(node = firstTree.single())
        val stableContainer1: Container =
            firstRoot.children
                .filterIsInstance<Container>()
                .firstOrNull { it.nodeId == stableGroup.nodeId }
                .let {
                    assertNotNull(
                        actual = it,
                        message = "stable group not found as Container in first projection",
                    )
                }

        // Mutate only the leaf in the OTHER branch.
        val mutatedDoc = doc.set(id = mutatedLeaf.nodeId, attr = SvgCircle.R, value = 2f)

        // Second projection.
        val secondTree = projectWith(cache = cache, doc = mutatedDoc)
        val secondRoot = asContainer(node = secondTree.single())
        val stableContainer2: Container =
            secondRoot.children
                .filterIsInstance<Container>()
                .firstOrNull { it.nodeId == stableGroup.nodeId }
                .let {
                    assertNotNull(
                        actual = it,
                        message = "stable group not found as Container in second projection",
                    )
                }

        assertSame(
            expected = stableContainer1,
            actual = stableContainer2,
            message =
                "the unchanged group Container must be the SAME instance (===) " +
                    "after mutating an unrelated leaf. " +
                    "FAILS at scaffold: pass-through never reuses instances.",
        )
    }

    @Test
    fun `defsEpoch invalidation - gradient fill change is reflected after definition replacement`() {
        val cache = ProjectionCache()
        lateinit var gradientNode: SvgLinearGradient

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                gradientNode =
                    linearGradient(id = "g") {
                        stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)) // red at offset 0
                        stop(offset = 1f, color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)) // blue at offset 1
                    }
                rect(
                    x = 0f,
                    y = 0f,
                    width = 100f,
                    height = 100f,
                    style = Style(fill = Paint.Ref(id = "g")),
                )
            }

        // Warm-up: project once with the original gradient.
        projectWith(cache = cache, doc = doc)

        // Replace the gradient definition with a completely different one
        // (green start instead of red). doc.replace mints a new NodeId for
        // the replacement → new identity → defsEpoch must change.
        val newGradient =
            Build.linearGradient(
                id = "g",
                stops =
                    persistentListOf(
                        SvgStop(offset = 0f, stopColor = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f)), // green at offset 0
                        SvgStop(offset = 1f, stopColor = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)), // blue at offset 1
                    ),
            )
        val mutatedDoc = doc.replace(nodeId = gradientNode.nodeId, new = newGradient)

        // Project the mutated doc. The rect's subtree ref is UNCHANGED (the
        // rect lives in a separate branch). A subtree-ref-only cache would
        // return the stale red gradient. The correct implementation re-projects
        // via the new defsEpoch.
        val cachedResult = projectWith(cache = cache, doc = mutatedDoc)
        val freshResult = projectFresh(doc = mutatedDoc)

        assertEquals(
            expected = freshResult,
            actual = cachedResult,
            message =
                "after replacing a gradient definition, the cached projection must match " +
                    "the fresh (no-memo) projection — stale caching of the old gradient is wrong. " +
                    "FAILS at scaffold: computeDefsEpoch always returns 0.",
        )
    }

    // -------------------------------------------------------------------------
    // Definition-change invalidation
    //
    // A gradient definition is in a SEPARATE subtree from the referencing
    // shape. After warm-up, replace the gradient node (new identity → new
    // defsEpoch). The referencing shape's subtree ref is UNCHANGED (different
    // branch of the tree), so a subtree-ref-only cache would return stale
    // output. The invalidation test asserts the output reflects the new
    // definition.
    //
    // Strategy: use doc.replace(gradientNodeId, freshGradientWithNewStops) so
    // the gradient gets a new NodeId → its identity changes → defsEpoch bumps.
    // The referencing rect's subtree ref is untouched. A correct implementation
    // re-projects the rect; a broken one (constant defsEpoch=0) returns stale.
    // -------------------------------------------------------------------------

    @Test
    fun `defsEpoch invalidation - patternTransform edit is reflected after definition replacement`() {
        val cache = ProjectionCache()
        val doc = docWithPattern(tileChildren = listOf(element = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)))
        val before = projectWith(cache = cache, doc = doc)
        val pattern = assertIs<SvgPattern>(value = doc.node(svgId = "pat"))
        val edited =
            doc.replace(
                nodeId = pattern.nodeId,
                new = pattern.withPatternTransform(patternTransform = Affine.scale(sx = 2f, sy = 3f)),
            )
        val after = projectWith(cache = cache, doc = edited)
        assertNotEquals(illegal = before, actual = after, message = "the edit must reach the filled rect")
        assertEquals(
            expected = projectFresh(doc = edited),
            actual = after,
            message = "cached re-projection vs fresh projection",
        )
    }

    @Test
    fun `defsEpoch invalidation - clip-path definition change is reflected after definition replacement`() {
        val cache = ProjectionCache()
        lateinit var clipNode: SvgClipPath

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                clipNode =
                    clipPath(id = "clip") {
                        rect(x = 10f, y = 10f, width = 30f, height = 30f)
                    }
                circle(
                    cx = 50f,
                    cy = 50f,
                    r = 40f,
                    style = Style(clipPath = ClipPathValue.Ref(id = "clip")),
                )
            }

        // Warm-up: project once with the original clip-path.
        projectWith(cache = cache, doc = doc)

        // Replace the clip-path with a larger rect clip. doc.replace mints a
        // new NodeId for the replacement → new identity → defsEpoch must bump.
        val newClip =
            Build.clipPath(
                children =
                    persistentListOf(
                        Build.rect(x = 0f, y = 0f, width = 90f, height = 90f),
                    ),
                id = "clip",
            )
        val mutatedDoc = doc.replace(nodeId = clipNode.nodeId, new = newClip)

        val cachedResult = projectWith(cache = cache, doc = mutatedDoc)
        val freshResult = projectFresh(doc = mutatedDoc)

        assertEquals(
            expected = freshResult,
            actual = cachedResult,
            message =
                "after replacing a clip-path definition, the cached projection must match " +
                    "the fresh projection — the referencing circle must be re-projected " +
                    "with the new clip geometry. " +
                    "FAILS at scaffold: computeDefsEpoch always returns 0.",
        )
    }

    @Test
    fun `60fps surrogate - flat 100-child doc - single mutation causes bounded misses`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle

        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 1000f, height = 100f)) {
                mutatedLeaf = circle(cx = 10f, cy = 50f, r = 5f)
                repeat(times = 99) { i ->
                    circle(cx = (30f + i * 10f), cy = 50f, r = 5f)
                }
            }

        projectWith(cache = cache, doc = doc)
        cache.resetMisses()
        val mutatedDoc = doc.set(id = mutatedLeaf.nodeId, attr = SvgCircle.R, value = 1f)
        projectWith(cache = cache, doc = mutatedDoc)

        assertEquals(
            expected = expectedMissesForFlatMutation,
            actual = cache.misses,
            message =
                "flat 100-child doc: mutating one leaf should cause exactly " +
                    "$expectedMissesForFlatMutation miss(es) (root + changed leaf). " +
                    "All 99 siblings must be hits. " +
                    "FLAG FOR GREEN: confirm the constant $expectedMissesForFlatMutation.",
        )
    }

    // -------------------------------------------------------------------------
    // 60fps surrogate — count-based
    //
    // Large flat fixture: N children directly under the root svg (no nesting).
    // After warm-up, mutate ONE child. Expect miss count ≤ D + C where:
    //   D = spine depth for a flat doc (root is always re-entered = 1)
    //   C = small constant (the changed node itself = 1)
    // So for a flat doc: expected = 2 (root + changed leaf).
    //
    // Additionally checks that N=100 and N=1000 produce the same miss count.
    // -------------------------------------------------------------------------

    @Test
    fun `60fps surrogate - flat 1000-child doc - miss count same as 100-child doc`() {
        // N=100 version
        val cache100 = ProjectionCache()
        lateinit var mutated100: SvgCircle
        val doc100 =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 1000f, height = 100f)) {
                mutated100 = circle(cx = 10f, cy = 50f, r = 5f)
                repeat(times = 99) { i -> circle(cx = (30f + i * 10f), cy = 50f, r = 5f) }
            }
        projectWith(cache = cache100, doc = doc100)
        cache100.resetMisses()
        projectWith(cache = cache100, doc = doc100.set(id = mutated100.nodeId, attr = SvgCircle.R, value = 1f))
        val misses100 = cache100.misses

        // N=1000 version
        val cache1000 = ProjectionCache()
        lateinit var mutated1000: SvgCircle
        val doc1000 =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 10000f, height = 100f)) {
                mutated1000 = circle(cx = 10f, cy = 50f, r = 5f)
                repeat(times = 999) { i -> circle(cx = (30f + i * 10f), cy = 50f, r = 5f) }
            }
        projectWith(cache = cache1000, doc = doc1000)
        cache1000.resetMisses()
        projectWith(cache = cache1000, doc = doc1000.set(id = mutated1000.nodeId, attr = SvgCircle.R, value = 1f))
        val misses1000 = cache1000.misses

        assertEquals(
            expected = misses100,
            actual = misses1000,
            message =
                "miss count must be the same for N=100 and N=1000: " +
                    "got $misses100 and $misses1000 respectively. " +
                    "This proves the count is O(depth), not O(N).",
        )
    }

    /**
     * Run [doc] through a fresh [BasicShapesProjectGeometry] (default
     * pass-through cache) by constructor so the full cascade/expand pipeline
     * runs — identical to [VektorPipeline.renderTree] but uses an inline
     * projector we can also pass a counting cache to.
     */
    private fun projectWith(
        cache: ProjectionCache,
        doc: SvgDocument,
    ): List<Renderable> =
        VektorPipeline(
            expandUses = InliningExpandUses(),
            cascadeStyle = InheritingCascadeStyle(),
            projectGeometry = BasicShapesProjectGeometry(cache = cache),
            fitToCanvas = RootFitToCanvas(),
        ).renderTree(document = doc)

    /**
     * Project [doc] with the cache-disabled (maxEntries=0) projector —
     * the "fresh/no-memo" reference used in differential tests.
     */
    private fun projectFresh(doc: SvgDocument): List<Renderable> =
        projectWith(cache = ProjectionCache(maxEntries = 0), doc = doc)
}
