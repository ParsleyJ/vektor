package com.parsleyj.vektor.compose

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Specification for the pure flash-diff seam: [overlaySnapshot],
 * [flashDiff], and [flashAlpha].
 *
 * Fixture shape (mirrors [ComputeOverlayTest]):
 *   canvasTree = [ Container(ctm=translate(10,20), children=[
 *     shapeA: PathLike(ctm=identity, bounds=(0,0,30,15))
 *     shapeB: PathLike(ctm=translate(5,5), bounds=(0,0,20,10))  ← CTM-accumulation pin
 *   ]),
 *   slotMarker: SlotMarker(ctm=identity, bounds=(50,50,40,40))
 *   ]
 *
 * Expected composed canvas rects (same as ComputeOverlayTest):
 *   container → Rect(10, 20, 30, 20)
 *   shapeA    → Rect(10, 20, 30, 15)
 *   shapeB    → Rect(15, 25, 20, 10)  ← ancestor-CTM accumulation proves correctness
 *   slotMarker→ Rect(50, 50, 40, 40)
 *
 * No Compose; no timers. All tests are deterministic and isolated.
 */
class FlashDiffTest {
    // ---- fixture helpers -----------------------------------------------------

    private val emptyPath = PathData(persistentListOf())
    private val anyFill: ResolvedPaint =
        ResolvedPaint.Solid(
            com.parsleyj.vektor.core.paint.Color
                .Resolved(0f, 0f, 0f, 1f),
        )

    /**
     * Builds the shared fitted canvas tree.
     *
     * Returns a [FlashFixture] so tests can reference individual node ids without
     * re-walking the list.
     */
    private fun makeTree(): FlashFixture {
        val shapeAId = NodeId.mint()
        val shapeBId = NodeId.mint()
        val containerId = NodeId.mint()
        val slotId = NodeId.mint()

        val shapeA =
            PathLike(
                nodeId = shapeAId,
                ctm = Affine.identity(),
                path = emptyPath,
                fill = anyFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = Rect(0f, 0f, 30f, 15f),
            )

        // shapeB has ctm=translate(5,5) inside container ctm=translate(10,20).
        // Composed absolute rect: translate(15,25) applied to (0,0,20,10) → Rect(15,25,20,10).
        val shapeB =
            PathLike(
                nodeId = shapeBId,
                ctm = Affine.translate(5f, 5f),
                path = emptyPath,
                fill = anyFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = Rect(0f, 0f, 20f, 10f),
            )

        val container =
            Container(
                nodeId = containerId,
                ctm = Affine.translate(10f, 20f),
                children = persistentListOf(shapeA, shapeB),
                bounds = Rect(0f, 0f, 30f, 20f),
            )

        val slotSourceNode = Build.circle(cx = 60f, cy = 70f, r = 10f, id = "slot1")
        val slotMarker =
            SlotMarker(
                nodeId = slotId,
                ctm = Affine.identity(),
                bounds = Rect(50f, 50f, 40f, 40f),
                node = slotSourceNode,
                underlyingKind = SlotUnderlyingKind.Geometry,
            )

        val tree: List<Renderable> = listOf(container, slotMarker)
        return FlashFixture(
            tree = tree,
            containerId = containerId,
            shapeAId = shapeAId,
            shapeBId = shapeBId,
            slotId = slotId,
        )
    }

    // ---- epsilon rect-close helpers ------------------------------------------

    private val epsilon = 1e-4f

    private fun assertRectClose(
        expected: Rect,
        actual: Rect,
        label: String,
    ) {
        assertFloatClose(expected.x, actual.x, "$label.x")
        assertFloatClose(expected.y, actual.y, "$label.y")
        assertFloatClose(expected.width, actual.width, "$label.width")
        assertFloatClose(expected.height, actual.height, "$label.height")
    }

    private fun assertFloatClose(
        expected: Float,
        actual: Float,
        label: String,
    ) {
        val diff = abs(expected - actual)
        assertTrue(
            diff <= epsilon,
            "$label: expected <$expected> but got <$actual> (diff=$diff, epsilon=$epsilon)",
        )
    }

    // ---- T1: overlaySnapshot keys every node by nodeId ----------------------

    /**
     * [overlaySnapshot] must return a map whose keys are exactly the nodeIds of every
     * node in the tree (including nested nodes inside a [Container]), and whose values
     * are the composed canvas rects (abs = parentCTM * node.ctm applied to localBounds).
     *
     * The critical CTM-accumulation pin: shapeB lives inside the container
     * (ctm=translate(10,20)) and carries its own ctm=translate(5,5). Its composed rect
     * must be Rect(15,25,20,10) — NOT Rect(5,5,20,10) (ignores ancestor) and NOT
     * Rect(10,20,20,10) (ignores node's own ctm). This mirrors the same pin in
     * ComputeOverlayTest.
     */
    @Test
    fun `overlaySnapshot keys every node by nodeId with composed canvas rect`() {
        val fixture = makeTree()
        val snapshot = overlaySnapshot(fixture.tree)

        // 4 nodes: container + shapeA + shapeB + slotMarker
        assertEquals(
            4,
            snapshot.size,
            "snapshot must contain one entry per node in the tree; got ${snapshot.keys}",
        )

        assertTrue(fixture.containerId in snapshot, "container nodeId must be a key in snapshot")
        assertTrue(fixture.shapeAId in snapshot, "shapeA nodeId must be a key in snapshot")
        assertTrue(fixture.shapeBId in snapshot, "shapeB nodeId must be a key in snapshot")
        assertTrue(fixture.slotId in snapshot, "slotMarker nodeId must be a key in snapshot")

        // shapeA: abs = translate(10,20) * identity = translate(10,20); apply(0,0,30,15) → (10,20,30,15)
        val rectA = snapshot[fixture.shapeAId].let(::assertNotNull)
        assertRectClose(Rect(10f, 20f, 30f, 15f), rectA, "shapeA composed rect")

        // shapeB: abs = translate(10,20) * translate(5,5) = translate(15,25); apply(0,0,20,10) → (15,25,20,10)
        // This is the CTM-accumulation pin — ancestor CTM must be folded in.
        val rectB = snapshot[fixture.shapeBId].let(::assertNotNull)
        assertRectClose(
            Rect(15f, 25f, 20f, 10f),
            rectB,
            "shapeB composed rect — ancestor CTM must be accumulated",
        )

        // slotMarker: abs = identity; apply(50,50,40,40) → (50,50,40,40)
        val rectSlot = snapshot[fixture.slotId].let(::assertNotNull)
        assertRectClose(Rect(50f, 50f, 40f, 40f), rectSlot, "slotMarker composed rect")
    }

    // ---- T2: flashDiff flags a node whose rect changed ----------------------

    /**
     * When the same [NodeId] key is present in both [prev] and [curr] but with a
     * DIFFERENT [Rect] value, [flashDiff] must include that id in its result.
     */
    @Test
    fun `flashDiff flags a node whose rect changed between prev and curr`() {
        val id = NodeId.mint()
        val prev = mapOf(id to Rect(0f, 0f, 10f, 10f))
        val curr = mapOf(id to Rect(5f, 5f, 10f, 10f))

        val diff = flashDiff(prev, curr)

        assertTrue(
            id in diff,
            "flashDiff must include a node whose rect changed; id=$id not found in result=$diff",
        )
    }

    // ---- T3: flashDiff does not flag an unchanged node ----------------------

    /**
     * When a [NodeId] key maps to the EXACT-SAME [Rect] in both [prev] and [curr],
     * [flashDiff] must NOT include that id in its result.
     *
     * Guards against over-flagging: a correct implementation must not treat an
     * identical rect as a change.
     */
    @Test
    fun `flashDiff does not flag a node whose rect is unchanged`() {
        val id = NodeId.mint()
        val rect = Rect(0f, 0f, 20f, 20f)
        val prev = mapOf(id to rect)
        val curr = mapOf(id to rect)

        val diff = flashDiff(prev, curr)

        assertFalse(
            id in diff,
            "flashDiff must NOT flag a node with an identical rect; id=$id was found in result=$diff",
        )
    }

    // ---- T4: flashDiff flags a new node ------------------------------------

    /**
     * When a [NodeId] is present in [curr] but ABSENT from [prev], [flashDiff]
     * must include that id in its result (it is a new node).
     */
    @Test
    fun `flashDiff flags a node that is new in curr and absent from prev`() {
        val existingId = NodeId.mint()
        val newId = NodeId.mint()
        val prev = mapOf(existingId to Rect(0f, 0f, 10f, 10f))
        val curr =
            mapOf(
                existingId to Rect(0f, 0f, 10f, 10f),
                newId to Rect(20f, 20f, 5f, 5f),
            )

        val diff = flashDiff(prev, curr)

        assertTrue(
            newId in diff,
            "flashDiff must include a node that is new in curr; newId=$newId not found in result=$diff",
        )
    }

    // ---- T5: flashDiff handles a removed node --------------------------------

    /**
     * When a [NodeId] is present in [prev] but ABSENT from [curr], [flashDiff]
     * must NOT include that id in its result (removed nodes cannot flash) and
     * must not crash.
     *
     * Guards against including removed nodes: only ids still present in [curr]
     * can appear in the diff result.
     */
    @Test
    fun `flashDiff handles a removed node without crashing and absent from result`() {
        val removedId = NodeId.mint()
        val prev = mapOf(removedId to Rect(0f, 0f, 10f, 10f))
        val curr = emptyMap<NodeId, Rect>()

        val diff = flashDiff(prev, curr)

        assertFalse(
            removedId in diff,
            "flashDiff must NOT include a removed node; removedId=$removedId was found in result=$diff",
        )
    }

    // ---- T6: flashDiff on empty prev flags all curr nodes ------------------

    /**
     * When [prev] is empty (initial state — first mount), [flashDiff] must return
     * a set containing ALL ids present in [curr], since every node is new.
     */
    @Test
    fun `flashDiff on empty prev flags all nodes in curr`() {
        val idA = NodeId.mint()
        val idB = NodeId.mint()
        val idC = NodeId.mint()
        val curr =
            mapOf(
                idA to Rect(0f, 0f, 10f, 10f),
                idB to Rect(20f, 0f, 10f, 10f),
                idC to Rect(0f, 20f, 10f, 10f),
            )

        val diff = flashDiff(emptyMap(), curr)

        assertEquals(
            curr.keys,
            diff,
            "flashDiff with empty prev must flag every node in curr",
        )
    }

    // ---- T7: flashAlpha ramps from 1f to 0f over fadeMillis ----------------

    /**
     * [flashAlpha] must:
     * - return exactly 1f when now == start (no time has passed)
     * - return exactly 0f when now - start == fadeMillis * 1_000_000 (fully faded)
     * - return approximately 0.5f at the midpoint
     * - clamp to 0f when now is past the full fade duration
     * - clamp to 1f when now < start (negative elapsed time)
     */
    @Test
    fun `flashAlpha ramps from 1f at start to 0f at full fade and clamps at both ends`() {
        val fadeMillis = 450L
        val startNanos = 1_000_000_000L // arbitrary absolute start time

        // At t=0 (now == start): alpha must be 1f
        val atStart = flashAlpha(start = startNanos, now = startNanos, fadeMillis = fadeMillis)
        assertEquals(
            1f,
            atStart,
            "flashAlpha at now==start must be 1f; got $atStart",
        )

        // At full fade (now - start == fadeMillis * 1_000_000): alpha must be 0f
        val atFull =
            flashAlpha(
                start = startNanos,
                now = startNanos + fadeMillis * 1_000_000L,
                fadeMillis = fadeMillis,
            )
        assertEquals(
            0f,
            atFull,
            "flashAlpha at now==start+fadeMillis*1_000_000 must be 0f; got $atFull",
        )

        // At midpoint: alpha must be approximately 0.5f
        val atMid =
            flashAlpha(
                start = startNanos,
                now = startNanos + (fadeMillis * 1_000_000L) / 2L,
                fadeMillis = fadeMillis,
            )
        val midDiff = abs(0.5f - atMid)
        assertTrue(
            midDiff <= 0.01f,
            "flashAlpha at midpoint must be ~0.5f; got $atMid (diff=$midDiff)",
        )

        // Past full fade: clamps to 0f
        val pastFull =
            flashAlpha(
                start = startNanos,
                now = startNanos + fadeMillis * 2_000_000L,
                fadeMillis = fadeMillis,
            )
        assertEquals(
            0f,
            pastFull,
            "flashAlpha past full fade must clamp to 0f; got $pastFull",
        )

        // now < start (negative elapsed): clamps to 1f
        val beforeStart =
            flashAlpha(
                start = startNanos,
                now = startNanos - 1L,
                fadeMillis = fadeMillis,
            )
        assertEquals(
            1f,
            beforeStart,
            "flashAlpha with now < start must clamp to 1f; got $beforeStart",
        )
    }
}

/** Holds the fitted canvas tree and node ids for per-test assertions. */
private class FlashFixture(
    val tree: List<Renderable>,
    val containerId: NodeId,
    val shapeAId: NodeId,
    val shapeBId: NodeId,
    val slotId: NodeId,
)
