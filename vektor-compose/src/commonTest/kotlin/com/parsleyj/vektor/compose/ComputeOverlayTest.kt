package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import com.parsleyj.vektor.document.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Specification for `computeOverlay`.
 *
 * Fixture shape:
 *   canvasTree = [ Container(ctm=translate(10,20), children=[
 *     shapeA: PathLike(ctm=identity, localBounds=(0,0,30,15))  — no SVG id
 *     shapeB: PathLike(ctm=translate(5,5), localBounds=(0,0,20,10))  — has nodeId, no SVG id
 *   ]),
 *   slotMarker: SlotMarker(ctm=identity, bounds=(50,50,40,40), node=circle id="slot1")
 *   ]
 *
 * All nodes live in an ALREADY-FITTED canvas-space tree: the Container's ctm
 * carries the fit translation, so child absolute positions are parent.ctm * child.ctm.
 *
 * Expected absolute rects (abs = parentAbs * node.ctm, seed = identity):
 *   container: translate(10,20) * identity → translate(10,20)
 *              apply(Rect(0,0,30,20)) → Rect(10,20,30,20)    [bounds = union of children]
 *   shapeA:   translate(10,20) * identity → translate(10,20)
 *              apply(Rect(0,0,30,15)) → Rect(10,20,30,15)
 *   shapeB:   translate(10,20) * translate(5,5) → translate(15,25)
 *              apply(Rect(0,0,20,10)) → Rect(15,25,20,10)    [PROVES CTM accumulation]
 *   slotMarker: identity * identity → identity
 *              apply(Rect(50,50,40,40)) → Rect(50,50,40,40)
 */
class ComputeOverlayTest {
    // ---- shared fixture construction ----------------------------------------

    private val emptyPath = PathData(commands = persistentListOf())
    private val anyFill: ResolvedPaint =
        ResolvedPaint.Solid(
            color =
                com.parsleyj.vektor.document.paint.Color
                    .Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
        )

    private val epsilon = 1e-4f

    // ---- epsilon rect-close helper (mirrors ComposeContentFitTest style) ----

    /**
     * With `bounds=true`, each node in the tree emits an [OverlayItem] whose
     * [OverlayItem.rect] equals `abs.apply(node.localBounds)`, where `abs` is
     * the composition of all ancestor CTMs down to (and including) the node's
     * own CTM, seeded at identity.
     *
     * The critical pin: shapeB lives inside the container (ctm=translate(10,20))
     * and has its own ctm=translate(5,5). Its absolute rect must land at
     * (15,25,20,10) — NOT at (5,5,20,10) (ignoring the ancestor) and NOT at
     * (10,20,20,10) (ignoring the node's own ctm). This proves ancestor-CTM
     * accumulation is implemented correctly.
     */
    @Test
    fun `bounds true emits an OverlayItem for every node with rect at composed canvas position`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay(bounds = true))

        // Should have 4 items: container + shapeA + shapeB + slotMarker
        assertEquals(
            expected = 4,
            actual = items.size,
            message = "expected one item per node in the tree; got ${items.size}",
        )

        // Find each item by expected rect.
        // shapeA: abs = translate(10,20)*identity = translate(10,20); apply(0,0,30,15) → (10,20,30,15)
        val expectedShapeA = Rect(x = 10f, y = 20f, width = 30f, height = 15f)
        val itemA = items.firstOrNull { rectClose(actual = it.rect, expected = expectedShapeA) }
        assertNotNull(actual = itemA, message = "no OverlayItem near expected shapeA rect $expectedShapeA in $items")
            .let { a ->
                assertEquals(
                    expected = OverlayKind.NodeBounds,
                    actual = a.kind,
                    message = "shapeA must have kind NodeBounds",
                )
            }

        // shapeB: abs = translate(10,20)*translate(5,5) = translate(15,25);
        //         apply(0,0,20,10) → (15,25,20,10)
        // This is the CTM-accumulation pin — ancestor translate(10,20) must be composed in.
        val expectedShapeB = Rect(x = 15f, y = 25f, width = 20f, height = 10f)
        val itemB = items.firstOrNull { rectClose(actual = it.rect, expected = expectedShapeB) }
        assertNotNull(
            actual = itemB,
            message =
                "no OverlayItem near expected shapeB rect $expectedShapeB in $items — " +
                    "this likely means ancestor CTM was not accumulated",
        ).let { b ->
            assertEquals(
                expected = OverlayKind.NodeBounds,
                actual = b.kind,
                message = "shapeB must have kind NodeBounds",
            )
        }

        // slotMarker: abs = identity; apply(50,50,40,40) → (50,50,40,40)
        // When bounds=true, the slot also appears (kind=SlotRegion because it is a SlotMarker).
        val expectedSlot = Rect(x = 50f, y = 50f, width = 40f, height = 40f)
        val itemSlot = items.firstOrNull { rectClose(actual = it.rect, expected = expectedSlot) }
        assertNotNull(
            actual = itemSlot,
            message = "no OverlayItem near expected slotMarker rect $expectedSlot in $items",
        ).let { s ->
            assertEquals(
                expected = OverlayKind.SlotRegion,
                actual = s.kind,
                message = "slotMarker must always have kind SlotRegion",
            )
        }

        // container: abs = translate(10,20)*identity = translate(10,20);
        //            apply(Rect(0,0,30,20)) → Rect(10,20,30,20)
        // Pins the NodeBounds emit-and-transform branch for Container nodes.
        val containerItem =
            requireItemNear(
                items = items,
                expectedRect = Rect(x = 10f, y = 20f, width = 30f, height = 20f),
                nodeLabel = "container",
            )
        assertEquals(
            expected = OverlayKind.NodeBounds,
            actual = containerItem.kind,
            message = "container must have kind NodeBounds",
        )
        assertRectClose(
            expected = Rect(x = 10f, y = 20f, width = 30f, height = 20f),
            actual = containerItem.rect,
            label = "container",
        )
    }

    /**
     * With `bounds=true, ids=true`:
     * - geometry/container nodes get `label == nodeId.raw.toString()` (ruling 1).
     * - the SlotMarker gets `label == marker.node.id` when the source node
     *   carries a non-null SVG id (also ruling 1).
     */
    @Test
    fun `bounds true and ids true sets label from nodeId raw for shapes and from node id for SlotMarker`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay(bounds = true, ids = true))

        assertEquals(expected = 4, actual = items.size, message = "expected 4 items with bounds+ids; got ${items.size}")

        // shapeA label = its NodeId.raw as string
        val expectedShapeARect = Rect(x = 10f, y = 20f, width = 30f, height = 15f)
        val itemA = requireItemNear(items = items, expectedRect = expectedShapeARect, nodeLabel = "shapeA")
        assertEquals(
            expected =
                fixture.shapeA.nodeId.raw
                    .toString(),
            actual = itemA.label,
            message = "shapeA.label must be nodeId.raw.toString()",
        )

        // shapeB label = its NodeId.raw as string
        val expectedShapeBRect = Rect(x = 15f, y = 25f, width = 20f, height = 10f)
        val itemB = requireItemNear(items = items, expectedRect = expectedShapeBRect, nodeLabel = "shapeB")
        assertEquals(
            expected =
                fixture.shapeB.nodeId.raw
                    .toString(),
            actual = itemB.label,
            message = "shapeB.label must be nodeId.raw.toString()",
        )

        // slotMarker label = marker.node.id = "slot1" (ruling 1 SVG-id branch)
        val expectedSlotRect = Rect(x = 50f, y = 50f, width = 40f, height = 40f)
        val itemSlot = requireItemNear(items = items, expectedRect = expectedSlotRect, nodeLabel = "slotMarker")
        assertEquals(
            expected = "slot1",
            actual = itemSlot.label,
            message = "slotMarker.label must be marker.node.id (\"slot1\")",
        )
    }

    /**
     * With `slots=true` (and `bounds=false`):
     * - the [SlotMarker] emits exactly one [OverlayItem] with
     *   `kind == OverlayKind.SlotRegion` and `rect == marker.bounds`.
     * - non-slot nodes emit nothing (bounds flag is off).
     */
    @Test
    fun `slots true emits exactly one SlotRegion item for the SlotMarker and nothing for shapes`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay(slots = true))

        assertEquals(
            expected = 1,
            actual = items.size,
            message = "with bounds=false, slots=true: expected only the SlotMarker item; got $items",
        )

        val slotItem = items[0]
        assertEquals(expected = OverlayKind.SlotRegion, actual = slotItem.kind, message = "kind must be SlotRegion")
        assertRectClose(expected = fixture.slotMarker.bounds, actual = slotItem.rect, label = "slotMarker rect")
    }

    // ---- T1: bounds rect math + CTM accumulation ----------------------------

    /**
     * `computeOverlay(tree, DebugOverlay())` → empty list.
     *
     * Load-bearing regression net: pins that the all-off case always returns
     * an empty list even after the implementation is complete.
     */
    @Test
    fun `DebugOverlay all-off default returns empty list`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay())
        assertEquals(
            expected = emptyList(),
            actual = items,
            message = "DebugOverlay() all-off must produce an empty list",
        )
    }

    // ---- T2: id labels ------------------------------------------------------

    /**
     * With `bounds=true`:
     * - a [Container] itself appears in the output (one item for the container).
     * - each of its children also appears (N child items).
     * - a [SlotMarker] (which has no children to recurse into) appears once.
     *
     * For the fixture: 1 container + 2 children + 1 slot = 4 items total.
     * The container is NOT double-counted; the slot is NOT double-counted.
     */
    @Test
    fun `bounds true recurses into Container and does not double-emit any node`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay(bounds = true))

        assertEquals(
            expected = 4,
            actual = items.size,
            message = "expected exactly 4 items (container + shapeA + shapeB + slotMarker); got ${items.size}",
        )

        // Verify there is exactly one SlotRegion item (the SlotMarker is not doubled).
        val slotItems = items.filter { it.kind == OverlayKind.SlotRegion }
        assertEquals(
            expected = 1,
            actual = slotItems.size,
            message = "SlotMarker must appear exactly once; got $slotItems",
        )

        // Verify there are exactly 3 NodeBounds items (container + shapeA + shapeB).
        val boundsItems = items.filter { it.kind == OverlayKind.NodeBounds }
        assertEquals(expected = 3, actual = boundsItems.size, message = "expected 3 NodeBounds items; got $boundsItems")
    }

    // ---- T3: slot region + kind ---------------------------------------------

    /**
     * With `bounds=true, ids=false`: every [OverlayItem.label] is `null`.
     *
     * Load-bearing regression net: pins the ids=false invariant. The real
     * discrimination for ids=false is the contrast with T2, which asserts
     * specific non-null labels when ids=true.
     */
    @Test
    fun `bounds true and ids false produces items with label null on every OverlayItem`() {
        val fixture = makeTree()
        val items = computeOverlay(canvasTree = fixture.tree, overlay = DebugOverlay(bounds = true, ids = false))

        // After green phase: 4 items; each label must be null.
        val withLabels = items.filter { it.label != null }
        assertEquals(
            expected = emptyList(),
            actual = withLabels,
            message = "with ids=false, no OverlayItem may carry a non-null label; violators: $withLabels",
        )
    }

    // ---- T4: all-off default ------------------------------------------------

    /**
     * Builds the shared fitted canvas tree used by most tests.
     *
     * Returns the individual nodes alongside the tree so tests can assert on
     * node identity (nodeId, bounds) without walking the list themselves.
     */
    private fun makeTree(): CanvasTreeFixture {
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
                bounds = Rect(x = 0f, y = 0f, width = 30f, height = 15f),
            )

        // shapeB has a local translate of (5,5) WITHIN the container — its absolute
        // position will be translate(10,20)*translate(5,5) = translate(15,25).
        val shapeB =
            PathLike(
                nodeId = shapeBId,
                ctm = Affine.translate(tx = 5f, ty = 5f),
                path = emptyPath,
                fill = anyFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = Rect(x = 0f, y = 0f, width = 20f, height = 10f),
            )

        // Container bounds: union of children in container-local space.
        // shapeA maps to (0,0,30,15); shapeB maps to (5,5,20,10) → right=25,bottom=15.
        // union → Rect(0,0,30,20) (shapeA dominates on width; bottom=max(15,15)=15 but
        // container was authored with height=20 to give the parent a tall bounding box).
        val containerBounds = Rect(x = 0f, y = 0f, width = 30f, height = 20f)

        val container =
            Container(
                nodeId = containerId,
                ctm = Affine.translate(tx = 10f, ty = 20f),
                children = persistentListOf(shapeA, shapeB),
                bounds = containerBounds,
            )

        // slotMarker: source node is a circle with SVG id "slot1".
        val slotSourceNode = Build.circle(cx = 60f, cy = 70f, r = 10f, id = "slot1")
        val slotMarker =
            SlotMarker(
                nodeId = slotId,
                ctm = Affine.identity(),
                bounds = Rect(x = 50f, y = 50f, width = 40f, height = 40f),
                node = slotSourceNode,
                underlyingKind = SlotUnderlyingKind.Geometry,
            )

        val tree: List<Renderable> = listOf(container, slotMarker)
        return CanvasTreeFixture(
            tree = tree,
            container = container,
            shapeA = shapeA,
            shapeB = shapeB,
            slotMarker = slotMarker,
        )
    }

    // ---- T5: container recursion / no double-emit ---------------------------

    private fun assertRectClose(
        expected: Rect,
        actual: Rect,
        label: String,
    ) {
        assertClose(expected = expected.x, actual = actual.x, message = "$label.x")
        assertClose(expected = expected.y, actual = actual.y, message = "$label.y")
        assertClose(expected = expected.width, actual = actual.width, message = "$label.width")
        assertClose(expected = expected.height, actual = actual.height, message = "$label.height")
    }

    // ---- T6: labels omitted when ids=false ----------------------------------

    private fun assertClose(
        expected: Float,
        actual: Float,
        message: String,
    ) {
        if (abs(x = expected - actual) > epsilon) {
            fail(
                message =
                    "$message: expected <$expected> but got <$actual>" +
                        " (diff=${abs(x = expected - actual)}, epsilon=$epsilon)",
            )
        }
    }

    // ---- private helpers ----------------------------------------------------

    /** True when [actual] is within [epsilon] of [expected] on all four components. */
    private fun rectClose(
        actual: Rect,
        expected: Rect,
    ): Boolean =
        abs(x = actual.x - expected.x) <= epsilon &&
            abs(x = actual.y - expected.y) <= epsilon &&
            abs(x = actual.width - expected.width) <= epsilon &&
            abs(x = actual.height - expected.height) <= epsilon

    /**
     * Find the [OverlayItem] whose rect is close to [expectedRect], failing the
     * test with a descriptive message if none is found.
     */
    private fun requireItemNear(
        items: List<OverlayItem>,
        expectedRect: Rect,
        nodeLabel: String,
    ): OverlayItem {
        val found = items.firstOrNull { rectClose(actual = it.rect, expected = expectedRect) }
        return found ?: fail(
            message = "no OverlayItem near expected $nodeLabel rect $expectedRect in $items",
        )
    }
}

/** Holds the fitted canvas tree and references to each node for per-test assertions. */
private class CanvasTreeFixture(
    val tree: List<Renderable>,
    val container: Container,
    val shapeA: PathLike,
    val shapeB: PathLike,
    val slotMarker: SlotMarker,
)
