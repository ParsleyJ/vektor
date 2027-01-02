package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.internal.domain.svgG
import com.parsleyj.vektor.document.path.MarkerPlacement
import com.parsleyj.vektor.document.path.MarkerVertex
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.markerVertices
import com.parsleyj.vektor.document.path.orientAngleDegrees
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.markerEndProp
import com.parsleyj.vektor.document.style.internal.domain.markerMidProp
import com.parsleyj.vektor.document.style.internal.domain.markerStartProp
import com.parsleyj.vektor.document.style.internal.domain.resolved
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI

private const val DEGREES_PER_HALF_TURN: Double = 180.0

/**
 * `<marker>` expansion: synthesises the per-vertex marker
 * symbol instances for one marker-bearing shape, ready to be projected as
 * ordinary children by the dispatcher. A stateless collaborator of
 * `BasicShapesProjectGeometry`, mirroring [MaskProjection] / [ClipProjection];
 * it depends only on the [SvgDocument] (its `markerById` index) and the per-
 * vertex marker geometry in [com.parsleyj.vektor.document.path.MarkerVertices],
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
 * [com.parsleyj.vektor.core.projection.internal.domain.ExpandUses]:** marker placement needs the
 * shape's FLATTENED-command vertices and the referencing element's resolved
 * `stroke-width` (for [com.parsleyj.vektor.document.model.MarkerUnits.STROKE_WIDTH]
 * scaling) and resolved `marker-*` refs — all post-cascade, per-leaf data the
 * `<use>` pre-pass does not have. So expansion runs at projection time, at the
 * marker-bearing leaf arms, gated on the leaf actually carrying a marker ref.
 */
internal object MarkerProjection {
    /**
     * One synthesised marker `<g>` instance produced by [expandTagged] (target
     * shape — replaces the anonymous `Triple<SvgNode, String, Rect?>`).
     *
     * @property node the synthetic `<g>` with the marker content as children (no
     *   `SvgClipPath` embedded — the overflow clip is conveyed via [clipBox]).
     * @property markerId the id of the `<marker>` element that produced this node.
     *   The caller MUST project [node] with `visited + markerId` so that
     *   self-referencing marker content is caught by the cycle guard on the next
     *   expansion call (recursive markers).
     * @property clipBox the marker's viewport clip rectangle in the synthetic
     *   node's CONTENT space, or `null` when the marker's `overflow` is `visible`
     *   (no clip). Without a `viewBox` the content space IS the viewport space, so
     *   the box is `[0, 0, markerWidth, markerHeight]`; with a `viewBox` the box is
     *   pre-mapped through the inverse of the viewBox fit.
     * @property viewport the size of the viewport around the `<marker>`, which the
     *   percentages of a `transform-origin` in its content measure.
     */
    internal data class MarkerInstance(
        val node: SvgNode,
        val markerId: String,
        val clipBox: Rect?,
        val viewport: Size?,
    )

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
     *     through [SvgDocument.markerById]. A null ref, a placement without a vertex or a
     *     missing/cyclic id contributes nothing (lenient, like the sibling
     *     collaborators); only the last is reported.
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
     *  7. Recursion guard: [ReferenceResolution.visited] (per marker id); a marker whose id is already
     *     in [ReferenceResolution.visited] is skipped, emitting an [SvgIssue] of [Severity.Error] or
     *     [Severity.Warning] severity through [ReferenceResolution.onIssue].
     *
     * @param shapePath the marker-bearing shape's path (its command vertices are
     *   the marker placement points).
     * @param resolvedStyle the shape's resolved style — supplies the `marker-*`
     *   refs and the `stroke-width` used for STROKE_WIDTH unit scaling.
     * @param references the resolution context, read three ways:
     *   - `references.doc`: the document whose `markerById` index resolves the refs.
     *   - `references.visited`: the per-marker-id cycle-guard set on the current resolution
     *     chain.
     *   - `references.onIssue`: the lenient diagnostic sink (cycles / unresolved refs).
     */
    internal fun expand(
        shapePath: PathData,
        resolvedStyle: ResolvedStyle,
        references: ReferenceResolution,
    ): List<SvgNode> =
        expandTagged(
            doc = references.doc,
            shapePath = shapePath,
            resolvedStyle = resolvedStyle,
            visited = references.visited,
            onIssue = references.onIssue,
            viewportMemo = references.viewportMemo,
        ).map { it.node }

    /**
     * Like [expand] but returns each synthetic `<g>` as a [MarkerInstance] —
     * see its property docs for the `node`/`markerId`/`clipBox` contract.
     *
     * [expand] delegates here and strips the extra metadata for callers that
     * only need the node list (e.g., unit tests); [ProjectGeometry] uses this
     * overload to thread the correct visited set and apply the overflow clip
     * (the caller applies [MarkerInstance.clipBox] as a
     * [com.parsleyj.vektor.scene.projection.ClipDefinition] on the projected
     * [com.parsleyj.vektor.scene.projection.Container] renderable, bypassing the
     * document-lookup path that cannot see projection-time synthetic nodes).
     */
    internal fun expandTagged(
        doc: SvgDocument,
        shapePath: PathData,
        resolvedStyle: ResolvedStyle,
        visited: Set<String>,
        onIssue: IssueSink,
        viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
    ): List<MarkerInstance> {
        val vertices = shapePath.markerVertices()
        if (vertices.isEmpty()) {
            return emptyList()
        }

        val result = mutableListOf<MarkerInstance>()

        // Build the list of (placement, markerId) pairs that have a non-null id.
        val placements = buildMarkerPlacementPairs(resolvedStyle = resolvedStyle)

        for (entry in placements) {
            val placement = entry.first
            val markerId = entry.second
            val placementVertices = selectVerticesForPlacement(vertices = vertices, placement = placement)
            if (placementVertices.isEmpty()) {
                continue
            }
            if (markerId in visited) {
                onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Error,
                            message = "marker cycle detected: '${markerId.issueValue()}' is already on the resolution chain; dropping placement",
                            source = null,
                        ),
                )
                continue
            }

            val marker = doc.markerById(svgId = markerId)
            if (marker == null) {
                onIssue.reportMissing(property = propertyOf(placement = placement), id = markerId)
                continue
            }
            val around = viewportMemo.around(nodeId = marker.nodeId)

            // Resolve marker geometry lengths against the viewport around the marker. em/ex lengths
            // resolve against the <marker> element's own cascaded font-size — the
            // element the attributes are authored on; resolved()
            // falls back to the CSS medium 16 when the marker carries none.
            val markerFontSize = marker.style.resolved().fontSize
            val viewportCtxW = LengthContext(viewportRefLength = around?.width ?: 0f, fontSize = markerFontSize)
            val viewportCtxH = LengthContext(viewportRefLength = around?.height ?: 0f, fontSize = markerFontSize)
            val refX = marker.refX.resolve(ctx = viewportCtxW)
            val refY = marker.refY.resolve(ctx = viewportCtxH)
            val markerWidth = marker.markerWidth.resolve(ctx = viewportCtxW)
            val markerHeight = marker.markerHeight.resolve(ctx = viewportCtxH)

            // markerWidth/Height <= 0 → emit nothing for this marker.
            if (markerWidth <= 0f || markerHeight <= 0f) {
                continue
            }

            val unitsScale =
                when (marker.markerUnits) {
                    MarkerUnits.STROKE_WIDTH -> resolvedStyle.strokeWidth
                    MarkerUnits.USER_SPACE_ON_USE -> 1f
                }

            // The viewBox fit is per-marker (independent of the vertex), so compute it
            // once here: the outer CTM composes it per vertex, and the overflow clip
            // box must be expressed THROUGH ITS INVERSE (below).
            val viewBox = marker.viewBox
            val fitAffine: Affine? =
                viewBox?.let {
                    viewBoxFit(
                        viewBox = it,
                        canvas = Size(width = markerWidth, height = markerHeight),
                        par = marker.preserveAspectRatio,
                    )
                }

            // Overflow clip box in the synthetic node's CONTENT space. Null when
            // overflow=visible (no clip). The caller (ProjectGeometry) applies
            // this directly as a ClipDefinition rather than via a document-lookup clip-path
            // reference, since projection-time synthetic SvgClipPath nodes are not
            // registered in the SvgDocument's markerById / clipPathById indexes.
            //
            // The clip is the marker VIEWPORT box [0, 0, markerWidth, markerHeight],
            // but the ClipChild the caller builds rides the container's CTM (which ends
            // in fitAffine when a viewBox is present), so the box must be pre-mapped
            // through fitAffine⁻¹ into content (viewBox) space — otherwise it is
            // scaled/offset by the fit a second time, clipping to markerWidth·sx
            // instead of markerWidth (painting/marker/with-viewBox-2.svg).
            // fitAffine is a pure scale+translate, so the inverse image of the
            // axis-aligned viewport box is itself an axis-aligned rect — exact.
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
                    ->
                        viewportClipBoxInContentSpace(
                            markerWidth = markerWidth,
                            markerHeight = markerHeight,
                            fitAffine = fitAffine,
                        )
                }

            for (vertex in placementVertices) {
                val angleDeg = orientAngleDegrees(vertex = vertex, placement = placement, orient = marker.orient)
                val angleRad = angleDeg * (PI / DEGREES_PER_HALF_TURN).toFloat()

                // Build the outer CTM: translate(vertex.point) · rotate(angle) · scale(unitsScale)
                // · (viewBox fit, when present) · translate(-refX, -refY) anchoring (refX, refY)
                // onto the vertex. When a viewBox is declared, refX/refY scale with the fit.
                val outerCtm: Affine =
                    if (fitAffine != null) {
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
                        Affine.translate(tx = vertex.point.x, ty = vertex.point.y) *
                            Affine.rotate(radians = angleRad) *
                            Affine.scale(sx = unitsScale, sy = unitsScale) *
                            Affine.translate(tx = -refX * sx, ty = -refY * sy) *
                            fitAffine
                    } else {
                        Affine.translate(tx = vertex.point.x, ty = vertex.point.y) *
                            Affine.rotate(radians = angleRad) *
                            Affine.scale(sx = unitsScale, sy = unitsScale) *
                            Affine.translate(tx = -refX, ty = -refY)
                    }

                // Re-identify children — fresh NodeIds per vertex instance —
                // and substitute SVG 2 context paints with the marker-bearing
                // shape's resolved fill/stroke: the marker shadow
                // tree is the primary context-paint resolution boundary.
                val clonedChildren =
                    marker.children
                        .map {
                            substituteContextPaint(
                                node = reidentNode(node = it),
                                contextFill = resolvedStyle.fill,
                                contextStroke = resolvedStyle.stroke,
                            )
                        }.toPersistentList()

                val instance =
                    svgG(
                        nodeId = NodeId.mint(),
                        children = clonedChildren,
                        style = Style(),
                        transform = outerCtm,
                    )
                result.add(
                    element =
                        MarkerInstance(
                            node = instance,
                            markerId = markerId,
                            clipBox = clipBox,
                            viewport = around,
                        ),
                )
            }
        }

        return result
    }
}

/**
 * Map the marker viewport box `[0, 0, markerWidth, markerHeight]` into the
 * marker CONTENT space the synthesised group's children draw in.
 *
 * Without a viewBox ([fitAffine] == null) content space IS viewport space, so
 * the box passes through unchanged — the dominant, previously-correct path.
 * With a viewBox, the caller attaches the clip with an identity ClipChild CTM
 * under a container CTM that ends in [fitAffine], so the box must be pre-imaged
 * through `fitAffine⁻¹` to land back on the viewport after the fit is applied.
 * [fitAffine] is a pure scale+translate (`b = c = 0`), so the pre-image of the
 * axis-aligned box is the axis-aligned rect computed here — exact, no
 * approximation. When the fit is degenerate (zero scale on either axis) the
 * marker content collapses anyway; return the unmapped viewport box rather
 * than dividing by zero.
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun viewportClipBoxInContentSpace(
    markerWidth: Float,
    markerHeight: Float,
    fitAffine: Affine?,
): Rect {
    if (fitAffine == null || fitAffine.a == 0f || fitAffine.d == 0f) {
        return Rect(x = 0f, y = 0f, width = markerWidth, height = markerHeight)
    }
    return Rect(
        x = (0f - fitAffine.e) / fitAffine.a,
        y = (0f - fitAffine.f) / fitAffine.d,
        width = markerWidth / fitAffine.a,
        height = markerHeight / fitAffine.d,
    )
}

/**
 * Build the ordered list of (placement, markerId) pairs for the resolved style,
 * omitting entries where the marker id is null or empty (no marker).
 * Order: START, MID, END — document/paint-order independent (caller decides
 * how to order results relative to the shape itself via paintOrder).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun buildMarkerPlacementPairs(resolvedStyle: ResolvedStyle): List<Pair<MarkerPlacement, String>> =
    buildList {
        resolvedStyle.markerStart?.ifEmpty { null }?.let { add(element = MarkerPlacement.START to it) }
        resolvedStyle.markerMid?.ifEmpty { null }?.let { add(element = MarkerPlacement.MID to it) }
        resolvedStyle.markerEnd?.ifEmpty { null }?.let { add(element = MarkerPlacement.END to it) }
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
            listOf(element = vertices.first())
        }

        MarkerPlacement.END -> {
            listOf(element = vertices.last())
        }

        MarkerPlacement.MID -> {
            if (vertices.size > 2) {
                vertices.subList(fromIndex = 1, toIndex = vertices.size - 1)
            } else {
                emptyList()
            }
        }
    }

/** Whether any `marker-*` property names a marker, so the shape may carry markers. */
internal val Style.hasMarkers: Boolean
    get() = !markerStart.isNullOrEmpty() || !markerMid.isNullOrEmpty() || !markerEnd.isNullOrEmpty()

/** The property that names the marker for [placement]. */
private fun propertyOf(placement: MarkerPlacement): StyleProp<*, *> =
    when (placement) {
        MarkerPlacement.START -> markerStartProp
        MarkerPlacement.MID -> markerMidProp
        MarkerPlacement.END -> markerEndProp
    }
