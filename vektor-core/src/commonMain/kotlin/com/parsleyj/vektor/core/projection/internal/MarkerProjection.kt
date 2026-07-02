package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.path.MarkerPlacement
import com.parsleyj.vektor.core.path.MarkerVertex
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.markerVertices
import com.parsleyj.vektor.core.path.orientAngleDegrees
import com.parsleyj.vektor.core.projection.reidentNode
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI

/**
 * `<marker>` expansion (#185, increment 4): synthesises the per-vertex marker
 * symbol instances for one marker-bearing shape, ready to be projected as
 * ordinary children by the dispatcher. A stateless collaborator of
 * `BasicShapesProjectGeometry`, mirroring [MaskProjection] / [ClipProjection];
 * it depends only on the [SvgDocument] (its `markerById` index) and the per-
 * vertex marker geometry in [com.parsleyj.vektor.core.path.MarkerVertices],
 * never on the dispatcher class.
 *
 * Distinct from [MaskProjection] / [ClipProjection] in shape: those RESOLVE a
 * style reference into a definition the renderer consumes; this one SYNTHESISES
 * fresh [SvgNode]s (one `<g>` per vertex×placement) that re-enter the normal
 * projection walk — markers render as ordinary group subtrees, so no new
 * [Renderable] variant or renderer code path is needed. This is the same
 * "rewrite into ordinary nodes" strategy `ExpandUses` uses for `<symbol>`.
 *
 * **Why a projection-stage collaborator and not a pipeline pre-pass like
 * [com.parsleyj.vektor.core.projection.ExpandUses]:** marker placement needs the
 * shape's FLATTENED-command vertices and the referencing element's resolved
 * `stroke-width` (for [com.parsleyj.vektor.core.model.MarkerUnits.STROKE_WIDTH]
 * scaling) and resolved `marker-*` refs — all post-cascade, per-leaf data the
 * `<use>` pre-pass does not have. So expansion runs at projection time, at the
 * marker-bearing leaf arms, gated on the leaf actually carrying a marker ref.
 */
internal object MarkerProjection {
    /**
     * Synthesise the marker symbol instances for one marker-bearing shape whose
     * flattened command vertices are derived from [shapePath] and whose resolved
     * presentation style is [resolvedStyle]. Returns one synthesised group node
     * per (vertex, placement) pair — ready to be projected by the dispatcher as
     * ordinary children — or the empty list when no marker applies.
     *
     * Algorithm:
     *  1. Enumerate the shape's authored command vertices via
     *     [PathData.markerVertices] over [shapePath]; classify each as
     *     [MarkerPlacement.START] (first), [MarkerPlacement.END] (last), or
     *     [MarkerPlacement.MID] (every interior vertex — only when the vertex
     *     count exceeds 2).
     *  2. For each placement select the referenced marker id from
     *     [resolvedStyle] (`markerStart` / `markerMid` / `markerEnd`); resolve it
     *     through [SvgDocument.markerById]. A null ref or a missing/cyclic id
     *     contributes nothing for that placement (lenient, like the sibling
     *     collaborators).
     *  3. Per applying vertex build the marker content-to-user CTM:
     *     `translate(vertex.point) · rotate(orientAngleDegrees(…)) · scale(unitsScale)`,
     *     where `unitsScale = if (marker.markerUnits == USER_SPACE_ON_USE) 1 else
     *     resolvedStyle.strokeWidth`.
     *  4. Fit the marker viewport: when `marker.viewBox != null`, `viewBoxFit`
     *     maps content → the markerWidth×markerHeight viewport, then
     *     `translate(-refX*sx, -refY*sy)` (applied to the ALREADY-FITTED content,
     *     i.e. left of the fit affine) anchors (refX, refY) onto the vertex —
     *     matching resvg's `pre_translate` then `pre_concat(vbox_ts)` order.
     *     When no viewBox: inner = identity, outer translate = `(-refX, -refY)`.
     *  5. Synthesise the overflow clip exactly like `ExpandUses`' `<symbol>`
     *     viewport: default-hidden (`overflow != visible` ⇒ a synthesised
     *     `__vektor-marker-viewport-…` [SvgClipPath] + a `clip-path` ref on the
     *     wrapper group), so marker content outside the markerWidth×markerHeight
     *     box is clipped.
     *  6. `reidentNode` the cloned marker children with fresh [NodeId]s — one
     *     `<marker>` placed at many vertices must not yield colliding node identities.
     *  7. Recursion guard: [visited] (per marker id); a marker whose id is already
     *     in [visited] is skipped, emitting an [SvgIssue] of [Severity.Error] or
     *     [Severity.Warning] severity through [onIssue].
     *
     * @param doc the document whose `markerById` index resolves the refs.
     * @param shapePath the marker-bearing shape's path (its command vertices are
     *   the marker placement points).
     * @param resolvedStyle the shape's resolved style — supplies the `marker-*`
     *   refs and the `stroke-width` used for STROKE_WIDTH unit scaling.
     * @param viewport the current user-space viewport rect, for `%`-length
     *   resolution of the marker geometry.
     * @param visited the per-marker-id cycle-guard set on the current resolution
     *   chain.
     * @param onIssue the lenient diagnostic sink (cycles / unresolved refs).
     */
    fun expand(
        doc: SvgDocument,
        shapePath: PathData,
        resolvedStyle: ResolvedStyle,
        viewport: Rect,
        visited: Set<String>,
        onIssue: IssueSink,
    ): List<SvgNode> = expandTagged(doc, shapePath, resolvedStyle, viewport, visited, onIssue).map { it.first }

    /**
     * Like [expand] but returns each synthetic `<g>` as a [Triple] of
     * `(node, markerId, clipBox?)`:
     *
     * - **node**: the synthetic `<g>` with the marker content as children (no
     *   `SvgClipPath` embedded — the overflow clip is conveyed via [clipBox]).
     * - **markerId**: the id of the `<marker>` element that produced this node.
     *   The caller MUST project the node with `visited + markerId` in the
     *   visited set so that self-referencing marker content is caught by the
     *   cycle guard on the next expansion call (#185 recursive markers).
     * - **clipBox**: the marker's viewport clip rectangle in outerCtm-source-space
     *   (`[0, 0, markerWidth, markerHeight]`), or `null` when the marker's
     *   `overflow` is `visible` or unset (no clip; see known-limitation note in the
     *   implementation). The caller applies this as a
     *   [com.parsleyj.vektor.core.projection.ClipDefinition] on the projected
     *   [com.parsleyj.vektor.core.projection.Container] renderable, bypassing the
     *   document-lookup path that cannot see projection-time synthetic nodes.
     *
     * [expand] delegates here and strips the extra metadata for callers that
     * only need the node list (e.g., unit tests); [ProjectGeometry] uses this
     * overload to thread the correct visited set and apply the overflow clip.
     */
    internal fun expandTagged(
        doc: SvgDocument,
        shapePath: PathData,
        resolvedStyle: ResolvedStyle,
        viewport: Rect,
        visited: Set<String>,
        onIssue: IssueSink,
    ): List<Triple<SvgNode, String, Rect?>> {
        val vertices = shapePath.markerVertices()
        if (vertices.isEmpty()) return emptyList()

        val result = mutableListOf<Triple<SvgNode, String, Rect?>>()

        // Build the list of (placement, markerId) pairs that have a non-null id.
        val placements = buildMarkerPlacementPairs(resolvedStyle)

        for ((placement, markerId) in placements) {
            if (markerId in visited) {
                onIssue.report(
                    SvgIssue(
                        Severity.Error,
                        "marker cycle detected: '$markerId' is already on the resolution chain; dropping placement",
                        source = null,
                    ),
                )
                continue
            }

            val marker = doc.markerById(markerId) ?: continue

            // Select the vertices for this placement.
            val placementVertices = selectVerticesForPlacement(vertices, placement)

            // Resolve marker geometry lengths against the viewport.
            val viewportCtxW = LengthContext(viewportRefLength = viewport.width, fontSize = 16f)
            val viewportCtxH = LengthContext(viewportRefLength = viewport.height, fontSize = 16f)
            val refX = marker.refX.resolve(viewportCtxW)
            val refY = marker.refY.resolve(viewportCtxH)
            val markerWidth = marker.markerWidth.resolve(viewportCtxW)
            val markerHeight = marker.markerHeight.resolve(viewportCtxH)

            // markerWidth/Height <= 0 → emit nothing for this marker.
            if (markerWidth <= 0f || markerHeight <= 0f) continue

            val unitsScale =
                when (marker.markerUnits) {
                    MarkerUnits.STROKE_WIDTH -> resolvedStyle.strokeWidth
                    MarkerUnits.USER_SPACE_ON_USE -> 1f
                }

            // Overflow clip box in outerCtm-source-space: [0, 0, markerWidth, markerHeight].
            // Null when overflow=visible (no clip). The caller (ProjectGeometry) applies
            // this directly as a ClipDefinition rather than via a document-lookup clip-path
            // reference, since projection-time synthetic SvgClipPath nodes are not
            // registered in the SvgDocument's markerById / clipPathById indexes.
            //
            // The SVG UA stylesheet sets `overflow: hidden` on `<marker>` (SVG 1.1
            // §11.6.2 / SVG2 §7.13), so an UNSET overflow clips to the marker viewport
            // by default — matching the resvg oracle (painting/marker/default-clip.svg
            // and the markerUnits fixtures all carry oversized content that MUST be
            // clipped to the markerWidth×markerHeight box). Only an explicit
            // `overflow="visible"` disables the clip.
            val markerStyle = marker.style
            val overflow = markerStyle.overflow ?: Overflow.HIDDEN
            val clipBox: Rect? =
                when (overflow) {
                    Overflow.VISIBLE -> null

                    Overflow.HIDDEN,
                    Overflow.AUTO,
                    Overflow.SCROLL,
                    -> Rect(0f, 0f, markerWidth, markerHeight)
                }

            for (vertex in placementVertices) {
                val angleDeg = orientAngleDegrees(vertex, placement, marker.orient)
                val angleRad = angleDeg * (PI / 180.0).toFloat()

                // Build the outer CTM: translate(vertex.point) · rotate(angle) · scale(unitsScale)
                // · (viewBox fit, when present) · translate(-refX, -refY) anchoring (refX, refY)
                // onto the vertex. When a viewBox is declared, refX/refY scale with the fit.
                val viewBox = marker.viewBox
                val outerCtm: Affine =
                    if (viewBox != null) {
                        val fitAffine =
                            viewBoxFit(
                                viewBox,
                                Size(markerWidth, markerHeight),
                                marker.preserveAspectRatio,
                            )
                        // fitAffine is a pure scale+translate; its diagonal gives the effective
                        // fit scales so refX/refY anchor correctly in viewBox space.
                        val sx = fitAffine.a
                        val sy = fitAffine.d
                        // The anchor translate maps the marker viewport point
                        // (refX·sx, refY·sy) to the origin, so it must be applied to the
                        // ALREADY-FITTED content — i.e. LEFT of fitAffine (resvg's
                        // `pre_translate(-refX·sx, -refY·sy)` then `pre_concat(vbox_ts)`).
                        // Placing it right of fitAffine instead leaves the anchor at
                        // (refX·sx·(1-sx), refY·sy·(1-sy)), an offset that grows with the
                        // markerUnits scale — visible as arrowheads drifting off the vertices.
                        Affine.translate(vertex.point.x, vertex.point.y) *
                            Affine.rotate(angleRad) *
                            Affine.scale(unitsScale, unitsScale) *
                            Affine.translate(-refX * sx, -refY * sy) *
                            fitAffine
                    } else {
                        Affine.translate(vertex.point.x, vertex.point.y) *
                            Affine.rotate(angleRad) *
                            Affine.scale(unitsScale, unitsScale) *
                            Affine.translate(-refX, -refY)
                    }

                // Re-identify children — fresh NodeIds per vertex instance.
                val clonedChildren = marker.children.map { reidentNode(it) }.toPersistentList()

                val instance =
                    SvgG(
                        nodeId = NodeId.mint(),
                        children = clonedChildren,
                        style = Style(),
                        transform = outerCtm,
                    )
                result.add(Triple(instance, markerId, clipBox))
            }
        }

        return result
    }
}

/**
 * Build the ordered list of (placement, markerId) pairs for the resolved style,
 * omitting entries where the marker id is null (no marker for that placement).
 * Order: START, MID, END — document/paint-order independent (caller decides
 * how to order results relative to the shape itself via paintOrder).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun buildMarkerPlacementPairs(resolvedStyle: ResolvedStyle): List<Pair<MarkerPlacement, String>> =
    buildList {
        resolvedStyle.markerStart?.let { add(MarkerPlacement.START to it) }
        resolvedStyle.markerMid?.let { add(MarkerPlacement.MID to it) }
        resolvedStyle.markerEnd?.let { add(MarkerPlacement.END to it) }
    }

/**
 * Select the [MarkerVertex] instances that apply at [placement] from [vertices].
 *
 * - [MarkerPlacement.START]: the single first vertex.
 * - [MarkerPlacement.END]: the single last vertex.
 * - [MarkerPlacement.MID]: the interior vertices at indices 1..size-2 (empty
 *   when size ≤ 2 — a two-vertex path has no interior vertex).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun selectVerticesForPlacement(
    vertices: ImmutableList<MarkerVertex>,
    placement: MarkerPlacement,
): List<MarkerVertex> =
    when (placement) {
        MarkerPlacement.START -> {
            listOf(vertices.first())
        }

        MarkerPlacement.END -> {
            listOf(vertices.last())
        }

        MarkerPlacement.MID -> {
            if (vertices.size > 2) vertices.subList(1, vertices.size - 1) else emptyList()
        }
    }
