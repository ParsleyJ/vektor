package com.parsleyj.vektor.compose

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [collectSlots] is the pure walker over the projected tree that places every
 * matched [SlotMarker]; since #331 it runs on the shared `walk` seam, like the
 * twin `collectLinks` walker in [LinkActivationCollectionTest]. These tests pin
 * its current behavior — absolute-CTM placement, the single content-resolution
 * point (with a Warning when `matches`/`content` disagree), dropped-skew
 * reporting, and the ADR-0025 guarantee that a data-matching slot sees the
 * edited data, not a stale cached marker.
 */
class SlotCollectionTest {
    @Test
    fun `collectSlots places a nested marker at its absolute ctm`() {
        val bounds = Rect(0f, 0f, 5f, 5f)
        val nestedMarker = marker(bounds = bounds, ctm = Affine.translate(2f, 3f), id = "nested")
        val root: List<Renderable> =
            listOf(ancestor(ctm = Affine.translate(100f, 0f), children = listOf(nestedMarker), bounds = bounds))

        val issues = mutableListOf<SvgIssue>()
        val placed = root.collectSlots(resolverAlwaysProvidingContent()) { issues += it }

        assertEquals(1, placed.size, "exactly one SlotMarker must produce exactly one PlacedSlot")
        val slot = placed.single()
        assertEquals(
            Affine.translate(100f, 0f) * Affine.translate(2f, 3f),
            slot.info.ctm,
            "the placed slot's ctm must be the composed absolute ctm (ancestor ctm * node-local ctm)",
        )
        assertEquals(bounds, slot.info.bounds, "the placed slot's bounds must be the marker's own node-local bounds")
        assertEquals(nestedMarker.node, slot.info.node, "the placed slot must carry the marker's post-expansion source node")
        assertTrue(issues.isEmpty(), "a successfully resolved slot must report no issues")
    }

    @Test
    fun `collectSlots warns and produces no PlacedSlot when the resolver returns no content`() {
        val missingContentMarker = marker(bounds = Rect(0f, 0f, 5f, 5f), id = "no-content")
        val root: List<Renderable> = listOf(missingContentMarker)

        val issues = mutableListOf<SvgIssue>()
        val placed = root.collectSlots(resolverWithNoContent()) { issues += it }

        assertTrue(placed.isEmpty(), "a marker whose resolver returns no content must produce no PlacedSlot")
        assertEquals(1, issues.size, "exactly one issue must be reported for the missing content")
        val issue = issues.single()
        assertEquals(Severity.Warning, issue.severity, "a missing-content slot must be reported as a Warning, not thrown")
        assertTrue(
            issue.message.contains(missingContentMarker.nodeId.raw.toString()),
            "the warning must name the affected node id so the blank slot is diagnosable",
        )
    }

    @Test
    fun `collectSlots emits a PlacedSlot and a skew warning when the absolute ctm has non-trivial skew`() {
        // 0.1 rad well exceeds SLOT_SKEW_EPSILON (1e-4f).
        val skewedMarker = marker(bounds = Rect(0f, 0f, 5f, 5f), ctm = Affine.skewX(0.1f), id = "skewed")
        val root: List<Renderable> = listOf(skewedMarker)

        val issues = mutableListOf<SvgIssue>()
        val placed = root.collectSlots(resolverAlwaysProvidingContent()) { issues += it }

        assertEquals(1, placed.size, "the slot is still placed even though its skew is dropped")
        assertEquals(1, issues.size, "exactly one issue must be reported for the dropped skew")
        assertEquals(Severity.Warning, issues.single().severity, "dropped skew must be reported as a Warning, not thrown")
    }

    @Test
    fun `collectSlots emits no issue for a pure translate-scale-rotate placement`() {
        val plainMarker =
            marker(
                bounds = Rect(0f, 0f, 5f, 5f),
                ctm = Affine.translate(10f, 20f) * Affine.rotate(0.3f) * Affine.scale(2f, 2f),
                id = "plain",
            )
        val root: List<Renderable> = listOf(plainMarker)

        val issues = mutableListOf<SvgIssue>()
        val placed = root.collectSlots(resolverAlwaysProvidingContent()) { issues += it }

        assertEquals(1, placed.size)
        assertTrue(issues.isEmpty(), "a placement with no skew component must report no issues")
    }

    @Test
    fun `collectSlots reports the node data after a data edit that changes the matched value`() {
        val slotResolver =
            SlotResolver(
                keys = Unit,
                matches = { node -> node.data["slot"] != null },
                content = { { _ -> } },
            )
        val tagged =
            Build
                .document(
                    Build.svg(
                        viewBox = null,
                        children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 5f, height = 5f, id = "hero")),
                    ),
                ).set("hero", Attributes.data("slot"), "a")

        val first = VektorPipeline.renderTree(tagged, isSlot = slotResolver.matches).collectSlots(slotResolver) { }
        assertEquals(
            mapOf("slot" to "a"),
            first
                .single()
                .info.node.data,
        )

        val edited = tagged.set("hero", Attributes.data("slot"), "b")
        val second = VektorPipeline.renderTree(edited, isSlot = slotResolver.matches).collectSlots(slotResolver) { }
        assertEquals(
            mapOf("slot" to "b"),
            second
                .single()
                .info.node.data,
            "the slot must see the edited data, not the cached marker",
        )
    }

    // ---- T8: nested marker placed at its absolute ctm ----

    private fun slotSourceNode(id: String): SvgNode = Build.circle(cx = 1f, cy = 1f, r = 1f, id = id)

    // ---- T9: resolver returning no content warns and drops the slot ----

    private fun marker(
        bounds: Rect,
        ctm: Affine = Affine.identity(),
        id: String = "slot",
    ): SlotMarker =
        SlotMarker(
            nodeId = NodeId.mint(),
            ctm = ctm,
            bounds = bounds,
            node = slotSourceNode(id),
            underlyingKind = SlotUnderlyingKind.Geometry,
        )

    // ---- T10: dropped skew is warned; pure translate/scale/rotate is not ----

    private fun ancestor(
        ctm: Affine,
        children: List<Renderable>,
        bounds: Rect,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = persistentListOf(*children.toTypedArray()),
            bounds = bounds,
        )

    /** A resolver whose `content` always resolves to a (never-invoked) composable. */
    private fun resolverAlwaysProvidingContent(): SlotResolver =
        SlotResolver(
            keys = Unit,
            matches = { true },
            content = { { _ -> } },
        )

    // ---- ADR-0025: a data-matching slot reports the edited data, not a stale marker ----

    /** A resolver whose `content` always disagrees with `matches` and returns null. */
    private fun resolverWithNoContent(): SlotResolver =
        SlotResolver(
            keys = Unit,
            matches = { true },
            content = { null },
        )
}
