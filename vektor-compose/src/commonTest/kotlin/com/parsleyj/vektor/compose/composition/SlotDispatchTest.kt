package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotInfo
import com.parsleyj.vektor.compose.SlotResolver
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compose UI verification for slot dispatch. Each test mounts
 * `Vektor` with a `slotResolver` and asserts on the live composition —
 * placement, replacement, the recomposition-skip hard gate, SlotInfo
 * correctness, nesting, pointer input, and clip-to-bounds.
 *
 * The viewBox is 100×100 over a 100.dp canvas throughout, so one viewBox
 * unit maps to one dp regardless of the test density (the viewBox→pixel
 * fit and the dp→pixel density cancel) — position assertions are in dp.
 * Pixel tests capture the canvas tag and sample by fraction of the
 * captured bitmap, so they too are density-agnostic. Desktop/JVM is the
 * hard gate; the same sources compile and run on the other Compose MP
 * targets where a UI-test runner exists.
 */
@OptIn(ExperimentalTestApi::class)
class SlotDispatchTest {
    private fun oneShapeDoc(id: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f, style = Style(fill = Paint.Solid(TestColors.RED)), id = id)
            }
        }

    // 1 — the slot lands where its source node sits.
    @Test
    fun slot_renders_at_matched_node_position() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = remember { tagSlot("target", "slot") },
                    )
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas").getUnclippedBoundsInRoot()
            val slot = onNodeWithTag("slot").getUnclippedBoundsInRoot()
            assertEquals(20f, (slot.left - canvas.left).value, 2f, "slot left ≈ node x")
            assertEquals(30f, (slot.top - canvas.top).value, 2f, "slot top ≈ node y")
            assertEquals(40f, (slot.right - slot.left).value, 2f, "slot width ≈ node width")
            assertEquals(40f, (slot.bottom - slot.top).value, 2f, "slot height ≈ node height")
        }

    // 2 — a null resolver leaves the node on the canvas; no slot composes.
    @Test
    fun null_resolver_emits_no_slot() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = slotResolver { null },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertDoesNotExist()
        }

    // 3 — the slot REPLACES the node (the underlying shape is not drawn).
    @Test
    fun slot_replaces_the_underlying_shape() {
        // Baseline: with no slot the red rect paints at the centre.
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize())
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f, "baseline: rect paints red; got $c")
        }
        // With an EMPTY slot the same centre is background — the rect was replaced.
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = remember { emptySlot("target") },
                    )
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green > 0.8f && c.blue > 0.8f, "slotted: centre is background, not red; got $c")
        }
    }

    // 4 — HARD GATE: mutating an unrelated sibling does not recompose the slot.
    @Test
    fun unrelated_mutation_does_not_recompose_the_slot() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val otherId = doc.root.children[1].nodeId
            val docState = mutableStateOf(doc)
            val counter = SlotRecompositionCounter()

            setContent {
                val resolver = remember { countingSlot("slot", counter) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, counter.count, "slot composes exactly once at mount")

            repeat(5) { i ->
                docState.value = docState.value.set(otherId, SvgCircle.R, 11f + i)
                waitForIdle()
            }
            assertEquals(1, counter.count, "unrelated sibling mutation must NOT recompose the slot")
        }

    // 5 — mutating the slot's OWN node does recompose it.
    @Test
    fun own_node_mutation_recomposes_the_slot() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val slottedId = doc.root.children[0].nodeId
            val docState = mutableStateOf(doc)
            val counter = SlotRecompositionCounter()

            setContent {
                val resolver = remember { countingSlot("slot", counter) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, counter.count, "slot composes once at mount")

            docState.value = docState.value.set(slottedId, SvgCircle.R, 15f)
            waitForIdle()
            assertTrue(counter.count > 1, "mutating the slot's own node recomposes it; got ${counter.count}")
        }

    // 6 — the slot composable receives the node's bounds in its SlotInfo.
    @Test
    fun slot_receives_correct_bounds() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        rect(x = 10f, y = 10f, width = 40f, height = 30f, id = "target")
                    }
                }
            setContent {
                Vektor(
                    document = doc,
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { boundsLabelSlot("target") },
                )
            }
            waitForIdle()
            onNodeWithText("40x30").assertExists()
        }

    // 7 — a nested Vektor (with its own slot) composes inside the outer slot.
    @Test
    fun nested_vektor_inside_a_slot() =
        runComposeUiTest {
            val inner = oneShapeDoc("inner-target")
            val outer = oneShapeDoc("outer-target")
            setContent {
                val innerResolver = remember { tagSlot("inner-target", "inner") }
                val outerResolver =
                    remember {
                        resolverFor("outer-target") { _ ->
                            Vektor(inner, Modifier.fillMaxSize(), slotResolver = innerResolver)
                        }
                    }
                Box(Modifier.size(100.dp)) {
                    Vektor(outer, Modifier.fillMaxSize(), slotResolver = outerResolver)
                }
            }
            waitForIdle()
            onNodeWithTag("inner").assertExists()
        }

    // 8 — pointer input reaches the slot composable.
    @Test
    fun pointer_input_flows_to_the_slot() =
        runComposeUiTest {
            var clicked by mutableStateOf(false)
            setContent {
                val resolver =
                    remember {
                        resolverFor("target") { _ ->
                            Box(Modifier.fillMaxSize().testTag("btn").clickable { clicked = true })
                        }
                    }
                Vektor(oneShapeDoc("target"), Modifier.size(100.dp), slotResolver = resolver)
            }
            waitForIdle()
            onNodeWithTag("btn").performClick()
            waitForIdle()
            assertTrue(clicked, "clicking the slot fired its onClick")
        }

    // 10 — SINGLE RESOLUTION (issue #45, acceptance #1/#2): at a stable
    // mount the resolver's returned content composes exactly ONCE per slot.
    // Characterization pin for the "resolve once / no dual lookup" structure
    // — the content is materialized a single time, not twice (once for the
    // projection match and again in the overlay loop). It must stay true
    // after content moves into the collectSlots walk.
    @Test
    fun slot_content_materialized_once_at_mount() =
        runComposeUiTest {
            val compositions = SlotRecompositionCounter()
            setContent {
                Vektor(
                    document = oneShapeDoc("target"),
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { countingSlot("target", compositions) },
                )
            }
            waitForIdle()
            assertEquals(1, compositions.count, "slot content composes exactly once at a stable mount")
        }

    // 11 — SINGLE RESOLUTION, NO DOUBLE MATERIALIZATION across an unrelated
    // mutation (issue #45, acceptance #1/#2 + the #4 skip contract): when an
    // unrelated sibling re-projects (new canvasTree), the slot's content is
    // still materialized exactly once — the overlay loop only PLACES the
    // single resolved content, it does not compose it twice. Pairs with #4:
    // #4 pins "no recompose on unrelated mutation"; this pins that even when
    // a re-projection DOES occur the content is not double-materialized.
    @Test
    fun slot_content_not_double_materialized_across_unrelated_mutation() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val otherId = doc.root.children[1].nodeId
            val docState = mutableStateOf(doc)
            val compositions = SlotRecompositionCounter()
            setContent {
                val resolver = remember { countingSlot("slot", compositions) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, compositions.count, "slot content materializes once at mount")

            docState.value = docState.value.set(otherId, SvgCircle.R, 15f)
            waitForIdle()
            assertEquals(
                1,
                compositions.count,
                "an unrelated mutation must not re-materialize (double-resolve) the slot's content",
            )
        }

    // 9 — the slot clips to the node bounds by default.
    @Test
    fun slot_clips_to_bounds_by_default() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        rect(x = 40f, y = 40f, width = 20f, height = 20f, id = "target")
                    }
                }
            setContent {
                val resolver =
                    remember {
                        resolverFor("target") { _ ->
                            Box(Modifier.requiredSize(1000.dp).background(Color.Red))
                        }
                    }
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(doc, Modifier.fillMaxSize(), slotResolver = resolver)
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            // Inside the node bounds (centre) the oversized red box shows; far
            // outside (a corner) it must be clipped away, leaving background.
            val centre = px[px.width / 2, px.height / 2]
            val corner = px[px.width / 20, px.height / 20]
            assertTrue(centre.red > 0.8f && centre.green < 0.3f, "slot content fills its bounds; got $centre")
            assertTrue(
                corner.red > 0.8f && corner.green > 0.8f && corner.blue > 0.8f,
                "oversized content is clipped to bounds; corner is background, got $corner",
            )
        }

    // ───────────────────────────────────────────────────────────────────
    // Issue #46 — the slot fast-path/overlay desync.
    //
    // The resolver is consulted at two sites that the fix unifies:
    //   A) projection (Site A) decides whether a node becomes a SlotMarker;
    //   B) collectSlots (Site B) resolves each marker's content.
    // The fix re-keys projection on `slotResolver.keys` (so a behaviour
    // change re-projects) and surfaces the projected-slot-but-null-content
    // case as an SvgIssue Warning instead of swallowing it.
    //
    // CALIBRATION (measured in a throwaway worktree on both the current and
    // the planned-green code) drove the RED-vs-characterization split below:
    //  • #12 is a CHARACTERIZATION. There is NO public-`Vektor`-surface
    //    assertion that flips RED→GREEN for re-projection. A `keys` change
    //    requires a new `SlotResolver` instance (`keys` is an immutable
    //    constructor val), and the CURRENT code already keys projection on
    //    the resolver's REFERENCE identity (`remember(slotResolver) { … }`),
    //    so rebuilding the resolver re-projects on the buggy code TOO — the
    //    slot appears after the flip on both versions. The frozen-reference
    //    mirror (a `remember {}` resolver whose matcher closes over state)
    //    never re-projects on EITHER version, because the fix's re-key is
    //    driven by `keys`, which is frozen when the reference is frozen. So
    //    #12 pins the contract the fix MUST keep: a `keys`-driven behaviour
    //    flip re-projects the slot. It would go RED only if projection broke
    //    outright. See #46-plan §4 RED 1 and the "transitional reproduction"
    //    note there.
    //  • #13 is a CHARACTERIZATION. The overlay path is documented to
    //    recompose on resize (BoxWithConstraints relayout), and the matcher
    //    is in fact re-invoked per resize frame on BOTH versions, so a
    //    re-projection COUNT assertion would be RED on both (a broken test).
    //    #13 instead pins the user-visible invariant a stable matcher keeps:
    //    the slot stays present and singular across resizes.
    //  • #14 is RED-now → GREEN-after-fix: today the null-content branch is
    //    swallowed (`?.let`), so no issue is delivered; the fix reports a
    //    Warning.
    // ───────────────────────────────────────────────────────────────────

    // 12 — CHARACTERIZATION (issue #46, Desync 1): a behaviour-changing
    // matcher paired with a changing `keys` re-projects, so the slot appears
    // once the matcher starts accepting the node. Pins the re-key contract;
    // see the calibration note above for why this is not a RED driver.
    @Test
    fun keys_driven_behaviour_change_projects_the_slot() =
        runComposeUiTest {
            val on = mutableStateOf(false)
            setContent {
                // `keys = on.value` rebuilds the resolver when the matcher's
                // decision flips, the idiomatic re-key the typed API documents.
                val resolver =
                    remember(on.value) {
                        slotResolver(keys = on.value) { node ->
                            if (on.value && node.id == "target") {
                                @Composable { _: SlotInfo -> Box(Modifier.fillMaxSize().testTag("slot")) }
                            } else {
                                null
                            }
                        }
                    }
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize(), slotResolver = resolver)
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertDoesNotExist()
            on.value = true
            waitForIdle()
            onNodeWithTag("slot").assertExists()
        }

    // 13 — CHARACTERIZATION (issue #46, acceptance #3): a stable matcher
    // (stable `keys`) keeps the slot present and singular across a sequence
    // of resizes — the slot is neither lost nor duplicated. (The overlay
    // path recomposes on resize by design — Vektor's overlay KDoc — so a
    // re-projection COUNT pin would be RED on both versions; this pins the
    // user-visible invariant instead. See the calibration note above.)
    @Test
    fun stable_matcher_keeps_the_slot_across_resizes() =
        runComposeUiTest {
            val sizePx = mutableStateOf(100)
            setContent {
                val resolver = remember { tagSlot("target", "slot") }
                Box(Modifier.size(sizePx.value.dp).testTag("canvas")) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize(), slotResolver = resolver)
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
            repeat(5) { i ->
                sizePx.value = 100 + i + 1
                waitForIdle()
            }
            // Exactly one slot survives the resize sequence (not lost, not
            // duplicated by a spurious re-projection).
            onNodeWithTag("slot").assertExists()
        }

    // 14 — RED-now → GREEN-after-fix (issue #46, Desync 2): a resolver whose
    // `matches` accepts a node but whose `content` returns null for it (a
    // matcher/content-factory disagreement) reaches the swallow path. The
    // fix surfaces a Warning to `onIssue` instead of silently rendering
    // nothing. RED today: `accumulateSlots`'s `?.let` drops the null branch,
    // so no issue is delivered and `issues` stays empty.
    @Test
    fun matched_but_null_content_emits_a_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                // Explicit primary constructor: matches says "slot", content
                // declines — the contract-violating disagreement the fix must
                // diagnose.
                val resolver =
                    remember {
                        SlotResolver(
                            keys = Unit,
                            matches = { node -> node.id == "target" },
                            content = { _ -> null },
                        )
                    }
                Vektor(
                    document = oneShapeDoc("target"),
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                    onIssue = { issues += it },
                )
            }
            waitForIdle()
            // No slot is overlaid (content was null) and no shape is painted
            // for the node (projection pruned it) — the ONLY signal must be
            // the issue, so the blank slot is diagnosable rather than silent.
            onNodeWithTag("slot").assertDoesNotExist()
            assertTrue(
                issues.any { it.severity == Severity.Warning && "slot matched" in it.message },
                "projected-slot-but-null-content must surface a Warning; got $issues",
            )
        }

    // ───────────────────────────────────────────────────────────────────
    // Issue #48 — surface dropped skew on slot placement via onIssue.
    //
    // A slot is placed through Modifier.graphicsLayer, whose scope exposes
    // only translate/scale/rotation — there is no skew/shear term. So when
    // a placed slot's absolute CTM carries a non-trivial skew (an ancestor
    // SVG transform shears it), the skew is structurally dropped: the slot
    // is placed UNSHEARED. The change is purely ADDITIVE — it does not
    // re-introduce the shear (impossible here) but emits a Warning SvgIssue
    // so the dropped skew is diagnosable instead of silent. Non-skew slots
    // are unchanged (epsilon-gated), so they must NOT produce a false
    // positive. The two tests below pin both halves.
    // ───────────────────────────────────────────────────────────────────

    // 15 — RED-now → GREEN-after-fix (issue #48): a slot whose ancestor
    // chain applies a non-trivial skew is still PLACED (graphicsLayer
    // cannot shear, so the placement is unsheared and the slot exists), and
    // the dropped skew is surfaced as a Warning SvgIssue via onIssue. RED
    // today: the placement decompose's `skewX` is read by no one, so the
    // skew is silently dropped and `issues` carries no skew warning.
    @Test
    fun slot_under_skew_emits_a_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val document =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        g(transform = Affine.skewX(0.3f)) {
                            rect(x = 20f, y = 30f, width = 40f, height = 40f, id = "target")
                        }
                    }
                }
            setContent {
                Vektor(
                    document = document,
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { tagSlot("target", "slot") },
                    onIssue = { issues += it },
                )
            }
            waitForIdle()
            // The slot is still placed (graphicsLayer cannot shear, so the
            // placement is unsheared) — placement is unchanged.
            onNodeWithTag("slot").assertExists()
            // The dropped skew must be the diagnosable signal.
            assertTrue(
                issues.any { it.severity == Severity.Warning && "skew" in it.message },
                "a slot under a skewed transform must surface a Warning naming the dropped skew; got $issues",
            )
        }

    // 16 — CHARACTERIZATION (issue #48): a slot with NO skew on its ancestor
    // chain (translate-only placement) must NOT emit a skew Warning — the
    // epsilon gate has no false positive. Green both before and after the
    // fix: pins that the additive warning is gated to genuinely skewed
    // placements only and leaves the existing issue stream of ordinary
    // slots untouched.
    @Test
    fun non_skew_slot_emits_no_skew_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(
                    document = oneShapeDoc("target"),
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { tagSlot("target", "slot") },
                    onIssue = { issues += it },
                )
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
            assertTrue(
                issues.none { it.severity == Severity.Warning && "skew" in it.message },
                "a slot with no skew on its ancestor chain must not emit a skew Warning; got $issues",
            )
        }
}

/** Recomposition tally for a slot; `@Stable` so the slot stays skip-eligible. */
@Stable
private class SlotRecompositionCounter {
    var count: Int = 0
}

/**
 * A slot whose body bumps [counter] once per (re)composition. It takes
 * [info] so its skippability is tied to the slot's SlotInfo: an
 * unrelated mutation re-projects to an equal info and the enclosing
 * SlotBox skips this body (count unchanged); a mutation to the slot's
 * OWN node changes info and re-runs it (count bumps). A counter-only
 * slot would be independently skip-eligible and never observe the
 * SlotBox recomposing.
 */
@Composable
private fun CountingSlot(
    counter: SlotRecompositionCounter,
    info: SlotInfo,
) {
    SideEffect { counter.count++ }
    BasicText("slot ${info.node.id}")
}

/**
 * Build a [SlotResolver] matching the node whose `id` is [matchId],
 * returning [content]. Defined as a file-level factory so the resolver
 * and its content lambda have stable identity once `remember`ed.
 */
private fun resolverFor(
    matchId: String,
    content: @Composable (SlotInfo) -> Unit,
): SlotResolver = slotResolver { node -> if (node.id == matchId) content else null }

private fun tagSlot(
    matchId: String,
    tag: String,
): SlotResolver = resolverFor(matchId) { _ -> Box(Modifier.fillMaxSize().testTag(tag)) }

private fun emptySlot(matchId: String): SlotResolver = resolverFor(matchId) { _ -> }

private fun countingSlot(
    matchId: String,
    counter: SlotRecompositionCounter,
): SlotResolver = resolverFor(matchId) { info -> CountingSlot(counter, info) }

private fun boundsLabelSlot(matchId: String): SlotResolver =
    resolverFor(matchId) { info ->
        BasicText("${info.bounds.width.toInt()}x${info.bounds.height.toInt()}", Modifier.testTag("info"))
    }
