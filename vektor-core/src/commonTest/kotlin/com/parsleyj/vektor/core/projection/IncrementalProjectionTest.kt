package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.CoreKoin
import com.parsleyj.vektor.core.corePipelineModule
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.ProjectGeometry
import com.parsleyj.vektor.core.projection.ProjectionCache
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.get
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.withModuleOverride
import kotlinx.collections.immutable.persistentListOf
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * RED-phase tests for issue #75: incremental re-projection memo.
 *
 * Four test groups mirror the plan's §3 test specifications:
 *
 * (3c) Differential correctness: projecting WITH the cache == projecting
 *      WITHOUT the cache (a pass-through cache). These pass at scaffold —
 *      they are the master correctness net.
 *
 * (3a/3e) SKIP via miss counter: after a single-leaf `doc.set`, the
 *         number of projection bodies executed is O(spine depth), NOT
 *         O(N). FAILS at scaffold because `misses`/`resetMisses()` throw.
 *
 * (3b) Reference reuse: unchanged sibling subtrees' projected
 *      `Renderable`s are `===` across a post-mutation re-projection.
 *      FAILS at scaffold because the pass-through never reuses instances.
 *
 * (3d) Definition-change invalidation: mutating a gradient / clipPath
 *      definition (while the referencing shape's subtree ref is unchanged)
 *      forces a re-projection so the output reflects the new definition.
 *      FAILS at scaffold because `computeDefsEpoch` returns constant 0.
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

    /** Narrow a [Renderable] to [Container], failing with a clear message. */
    private fun asContainer(node: Renderable): Container =
        when (node) {
            is Container -> node

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> fail("expected Container, got ${node::class.simpleName}")
        }

    /** Narrow a [Renderable] to [PathLike], failing with a clear message. */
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
     * Run [doc] through a fresh [BasicShapesProjectGeometry] (default
     * pass-through cache) via Koin so the full cascade/expand pipeline
     * runs — identical to [SvgDocument.renderTree] but uses an inline
     * projector we can also pass a counting cache to.
     */
    private fun projectWith(
        cache: ProjectionCache,
        doc: SvgDocument,
    ): List<Renderable> =
        withModuleOverride(
            CoreKoin.koin,
            corePipelineModule,
            module {
                single { cache }
                single<ProjectGeometry> { BasicShapesProjectGeometry(get()) }
            },
        ) { doc.renderTree() }

    /**
     * Project [doc] with the cache-disabled (maxEntries=0) projector —
     * the "fresh/no-memo" reference used in differential tests.
     */
    private fun projectFresh(doc: SvgDocument): List<Renderable> = projectWith(ProjectionCache(maxEntries = 0), doc)

    // -------------------------------------------------------------------------
    // (3c) Differential correctness — AC-4
    //
    // These tests PASS at scaffold because the pass-through cache and the
    // zero-capacity cache both always call `compute`, so both return the
    // same tree. They are the master guard: they must keep passing after
    // the GREEN implementation.
    // -------------------------------------------------------------------------

    @Test
    fun `differential - cached and fresh projections are equal for a simple doc`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    circle(cx = 50f, cy = 50f, r = 20f)
                    rect(x = 10f, y = 10f, width = 30f, height = 30f)
                }
            }

        val cachedTree = doc.renderTree()
        val freshTree = projectFresh(doc)

        assertEquals(
            freshTree,
            cachedTree,
            "cached projection must equal fresh (no-memo) projection",
        )
    }

    @Test
    fun `differential - cached and fresh projections are equal after a doc set mutation`() {
        lateinit var targetCircle: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    targetCircle = circle(cx = 50f, cy = 50f, r = 20f)
                    rect(x = 10f, y = 10f, width = 30f, height = 30f)
                }
            }

        val mutatedDoc = doc.set(targetCircle.nodeId, SvgCircle.R, 5f)

        val cachedTree = mutatedDoc.renderTree()
        val freshTree = projectFresh(mutatedDoc)

        assertEquals(
            freshTree,
            cachedTree,
            "after a doc.set, cached projection must equal fresh projection",
        )
    }

    @Test
    fun `differential - cached and fresh projections are equal for a doc with gradient fill`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    linearGradient(id = "g") {
                        stop(0f, Color.Resolved(1f, 0f, 0f, 1f))
                        stop(1f, Color.Resolved(0f, 0f, 1f, 1f))
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 100f,
                        height = 100f,
                        style = Style(fill = Paint.Ref("g")),
                    )
                }
            }

        val cachedTree = doc.renderTree()
        val freshTree = projectFresh(doc)

        assertEquals(
            freshTree,
            cachedTree,
            "cached and fresh projections must be equal for a gradient-fill doc",
        )
    }

    @Test
    fun `differential - cached and fresh projections are equal for a doc with clip-path`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    clipPath(id = "clip") {
                        rect(x = 10f, y = 10f, width = 40f, height = 40f)
                    }
                    circle(cx = 50f, cy = 50f, r = 30f, style = Style(clipPath = ClipPathValue.Ref("clip")))
                }
            }

        val cachedTree = doc.renderTree()
        val freshTree = projectFresh(doc)

        assertEquals(
            freshTree,
            cachedTree,
            "cached and fresh projections must be equal for a clip-path doc",
        )
    }

    // -------------------------------------------------------------------------
    // (3a) SKIP via miss counter — AC-2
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
    // NOTE for GREEN phase: confirm the exact constant below against the
    // fixture depth. The spine from root to the mutated leaf is:
    //   SvgSvg (root, always entered) → SvgG (rebuilt) → SvgCircle (changed)
    // = 3 nodes rebuilt on the spine; every sibling SvgCircle should HIT.
    //
    // These tests FAIL at scaffold because `misses` and `resetMisses()` throw
    // NotImplementedError (via TODO).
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
     *
     * FLAG FOR GREEN: verify this constant is 3 by running the test and
     * reading the actual miss count once the memo is implemented.
     */
    private val expectedMissesAfterSingleLeafMutation = 3

    @Test
    fun `SKIP - single leaf mutation causes only spine-depth misses not O N`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle
        val siblingIds = mutableListOf<SvgCircle>()

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    g {
                        mutatedLeaf = circle(cx = 10f, cy = 10f, r = 5f)
                        repeat(skipFixtureWidth - 1) { i ->
                            siblingIds.add(
                                circle(cx = (20f + i * 15f), cy = 10f, r = 5f),
                            )
                        }
                    }
                }
            }

        // Warm-up: project once so the cache is fully populated.
        projectWith(cache, doc)

        // Reset miss counter before the incremental pass.
        cache.resetMisses()

        // Mutate one leaf; rebuild only that spine.
        val mutatedDoc = doc.set(mutatedLeaf.nodeId, SvgCircle.R, 1f)

        projectWith(cache, mutatedDoc)

        assertEquals(
            expectedMissesAfterSingleLeafMutation,
            cache.misses,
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
            Build.document {
                svg(viewBox = Rect(0f, 0f, 500f, 100f)) {
                    g {
                        mutatedSmall = circle(cx = 10f, cy = 50f, r = 5f)
                        repeat(9) { i -> circle(cx = (30f + i * 20f), cy = 50f, r = 5f) }
                    }
                }
            }
        projectWith(cacheSmall, docSmall)
        cacheSmall.resetMisses()
        val mutatedSmallDoc = docSmall.set(mutatedSmall.nodeId, SvgCircle.Cx, 12f)
        projectWith(cacheSmall, mutatedSmallDoc)
        val missesSmall = cacheSmall.misses

        // N=100
        val cacheLarge = ProjectionCache()
        lateinit var mutatedLarge: SvgCircle
        val docLarge =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 2000f, 100f)) {
                    g {
                        mutatedLarge = circle(cx = 10f, cy = 50f, r = 5f)
                        repeat(99) { i -> circle(cx = (30f + i * 20f), cy = 50f, r = 5f) }
                    }
                }
            }
        projectWith(cacheLarge, docLarge)
        cacheLarge.resetMisses()
        val mutatedLargeDoc = docLarge.set(mutatedLarge.nodeId, SvgCircle.Cx, 12f)
        projectWith(cacheLarge, mutatedLargeDoc)
        val missesLarge = cacheLarge.misses

        assertEquals(
            missesSmall,
            missesLarge,
            "miss count must be the same regardless of sibling count: " +
                "N=10 got $missesSmall misses, N=100 got $missesLarge misses. " +
                "O(depth) means the count is a function of depth, not N.",
        )
    }

    // -------------------------------------------------------------------------
    // (3b) Reference reuse — AC-3
    //
    // Fixture: root svg with two children (a g-group holding a mutated leaf
    // + the leaf-under-test-for-reuse). After warm-up, capture the sibling's
    // projected Renderable. Mutate the OTHER sibling. Re-project. Assert the
    // unchanged sibling's Renderable is the same instance (===).
    //
    // FAILS at scaffold because the pass-through cache always calls `compute`,
    // which always produces new instances.
    // -------------------------------------------------------------------------

    @Test
    fun `reference reuse - unchanged sibling subtree Renderable is === across re-projection`() {
        val cache = ProjectionCache()
        lateinit var mutatedCircle: SvgCircle
        lateinit var stableCircle: SvgCircle

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    mutatedCircle = circle(cx = 10f, cy = 50f, r = 5f)
                    stableCircle = circle(cx = 60f, cy = 50f, r = 5f)
                }
            }

        // Warm-up: first projection.
        val firstTree = projectWith(cache, doc)
        val firstRoot = asContainer(firstTree.single())
        // The second child of the root container is the stable circle.
        // It projects to a PathLike. Verify it has the right nodeId via
        // exhaustive when (no `as?`).
        val stableRenderable1: PathLike =
            firstRoot.children
                .map { asPathLike(it) }
                .firstOrNull { it.nodeId == stableCircle.nodeId }
                .let { assertNotNull(it, "stable circle not found in first projection") }

        // Mutate only the OTHER circle.
        val mutatedDoc = doc.set(mutatedCircle.nodeId, SvgCircle.Cx, 20f)

        // Second projection.
        val secondTree = projectWith(cache, mutatedDoc)
        val secondRoot = asContainer(secondTree.single())
        val stableRenderable2: PathLike =
            secondRoot.children
                .map { asPathLike(it) }
                .firstOrNull { it.nodeId == stableCircle.nodeId }
                .let { assertNotNull(it, "stable circle not found in second projection") }

        assertSame(
            stableRenderable1,
            stableRenderable2,
            "the unchanged sibling's projected PathLike must be the SAME instance (===) " +
                "proving the subtree was not re-projected. " +
                "FAILS at scaffold: the pass-through cache always creates new instances.",
        )
    }

    @Test
    fun `reference reuse - unchanged nested container subtree is === across re-projection`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle
        lateinit var stableGroup: SvgG

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 100f)) {
                    mutatedLeaf = circle(cx = 10f, cy = 50f, r = 5f)
                    // stableGroup is a separate branch — nothing inside it changes.
                    stableGroup =
                        g {
                            circle(cx = 100f, cy = 50f, r = 10f)
                            circle(cx = 150f, cy = 50f, r = 10f)
                        }
                }
            }

        // Warm-up.
        val firstTree = projectWith(cache, doc)
        val firstRoot = asContainer(firstTree.single())
        val stableContainer1: Container =
            firstRoot.children
                .filterIsInstance<Container>()
                .firstOrNull { it.nodeId == stableGroup.nodeId }
                .let {
                    assertNotNull(
                        it,
                        "stable group not found as Container in first projection",
                    )
                }

        // Mutate only the leaf in the OTHER branch.
        val mutatedDoc = doc.set(mutatedLeaf.nodeId, SvgCircle.R, 2f)

        // Second projection.
        val secondTree = projectWith(cache, mutatedDoc)
        val secondRoot = asContainer(secondTree.single())
        val stableContainer2: Container =
            secondRoot.children
                .filterIsInstance<Container>()
                .firstOrNull { it.nodeId == stableGroup.nodeId }
                .let {
                    assertNotNull(
                        it,
                        "stable group not found as Container in second projection",
                    )
                }

        assertSame(
            stableContainer1,
            stableContainer2,
            "the unchanged group Container must be the SAME instance (===) " +
                "after mutating an unrelated leaf. " +
                "FAILS at scaffold: pass-through never reuses instances.",
        )
    }

    // -------------------------------------------------------------------------
    // (3d) Definition-change invalidation — AC-5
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
    //
    // FAILS at scaffold because `computeDefsEpoch` always returns 0.
    // -------------------------------------------------------------------------

    @Test
    fun `defsEpoch invalidation - gradient fill change is reflected after definition replacement`() {
        val cache = ProjectionCache()
        lateinit var gradientNode: SvgLinearGradient

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    gradientNode =
                        linearGradient(id = "g") {
                            stop(0f, Color.Resolved(1f, 0f, 0f, 1f)) // red at offset 0
                            stop(1f, Color.Resolved(0f, 0f, 1f, 1f)) // blue at offset 1
                        }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 100f,
                        height = 100f,
                        style = Style(fill = Paint.Ref("g")),
                    )
                }
            }

        // Warm-up: project once with the original gradient.
        projectWith(cache, doc)

        // Replace the gradient definition with a completely different one
        // (green start instead of red). doc.replace mints a new NodeId for
        // the replacement → new identity → defsEpoch must change.
        val newGradient =
            Build.linearGradient(
                id = "g",
                stops =
                    persistentListOf(
                        SvgStop(0f, Color.Resolved(0f, 1f, 0f, 1f)), // green at offset 0
                        SvgStop(1f, Color.Resolved(0f, 0f, 1f, 1f)), // blue at offset 1
                    ),
            )
        val mutatedDoc = doc.replace(gradientNode.nodeId, newGradient)

        // Project the mutated doc. The rect's subtree ref is UNCHANGED (the
        // rect lives in a separate branch). A subtree-ref-only cache would
        // return the stale red gradient. The correct implementation re-projects
        // via the new defsEpoch.
        val cachedResult = projectWith(cache, mutatedDoc)
        val freshResult = projectFresh(mutatedDoc)

        assertEquals(
            freshResult,
            cachedResult,
            "after replacing a gradient definition, the cached projection must match " +
                "the fresh (no-memo) projection — stale caching of the old gradient is wrong. " +
                "FAILS at scaffold: computeDefsEpoch always returns 0.",
        )
    }

    @Test
    fun `defsEpoch invalidation - clip-path definition change is reflected after definition replacement`() {
        val cache = ProjectionCache()
        lateinit var clipNode: SvgClipPath

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    clipNode =
                        clipPath(id = "clip") {
                            rect(x = 10f, y = 10f, width = 30f, height = 30f)
                        }
                    circle(
                        cx = 50f,
                        cy = 50f,
                        r = 40f,
                        style = Style(clipPath = ClipPathValue.Ref("clip")),
                    )
                }
            }

        // Warm-up: project once with the original clip-path.
        projectWith(cache, doc)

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
        val mutatedDoc = doc.replace(clipNode.nodeId, newClip)

        val cachedResult = projectWith(cache, mutatedDoc)
        val freshResult = projectFresh(mutatedDoc)

        assertEquals(
            freshResult,
            cachedResult,
            "after replacing a clip-path definition, the cached projection must match " +
                "the fresh projection — the referencing circle must be re-projected " +
                "with the new clip geometry. " +
                "FAILS at scaffold: computeDefsEpoch always returns 0.",
        )
    }

    // -------------------------------------------------------------------------
    // (3e) 60fps surrogate — count-based — AC-6
    //
    // Large flat fixture: N children directly under the root svg (no nesting).
    // After warm-up, mutate ONE child. Expect miss count ≤ D + C where:
    //   D = spine depth for a flat doc (root is always re-entered = 1)
    //   C = small constant (the changed node itself = 1)
    // So for a flat doc: expected = 2 (root + changed leaf).
    //
    // Additionally checks that N=100 and N=1000 produce the same miss count.
    //
    // FAILS at scaffold because `misses` and `resetMisses()` throw TODO.
    // -------------------------------------------------------------------------

    /**
     * Expected miss count for a flat (depth=1) single-leaf mutation:
     * root SvgSvg (always entered) + the changed leaf = 2.
     * All other N-1 leaves are unchanged siblings → cache hits.
     *
     * FLAG FOR GREEN: confirm this is 2 after implementing the memo.
     */
    private val expectedMissesForFlatMutation = 2

    @Test
    fun `60fps surrogate - flat 100-child doc - single mutation causes bounded misses`() {
        val cache = ProjectionCache()
        lateinit var mutatedLeaf: SvgCircle

        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 1000f, 100f)) {
                    mutatedLeaf = circle(cx = 10f, cy = 50f, r = 5f)
                    repeat(99) { i ->
                        circle(cx = (30f + i * 10f), cy = 50f, r = 5f)
                    }
                }
            }

        projectWith(cache, doc)
        cache.resetMisses()
        val mutatedDoc = doc.set(mutatedLeaf.nodeId, SvgCircle.R, 1f)
        projectWith(cache, mutatedDoc)

        assertEquals(
            expectedMissesForFlatMutation,
            cache.misses,
            "flat 100-child doc: mutating one leaf should cause exactly " +
                "$expectedMissesForFlatMutation miss(es) (root + changed leaf). " +
                "All 99 siblings must be hits. " +
                "FLAG FOR GREEN: confirm the constant $expectedMissesForFlatMutation.",
        )
    }

    @Test
    fun `60fps surrogate - flat 1000-child doc - miss count same as 100-child doc`() {
        // N=100 version
        val cache100 = ProjectionCache()
        lateinit var mutated100: SvgCircle
        val doc100 =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 1000f, 100f)) {
                    mutated100 = circle(cx = 10f, cy = 50f, r = 5f)
                    repeat(99) { i -> circle(cx = (30f + i * 10f), cy = 50f, r = 5f) }
                }
            }
        projectWith(cache100, doc100)
        cache100.resetMisses()
        projectWith(cache100, doc100.set(mutated100.nodeId, SvgCircle.R, 1f))
        val misses100 = cache100.misses

        // N=1000 version
        val cache1000 = ProjectionCache()
        lateinit var mutated1000: SvgCircle
        val doc1000 =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 10000f, 100f)) {
                    mutated1000 = circle(cx = 10f, cy = 50f, r = 5f)
                    repeat(999) { i -> circle(cx = (30f + i * 10f), cy = 50f, r = 5f) }
                }
            }
        projectWith(cache1000, doc1000)
        cache1000.resetMisses()
        projectWith(cache1000, doc1000.set(mutated1000.nodeId, SvgCircle.R, 1f))
        val misses1000 = cache1000.misses

        assertEquals(
            misses100,
            misses1000,
            "miss count must be the same for N=100 and N=1000: " +
                "got $misses100 and $misses1000 respectively. " +
                "This proves the count is O(depth), not O(N).",
        )
    }
}
