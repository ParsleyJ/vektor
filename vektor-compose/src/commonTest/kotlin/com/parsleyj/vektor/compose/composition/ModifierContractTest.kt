package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotInfo
import com.parsleyj.vektor.compose.SlotResolver
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.paint.Color as VektorColor

/**
 * Issue #49 — the modifier-attachment contract across `Vektor`'s fast
 * (no-slot) and overlay (slotted) paths.
 *
 * `Vektor` selects its node tree on the INTERNAL, data-dependent
 * `hasSlots` flag: today the caller `modifier` attaches to a bare
 * `Canvas` on the no-slot path but to a `BoxWithConstraints` on the slot
 * path. Same inputs + same modifier therefore yield two different
 * layout/measurement behaviours, picked by a detail the caller cannot
 * see. The fix wraps both in a single outer `Box(modifier)` so the
 * caller modifier always attaches to the same node.
 *
 * The discriminator used by [caller_modifier_attaches_to_same_node_regardless_of_hasSlots]
 * is `wrapContentSize()`: a bare `Canvas` reports ZERO intrinsic content
 * size, so `wrapContentSize` collapses the no-slot node to 0×0; a
 * `BoxWithConstraints` reports its (filling) content's size, so the slot
 * node measures to the parent's 200dp. Measured in a throwaway worktree
 * on both the current code and the planned Shape-A unify:
 *   • current : no-slot wrap = 0×0,     slot wrap = 200×200  (DIVERGE → RED)
 *   • unified : no-slot wrap = 200×200,  slot wrap = 200×200  (MATCH  → GREEN)
 * A pure `.size(120.dp).padding(20.dp)` bounds assertion does NOT diverge
 * (both report 120×120), so it cannot be the RED driver — `wrapContentSize`
 * is the load-bearing choice.
 *
 * The characterizations pin behaviour that must survive the refactor
 * (all GREEN before and after): both paths still render, and the no-slot
 * path adds no spurious recomposition at a stable mount. The stronger
 * no-recompose-ON-RESIZE guard is intentionally omitted: a resize- or
 * mutation-then-waitForIdle step is the documented Skiko never-idle hang
 * on this module (shared with SlotDispatchTest #13) — calibration
 * confirmed even a single such step wedges the worker here. See the
 * note on [no_slot_path_adds_no_spurious_recomposition_at_mount].
 */
@OptIn(ExperimentalTestApi::class)
class ModifierContractTest {
    private val red = VektorColor.Resolved(1f, 0f, 0f, 1f)

    private fun oneShapeDoc(id: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f, style = Style(fill = Paint.Solid(red)), id = id)
            }
        }

    // RED 1 (RED-now → GREEN-after): the caller modifier attaches to the
    // SAME node regardless of `hasSlots`. With `wrapContentSize()` the
    // tagged node measures to its intrinsic content size; a bare Canvas
    // (no-slot) has none (0×0) while a BoxWithConstraints (slotted) fills
    // the 200dp parent (200×200). After the Box unify both wrap the same
    // `fillMaxSize` content and measure identically. The test asserts the
    // no-slot bounds equal the slotted bounds (both 200×200) — RED today
    // because the no-slot Canvas collapses to 0×0.
    @Test
    fun caller_modifier_attaches_to_same_node_regardless_of_hasSlots() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(200.dp)) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.testTag("vektor").wrapContentSize(),
                        slotResolver = slotResolver { null },
                    )
                }
            }
            waitForIdle()
            // The caller modifier attaches to a node that measures to the
            // parent's 200dp — identical to the slotted case below.
            onNodeWithTag("vektor")
                .assertWidthIsEqualTo(200.dp)
                .assertHeightIsEqualTo(200.dp)
        }

    @Test
    fun caller_modifier_attaches_to_same_node_with_slots() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(200.dp)) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.testTag("vektor").wrapContentSize(),
                        slotResolver = remember { contractTagSlot("target", "slot") },
                    )
                }
            }
            waitForIdle()
            // The slotted path already measures to 200dp on current code;
            // this is the fixed reference the no-slot case must match. It is
            // GREEN before and after — pairing the RED driver with the value
            // it is required to converge on.
            onNodeWithTag("vektor")
                .assertWidthIsEqualTo(200.dp)
                .assertHeightIsEqualTo(200.dp)
        }

    // Characterization (stay GREEN): both paths still RENDER. The no-slot
    // path paints the shape (centre pixel red); the slotted path overlays
    // its slot composable (testTag present). Pins the rendered output
    // across the refactor.
    @Test
    fun no_slot_path_still_paints_the_shape() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize())
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(
                c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f,
                "no-slot path paints the red rect at centre; got $c",
            )
        }

    @Test
    fun slot_path_still_overlays_its_content() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = remember { contractTagSlot("target", "slot") },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
        }

    // Characterization (stay GREEN): the no-slot path adds no spurious
    // recomposition at a stable mount — a sibling composed alongside the
    // no-slot Vektor runs its body exactly once. This is the acceptance-#2
    // guard against the unify accidentally wrapping the common no-slot path
    // in machinery that re-runs the surrounding content during the initial
    // layout/measure pass. The @Stable SideEffect counter must be 1.
    //
    // NOTE ON SCOPE: this asserts the STABLE-MOUNT invariant only, with no
    // post-mount state change. The stronger "no recompose on RESIZE" guard
    // (which would most directly reject an "always BoxWithConstraints" /
    // Shape-B unify) is intentionally NOT driven here: a resize- or
    // mutation-then-waitForIdle step is the documented Skiko never-idle
    // hang on this module (the spinner shared with SlotDispatchTest #13) —
    // calibration in a worktree confirmed even a single such step wedges,
    // and the established-green VektorComposeTest mutation test wedges in
    // the same degraded worker. Choosing Shape A over Shape B for the
    // resize profile is the plan's GREEN responsibility (the plan mandates
    // Shape A and rejects Shape B explicitly); this test pins only what can
    // be asserted without the hang.
    @Test
    fun no_slot_path_adds_no_spurious_recomposition_at_mount() =
        runComposeUiTest {
            val sibling = ContractRecompositionCounter()
            setContent {
                Column {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.size(100.dp),
                    )
                    ContractSibling(sibling)
                }
            }
            waitForIdle()
            assertEquals(
                1,
                sibling.count,
                "a stable no-slot mount composes the sibling exactly once; got ${sibling.count}",
            )
        }
}

/** Recomposition tally; `@Stable` so the holder stays skip-eligible. */
@Stable
private class ContractRecompositionCounter {
    var count: Int = 0
}

@Composable
private fun ContractSibling(counter: ContractRecompositionCounter) {
    SideEffect { counter.count++ }
    BasicText("sibling")
}

/**
 * A [SlotResolver] matching the node whose `id` is [matchId], overlaying a
 * tagged [Box]. Declared private to this file — the SlotDispatchTest
 * helpers of the same intent are private to that file.
 */
private fun contractTagSlot(
    matchId: String,
    tag: String,
): SlotResolver = slotResolver { node -> if (node.id == matchId) contractSlotContent(tag) else null }

private fun contractSlotContent(tag: String): @Composable (SlotInfo) -> Unit = { _ -> Box(Modifier.fillMaxSize().testTag(tag)) }
