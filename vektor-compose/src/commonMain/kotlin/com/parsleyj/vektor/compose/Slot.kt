package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgNode

/**
 * Maps source nodes to slot composables via a SINGLE match decision
 * ([matches]) shared by both resolver consultations, so they cannot
 * disagree about which nodes are slots.
 *
 * [matches] is the one match decision: projection consults it to emit a
 * `SlotMarker` (pruning the node's subtree from the canvas), and the
 * overlay walk consults the same pair on the same post-expansion node to
 * resolve content. [content] produces the composable that REPLACES a
 * matched node, sized and clipped to its bounds and transformed by its
 * absolute CTM; it receives a [SlotInfo] each composition and may return
 * `null` (see the contract note below). [keys] is the projection re-key:
 * change it (the `LaunchedEffect` / `remember` `key` idiom) when [matches]
 * would decide differently, so projection re-runs; a stable [keys] never
 * re-projects (e.g. on resize). The bare lambda-identity contract this
 * type replaces was undocumented and load-bearing — [keys] makes it
 * typed and explicit.
 *
 * Matching is by node, not id: the marker carries the post-expansion
 * source node directly, so a `<use>`-cloned slot (fresh node identity,
 * no resolvable id) still resolves.
 *
 * Contract: [content] must be non-null for every node where [matches] is
 * true. A violation (matched during projection, no content at overlay
 * time) renders nothing for that node and surfaces an `SvgIssue` Warning
 * through the overlay walk's `onIssue` sink, so the blank slot is
 * diagnosable rather than silent.
 *
 * Gotcha — slot placement supports translate/scale/rotation only. SVG
 * skew on a slot's ancestor transform chain (`skewX`/`skewY`) is DROPPED:
 * the slot is placed unsheared, unlike canvas-drawn siblings under the
 * same chain, which render the skew correctly. A non-trivial dropped
 * shear surfaces a `Severity.Warning` `SvgIssue` through this same
 * `onIssue` channel, so a mis-placed slot under skew is diagnosable
 * rather than silent. See [SlotInfo.ctm].
 */
@Immutable
public class SlotResolver(
    public val keys: Any?,
    public val matches: (SvgNode) -> Boolean,
    public val content: (SvgNode) -> (@Composable (SlotInfo) -> Unit)?,
)

/**
 * Terse factory for the common slot case: one [resolve] lambda that
 * returns the slot composable for a matched node or `null` to leave the
 * node on the canvas. [matches] is derived as `resolve(node) != null`
 * and [content] is [resolve] directly, so the same decision drives both
 * legs. [keys] defaults to [Unit] (a stable matcher that never
 * re-projects on resize); pass a value that changes whenever [resolve]
 * would decide differently to drive re-projection.
 */
public fun slotResolver(
    keys: Any? = Unit,
    resolve: (SvgNode) -> (@Composable (SlotInfo) -> Unit)?,
): SlotResolver =
    SlotResolver(
        keys = keys,
        matches = { node -> resolve(node) != null },
        content = resolve,
    )

/**
 * Placement and identity handed to a slot composable.
 *
 * [bounds] is the node-local AABB the slot is sized and clipped to —
 * exact geometry for shapes/images/containers, the generous core
 * estimate for `<text>`. [ctm] is the ABSOLUTE transform (fit ·
 * ancestors · node-local) mapping that box into canvas pixels, but slot
 * placement applies only its translate/scale/rotation decomposition —
 * any skew component of [ctm] is DROPPED (and, when non-trivial, warned
 * via `onIssue`; see [SlotResolver]). [node] is the matched source node,
 * so the composable can read its attributes.
 *
 * `@Immutable` makes [SlotInfo] a stable, skip-eligible Compose
 * parameter even though the core types it wraps are compiled without the
 * Compose compiler: an unrelated document mutation re-projects to a
 * value-equal `SlotInfo` (structural sharing keeps the slot's node,
 * bounds, and ctm equal), so the slot's `SlotBox` skips — the
 * recomposition-skip contract. A mutation to the slot's OWN node changes
 * [node] (and usually [bounds]/[ctm]), so the box recomposes.
 */
@Immutable
public data class SlotInfo(
    val bounds: Rect,
    val ctm: Affine,
    val node: SvgNode,
)
