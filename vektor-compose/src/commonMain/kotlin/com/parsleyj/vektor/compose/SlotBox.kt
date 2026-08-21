package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import kotlin.math.PI
import kotlin.math.roundToInt

/**
 * Radian threshold above which a placed slot's dropped skew is reported as a
 * Warning; below it, decompose round-trip noise on translate/scale/rotation
 * slots is ignored so no false positive fires.
 */
private const val SLOT_SKEW_EPSILON = 1e-4f

/**
 * Lay the slot [content] over the canvas at the place its source node
 * occupies. The box is a [Layout] sized to the node-local bounds (in
 * pixels), wrapped in a [graphicsLayer] that scales/rotates/translates
 * it into canvas space via [slotPlacement] and `clip`s overflow to those
 * bounds (the default clip-to-bounds). The child is measured at fixed
 * bounds so a slot-filling composable fills the box; a child that
 * forces a larger size overflows and is clipped.
 *
 * `transformOrigin` is the top-left, matching the marker's bounds
 * origin, so scale and rotation pivot where the node sits rather than
 * about the box centre.
 *
 * Hit bounds track the visible box: the slot [content] runs under a
 * [SlotViewConfiguration] that reports a zero `minimumTouchTargetSize`,
 * so a small slot does not pick up the framework's 48dp accessibility
 * hit-slop. That slop expands the hit region at hit-test time and is
 * NOT bounded by the `clip` above, so without this a tiny slot would
 * present a touch area larger than its visible bounds; the slot author
 * owns the interactive size via the source node's geometry instead.
 *
 * Skip-eligibility (the recomposition gate): both parameters are stable
 * — [info] is `@Immutable` and [content] is resolved once in
 * [collectSlots] during the projection walk and carried on its
 * [PlacedSlot] — so an unrelated mutation that re-projects to a
 * value-equal [info] skips this composable entirely.
 */
@Composable
internal fun SlotBox(
    info: SlotInfo,
    content: @Composable (SlotInfo) -> Unit,
) {
    val placement = remember(info.bounds, info.ctm) { slotPlacement(info.bounds, info.ctm) }
    Layout(
        content = {
            // Run the slot content with the slot's zeroed minimum touch target
            // (see the KDoc): its hit region then matches the visible box
            // rather than the framework's 48dp accessibility minimum, which the
            // `clip` below does not bound.
            val viewConfiguration = LocalViewConfiguration.current
            val slotViewConfiguration =
                remember(viewConfiguration) { SlotViewConfiguration(viewConfiguration) }
            CompositionLocalProvider(LocalViewConfiguration provides slotViewConfiguration) {
                content(info)
            }
        },
        modifier = Modifier.placedAt(placement, clip = true),
    ) { measurables, _ ->
        val childConstraints = Constraints.fixed(placement.widthPx, placement.heightPx)
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(placement.widthPx, placement.heightPx) {
            for (placeable in placeables) placeable.place(0, 0)
        }
    }
}

/**
 * The [graphicsLayer] that positions a [SlotBox] / [LinkOverlayBox]'s
 * [Layout] node at [placement] — translate/scale/rotate decomposed from the
 * absolute CTM, pivoting at the top-left ([TransformOrigin] `(0f, 0f)`) so
 * the node's local origin (the [placement]'s bounds top-left) lands exactly
 * where [slotPlacement] computed it. [clip] is `true` for a [SlotBox] (its
 * content must not paint outside the source node's bounds) and `false` for
 * a [LinkOverlayBox] (which paints nothing itself, so there is nothing to
 * clip).
 */
internal fun Modifier.placedAt(
    placement: SlotPlacement,
    clip: Boolean,
): Modifier =
    this.graphicsLayer {
        transformOrigin = TransformOrigin(0f, 0f)
        translationX = placement.translationX
        translationY = placement.translationY
        scaleX = placement.scaleX
        scaleY = placement.scaleY
        rotationZ = placement.rotationDegrees
        this.clip = clip
    }

/**
 * A [ViewConfiguration] that delegates everything to [delegate] except
 * [minimumTouchTargetSize], which it reports as [DpSize.Zero] so slot
 * content's hit region matches its visible bounds instead of the
 * framework's 48dp accessibility minimum. See [SlotBox].
 */
private class SlotViewConfiguration(
    delegate: ViewConfiguration,
) : ViewConfiguration by delegate {
    override val minimumTouchTargetSize: DpSize get() = DpSize.Zero
}

/**
 * The [graphicsLayer] terms that place a [bounds]-sized box under the
 * absolute [ctm].
 *
 * The box's local origin is the node-local [bounds] top-left, so the
 * placement decomposes `ctm · translate(bounds)`: same linear part as
 * [ctm], but its translation is `ctm · boundsTopLeft` — exactly where the
 * box origin lands. SVG skew on a slot's transform chain is dropped (the
 * discrete graphicsLayer terms carry no skew term); the slot placement
 * supports translation, scale, and rotation.
 */
internal fun slotPlacement(
    bounds: Rect,
    ctm: Affine,
): SlotPlacement {
    val placed = ctm * Affine.translate(bounds.x, bounds.y)
    val d = placed.decompose()
    return SlotPlacement(
        widthPx = bounds.width.roundToInt().coerceAtLeast(0),
        heightPx = bounds.height.roundToInt().coerceAtLeast(0),
        translationX = d.translate.x,
        translationY = d.translate.y,
        scaleX = d.scaleX,
        scaleY = d.scaleY,
        rotationDegrees = d.rotation * 180f / PI.toFloat(),
    )
}

/** Resolved graphicsLayer terms for one [SlotBox]; see [slotPlacement]. */
internal data class SlotPlacement(
    val widthPx: Int,
    val heightPx: Int,
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
)

/**
 * A slot located in canvas space: its [nodeId] key, the [info] to render,
 * and the [content] the resolver returned for it — resolved ONCE during
 * the [collectSlots] projection walk and carried here, so the overlay loop
 * only places it (no second resolver call, no null to guard).
 */
internal class PlacedSlot(
    val nodeId: NodeId,
    val info: SlotInfo,
    val content: @Composable (SlotInfo) -> Unit,
)

/** True when this canvas tree holds any [SlotMarker] at any depth. */
internal fun List<Renderable>.anySlot(): Boolean =
    any { node ->
        when (node) {
            is SlotMarker -> true

            is Container -> node.children.anySlot()

            is PathLike,
            is ImageLike,
            is TextLike,
            -> false
        }
    }

/**
 * Walk this canvas-space tree, threading each node's local CTM into an
 * ABSOLUTE transform and collecting every [SlotMarker] with its absolute
 * placement. Roots already carry `fit` (toCanvas composed it in), so the
 * seed is identity. Only [Container]s recurse — a slot prunes its own
 * subtree during projection, so no slot nests inside another.
 *
 * Each marker's content is resolved here via [resolver]`.content` — the
 * SINGLE resolution point — and carried on its [PlacedSlot], so the
 * overlay loop never consults the resolver again. A marker whose content
 * resolves null (matched during projection, no content at overlay time —
 * a [resolver] `matches`/`content` disagreement) emits no slot and reports
 * a Warning to [onIssue], so the blank slot is diagnosable rather than
 * silently dropped.
 */
internal fun List<Renderable>.collectSlots(
    resolver: SlotResolver,
    onIssue: (SvgIssue) -> Unit,
): List<PlacedSlot> {
    val out = ArrayList<PlacedSlot>()
    accumulateSlots(this, Affine.identity(), resolver, onIssue, out)
    return out
}

private fun accumulateSlots(
    tree: List<Renderable>,
    parent: Affine,
    resolver: SlotResolver,
    onIssue: (SvgIssue) -> Unit,
    out: MutableList<PlacedSlot>,
) {
    for (node in tree) {
        val abs = parent * node.ctm
        when (node) {
            is SlotMarker -> {
                // Single resolution point: call content once per matched
                // node. Non-null → place the slot; null → the matcher and
                // content factory disagree, so report a Warning rather than
                // dropping the slot silently.
                val content = resolver.content(node.node)
                if (content != null) {
                    out += PlacedSlot(node.nodeId, SlotInfo(node.bounds, abs, node.node), content)
                    // The slot is placed via discrete graphicsLayer terms (see
                    // slotPlacement), which carry no skew. When the absolute
                    // placement has non-trivial skew, report it so the dropped
                    // shear is diagnosable rather than silently lost.
                    val placed = abs * Affine.translate(node.bounds.x, node.bounds.y)
                    val skewX = placed.decompose().skewX
                    if (kotlin.math.abs(skewX) > SLOT_SKEW_EPSILON) {
                        onIssue(
                            SvgIssue(
                                Severity.Warning,
                                "slot under a skewed transform: skewX=$skewX rad is dropped — " +
                                    "slot placement supports translate/scale/rotation only " +
                                    "(nodeId=${node.nodeId.raw}); the slot is placed without skew",
                                null,
                            ),
                        )
                    }
                } else {
                    onIssue(
                        SvgIssue(
                            Severity.Warning,
                            "slot matched during projection but the resolver returned no content " +
                                "at overlay time (nodeId=${node.nodeId.raw}); rendering nothing for it",
                            null,
                        ),
                    )
                }
            }

            is Container -> {
                accumulateSlots(node.children, abs, resolver, onIssue, out)
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            -> {
                Unit
            }
        }
    }
}
