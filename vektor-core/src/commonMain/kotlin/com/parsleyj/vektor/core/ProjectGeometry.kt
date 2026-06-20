package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.ClipChildLowering
import com.parsleyj.vektor.core.internal.ClipProjection
import com.parsleyj.vektor.core.internal.PaintProjection
import com.parsleyj.vektor.core.internal.ShapeGeometry
import com.parsleyj.vektor.core.internal.TextFlattening
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 3: lower the (post-cascade, post-expand) [SvgDocument]
 * into a tree of [Renderable]s ready for the on-screen [SvgRenderer]
 * or the off-screen rasterize path.
 *
 * The [isSlot] predicate routes a matched node into a [SlotMarker]
 * (pruning its subtree) instead of projecting it as a
 * `PathLike`/`Container`/…; the Compose adapter overlays a user
 * composable there.
 */
internal fun interface ProjectGeometry {
    operator fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        onIssue: IssueSink,
    ): List<Renderable>
}

/**
 * The current projection: containers → [Container]; the basic shapes
 * (`circle`, `rect`, `ellipse`, `line`, `polygon`, `polyline`) → one
 * [PathLike] each; the a11y nodes (`title`, `desc`, `metadata`) →
 * nothing. Future shape variants land here as `is …` arms; the
 * exhaustive `when` over [SvgNode] flags any missing case at compile
 * time.
 *
 * This class is the projection-stage contract owner; the per-domain
 * work delegates to stateless `internal` collaborators in
 * `com.parsleyj.vektor.core.internal`: paint → [PaintProjection], clip →
 * [ClipProjection], shape geometry → [ShapeGeometry], text flattening →
 * [TextFlattening]. The projector↔clip recursion back-edge is broken by
 * injecting [ClipChildLowering] (see [lowering]) into [ClipProjection]
 * rather than letting it call back into this class.
 *
 * Geometry guards live here, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing — so the
 * projection is the only safe gate. Degenerate shapes project to
 * `null` (no [Renderable] emitted). Lines are *not* degenerate: they
 * have zero fillable area but carry geometry for stroking.
 *
 * Style resolution: every leaf reads presentation attributes through
 * a [ResolvedStyle] view built once per node, which substitutes the
 * SVG initial value ([SvgInitialValues]) for any unset field — so a
 * leaf's effective fill is solid black when `style.fill` is unset.
 * Once [InheritingCascadeStyle] runs upstream, every leaf's fields are
 * already set and the view's defaulting is a stage-isolation safety
 * net only.
 *
 * Each [Renderable]'s `ctm` carries the *node-local* transform; the
 * renderer composes them onto its own draw-scope stack during draw.
 * Each [Renderable]'s `bounds` is in *node-local* space; container
 * bounds union the mapped child bounds (`child.ctm * child.bounds`).
 *
 * Per-subtree memo (issue #75): a [ProjectionCache] (the injected
 * [cache], a process-lifetime Koin `single`) memoizes
 * `project(node, ∅)` so subtrees reference-equal to a previously-
 * projected version are reused instead of re-walked — O(depth)
 * re-projection on a single-knob `doc.set` instead of O(N). This is the
 * *subtree memo*, the intra-tree level beneath `ToCanvas`'s *canvas memo*.
 * The clip-internal recursion (non-empty `visited`) is NOT memoized.
 */
internal class BasicShapesProjectGeometry(
    private val cache: ProjectionCache = ProjectionCache(),
) : ProjectGeometry {
    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        onIssue: IssueSink,
    ): List<Renderable> =
        listOfNotNull(
            project(
                doc.root,
                Ctx(
                    doc = doc,
                    isSlot = isSlot,
                    onIssue = onIssue,
                    defsEpoch = computeDefsEpochForDoc(doc),
                    isSlotToken = isSlot,
                ),
                emptySet(),
            ),
        )

    /**
     * Per-invocation context threaded down the walk: the document (for
     * clip-path and paint-server id lookups), the slot predicate, the
     * runtime-issue sink, and the two per-walk cache-key constants
     * ([defsEpoch], [isSlotToken]) computed ONCE in [invoke] before the
     * walk — never per node.
     */
    private class Ctx(
        val doc: SvgDocument,
        val isSlot: (SvgNode) -> Boolean,
        val onIssue: IssueSink,
        /** The document-wide definition version for this walk (cache key, plan §2.2). */
        val defsEpoch: Int,
        /** The slot-predicate identity token for this walk (cache key, plan §2.2). */
        val isSlotToken: Any,
    )

    /**
     * The injected clip-child back-edge for [ctx]: lowers a clipPath child
     * through this dispatcher's normal [project] walk so [ClipProjection]
     * never depends on this class. A member (not a local fun) per house rules.
     */
    private fun lowering(ctx: Ctx): ClipChildLowering = ClipChildLowering { n, v -> project(n, ctx, v) }

    /**
     * The recursion entry consulted at EVERY node. [visited] is the set of
     * clipPath ids on the CURRENT clip-reference resolution chain — empty
     * everywhere except inside [ClipProjection]'s child lowering, where it
     * guards against reference cycles.
     *
     * The `visited == ∅` walk routes through the per-subtree memo ([cache],
     * issue #75): an unchanged container subtree short-circuits at its top
     * without descending — the O(depth) win. The clip-internal recursion
     * (non-empty [visited]) bypasses the cache and always recomputes (rare,
     * shallow, and its key would need [visited] in it — out of scope, plan
     * §0.4).
     */
    private fun project(
        node: SvgNode,
        ctx: Ctx,
        visited: Set<String>,
    ): Renderable? =
        when {
            visited.isNotEmpty() -> {
                projectUncached(node, ctx, visited)
            }

            else -> {
                cache.getOrComputeNullable(
                    ProjectionKey(node, ctx.defsEpoch, ctx.isSlotToken),
                ) { projectUncached(node, ctx, emptySet()) }
            }
        }

    /**
     * Today's projection body, lifted out of [project] so the memo can wrap
     * it: route a slot-matched node to a [SlotMarker], everything else to
     * its normal [projectNode] lowering.
     */
    private fun projectUncached(
        node: SvgNode,
        ctx: Ctx,
        visited: Set<String>,
    ): Renderable? = if (ctx.isSlot(node)) slotMarker(node, ctx, visited) else projectNode(node, ctx, visited)

    /**
     * Project [node] as a [SlotMarker]: the Compose adapter replaces
     * the entire subtree with a user composable, so we emit ONE marker
     * (carrying the node-local ctm, the geometry/text bounds, and the
     * source node) and drop the underlying renderable AND its subtree.
     *
     * Bounds and kind are read off the node's NORMAL projection via
     * [projectNode] — which never routes back through the slot gate, so
     * there is no recursion — reusing every shape's existing bounds math
     * instead of duplicating it. A node that would project to nothing
     * (degenerate shape, empty `<text>`, fully-clipped) yields no marker
     * either: there is no box to place a composable in.
     */
    private fun slotMarker(
        node: SvgNode,
        ctx: Ctx,
        visited: Set<String>,
    ): SlotMarker? {
        val underlying = projectNode(node, ctx, visited) ?: return null
        return SlotMarker(
            nodeId = node.nodeId,
            ctm = underlying.ctm,
            bounds = underlying.localBounds,
            node = node,
            underlyingKind = underlyingKindOf(underlying),
        )
    }

    /** Tag a normally-projected renderable as a slot's underlying kind. */
    private fun underlyingKindOf(underlying: Renderable): SlotUnderlyingKind =
        when (underlying) {
            is TextLike -> SlotUnderlyingKind.Text

            is PathLike,
            is Container,
            is ImageLike,
            -> SlotUnderlyingKind.Geometry

            // projectNode is the non-slot dispatch; it can never produce one.
            is SlotMarker -> error("projectNode produced a SlotMarker for ${underlying.nodeId}")
        }

    private fun projectNode(
        node: SvgNode,
        ctx: Ctx,
        visited: Set<String>,
    ): Renderable? =
        when (node) {
            // Definitional containers: children are never rendered directly;
            // each is reached only through its own reference-resolution path.
            // Must precede the generic SvgContainer arm.
            is SvgClipPath, // resolved via ClipProjection.resolve(clipPath=…)
            is SvgDefs, // children referenced by id (clip, gradient, symbol)
            is SvgSymbol, // expanded by ExpandUses before projection
            -> {
                null
            }

            // An unexpanded <use> renders nothing: expansion precedes
            // projection in the pipeline; direct stage calls skip it.
            is SvgUse -> {
                null
            }

            is SvgContainer -> {
                val projectedChildren = node.children.mapNotNull { project(it, ctx, visited) }
                val bounds = unionMappedBounds(projectedChildren)
                when (val clip = ClipProjection.resolve(ctx.doc, node.style.clipPath, bounds, visited, lowering(ctx))) {
                    ClipProjection.ClipResolution.Hidden -> null
                    ClipProjection.ClipResolution.None -> buildContainer(node, projectedChildren, bounds, null)
                    is ClipProjection.ClipResolution.Clipped -> buildContainer(node, projectedChildren, bounds, clip.definition)
                }
            }

            is SvgCircle -> {
                projectCircle(node, ctx, visited)
            }

            is SvgRect -> {
                projectRect(node, ctx, visited)
            }

            is SvgEllipse -> {
                projectEllipse(node, ctx, visited)
            }

            is SvgLine -> {
                projectLine(node, ctx, visited)
            }

            is SvgPolygon -> {
                projectPointChain(node, node.points, node.style, closed = true, ctx, visited)
            }

            is SvgPolyline -> {
                projectPointChain(node, node.points, node.style, closed = false, ctx, visited)
            }

            is SvgPath -> {
                projectPath(node, ctx, visited)
            }

            is SvgImage -> {
                projectImage(node, ctx, visited)
            }

            is SvgText -> {
                projectText(node, ctx, visited)
            }

            // A11y nodes never render — parse-only, reachable via walk().
            // Paint servers are definitional: reached only through
            // url(#id) resolution in resolvePaintServer.
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            -> {
                null
            }
        }

    /**
     * Assemble a [Container] for [node] from its projected [children]
     * and union [bounds]. The node's OWN opacity rides as group-
     * compositing alpha (the cascade no longer bakes products; the
     * renderer saveLayers).
     */
    private fun buildContainer(
        node: SvgContainer,
        children: List<Renderable>,
        bounds: Rect,
        clip: ClipDefinition?,
    ): Container =
        Container(
            nodeId = node.nodeId,
            ctm = node.transform,
            children = children.toPersistentList(),
            bounds = bounds,
            opacity = node.style.resolved().opacity,
            clip = clip,
        )

    private fun projectCircle(
        node: SvgCircle,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        if (node.r <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(node.cx, node.cy, node.r, node.r),
            bounds = Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
            ctx = ctx,
            visited = visited,
        )
    }

    private fun projectRect(
        node: SvgRect,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        if (node.width <= 0f || node.height <= 0f) return null
        // Corner radii: negative values are invalid → treated as auto;
        // auto mirrors the other radius; both auto → sharp. Effective
        // radii clamp to half the rect's extent (SVG2 geometry rules).
        val rxIn = node.rx?.takeIf { it >= 0f }
        val ryIn = node.ry?.takeIf { it >= 0f }
        val rx = minOf(rxIn ?: ryIn ?: 0f, node.width / 2f)
        val ry = minOf(ryIn ?: rxIn ?: 0f, node.height / 2f)
        val path =
            if (rx <= 0f || ry <= 0f) {
                ShapeGeometry.sharpRectPath(node.x, node.y, node.width, node.height)
            } else {
                ShapeGeometry.roundedRectPath(node.x, node.y, node.width, node.height, rx, ry)
            }
        return pathLike(
            node = node,
            style = node.style,
            path = path,
            bounds = Rect(node.x, node.y, node.width, node.height),
            ctx = ctx,
            visited = visited,
        )
    }

    /**
     * SVG2 §10.4 negative-radius auto-mirroring: a negative radius is
     * invalid; when one is negative and the other is positive, the
     * negative takes the other's value (producing a circle). When both
     * are negative, or when either effective radius is zero, nothing
     * is rendered.
     */
    private fun projectEllipse(
        node: SvgEllipse,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        val rx = ShapeGeometry.mirroredEllipseRadius(node.rx, fallback = node.ry) ?: return null
        val ry = ShapeGeometry.mirroredEllipseRadius(node.ry, fallback = node.rx) ?: return null
        if (rx <= 0f || ry <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(node.cx, node.cy, rx, ry),
            bounds = Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
            ctx = ctx,
            visited = visited,
        )
    }

    /**
     * Project a `<path>`: [SvgPath.d] passes through by REFERENCE (the
     * renderer's translation cache keys on it); bounds come from
     * [pathTightBounds] (tight extrema — see its contract). A path with no
     * geometry projects to nothing.
     */
    private fun projectPath(
        node: SvgPath,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        val bounds = pathTightBounds(node.d) ?: return null
        return pathLike(
            node = node,
            style = node.style,
            path = node.d,
            bounds = bounds,
            ctx = ctx,
            visited = visited,
        )
    }

    /**
     * Project an `<image>` to an [ImageLike]. The destination rect
     * comes from the declared x/y/width/height; `auto` (null)
     * dimensions fall back to the resolved image's intrinsic size.
     * Lenient corners, all reported through the sink:
     * - unresolved source with usable dims → [ImageLike] emitted with
     *   the [ImageRef.Unresolved] source (bounds reserved, renderer
     *   paints nothing);
     * - unresolved source with `auto` dims → nothing (no size to
     *   reserve);
     * - non-positive dims → nothing (spec error semantics, silent
     *   like the shape guards).
     */
    private fun projectImage(
        node: SvgImage,
        ctx: Ctx,
        visited: Set<String>,
    ): ImageLike? {
        val intrinsic: Pair<Float, Float>? =
            when (val ref = node.href) {
                is ImageRef.Resolved -> ref.width.toFloat() to ref.height.toFloat()
                is ImageRef.Unresolved -> null
            }
        // SVG2 default sizing: a single auto dimension derives from the
        // declared one through the intrinsic ASPECT RATIO; both auto →
        // the intrinsic size itself.
        val width =
            node.width ?: intrinsic?.let { (iw, ih) ->
                node.height?.let { h -> if (ih > 0f) h * iw / ih else iw } ?: iw
            }
        val height =
            node.height ?: intrinsic?.let { (iw, ih) ->
                node.width?.let { w -> if (iw > 0f) w * ih / iw else ih } ?: ih
            }
        if (width == null || height == null) {
            ctx.onIssue.report(
                SvgIssue(
                    Severity.Warning,
                    "image is not loaded and has auto dimensions; nothing to render",
                    null,
                ),
            )
            return null
        }
        if (width <= 0f || height <= 0f) return null
        val dst = Rect(node.x, node.y, width, height)
        val clipDefinition =
            when (val clip = ClipProjection.resolve(ctx.doc, node.style.clipPath, dst, visited, lowering(ctx))) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        when (node.href) {
            is ImageRef.Unresolved -> {
                ctx.onIssue.report(
                    SvgIssue(Severity.Warning, "image not loaded; reserving bounds and painting nothing", null),
                )
            }

            is ImageRef.Resolved -> {
                Unit
            }
        }
        return ImageLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            source = node.href,
            dst = dst,
            fit = node.preserveAspectRatio,
            opacity = node.style.resolved().opacity,
            clip = clipDefinition,
        )
    }

    /**
     * Project a `<text>` to a [TextLike]: the tspan tree flattens to
     * ordered [ResolvedTextRun]s (via [TextFlattening.flatten]), each
     * carrying the pen controls of its tspan chain (absolute x/y reset,
     * accumulated dx/dy applied to the chain's FIRST text run) and a
     * fully-folded style (tspan layers replace unset fields over the
     * element's cascaded style). Text with no non-empty content projects
     * to nothing.
     */
    private fun projectText(
        node: SvgText,
        ctx: Ctx,
        visited: Set<String>,
    ): TextLike? {
        val runs = TextFlattening.flatten(node.runs, node.style)
        if (runs.isEmpty()) return null
        val anchor = Point(node.x, node.y)
        val textAnchor = node.style.resolved().textAnchor
        val estimate = TextFlattening.estimatedBounds(anchor, runs)
        val provisional = buildTextLike(node, anchor, runs, textAnchor, estimate, null)
        val clip =
            ClipProjection.resolve(
                ctx.doc,
                node.style.clipPath,
                estimate,
                visited,
                lowering(ctx),
            )
        return when (clip) {
            ClipProjection.ClipResolution.Hidden -> null
            ClipProjection.ClipResolution.None -> provisional
            is ClipProjection.ClipResolution.Clipped -> buildTextLike(node, anchor, runs, textAnchor, estimate, clip.definition)
        }
    }

    /** Assemble a [TextLike] for [node] from the flattened [runs] and its once-computed [localBounds] estimate. */
    private fun buildTextLike(
        node: SvgText,
        anchor: Point,
        runs: List<ResolvedTextRun>,
        textAnchor: TextAnchor,
        localBounds: Rect,
        clip: ClipDefinition?,
    ): TextLike =
        TextLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            anchor = anchor,
            runs = runs.toPersistentList(),
            textAnchor = textAnchor,
            localBounds = localBounds,
            opacity = node.style.resolved().opacity,
            clip = clip,
        )

    private fun projectLine(
        node: SvgLine,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? =
        pathLike(
            node = node,
            style = node.style,
            path =
                PathData(
                    persistentListOf(
                        PathCommand.MoveTo(node.x1, node.y1),
                        PathCommand.LineTo(node.x2, node.y2),
                    ),
                ),
            bounds =
                Rect(
                    minOf(node.x1, node.x2),
                    minOf(node.y1, node.y2),
                    kotlin.math.abs(node.x2 - node.x1),
                    kotlin.math.abs(node.y2 - node.y1),
                ),
            ctx = ctx,
            visited = visited,
        )

    private fun projectPointChain(
        node: SvgNode,
        points: List<Point>,
        style: Style,
        closed: Boolean,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        if (points.size < 2) return null
        val commands =
            buildList {
                add(PathCommand.MoveTo(points[0].x, points[0].y))
                for (i in 1 until points.size) add(PathCommand.LineTo(points[i].x, points[i].y))
                if (closed) add(PathCommand.Close)
            }
        var minX = points[0].x
        var minY = points[0].y
        var maxX = minX
        var maxY = minY
        for (p in points) {
            minX = minOf(minX, p.x)
            maxX = maxOf(maxX, p.x)
            minY = minOf(minY, p.y)
            maxY = maxOf(maxY, p.y)
        }
        return pathLike(
            node = node,
            style = style,
            path = PathData(commands.toPersistentList()),
            bounds = Rect(minX, minY, maxX - minX, maxY - minY),
            ctx = ctx,
            visited = visited,
        )
    }

    /**
     * Assembles a [PathLike] for [node] from the pre-computed [path] and
     * geometry-only [bounds] (no stroke outset yet).
     *
     * Delegates fill/stroke resolution to [PaintProjection.resolveFill] and
     * [PaintProjection.resolveStroke] (whose alphas exclude element `opacity`),
     * then applies the hybrid element-opacity rule:
     * - at most one of fill/stroke paints → element opacity folds into
     *   that paint's alpha exactly; [PathLike.opacity] stays `1` (no
     *   layer cost for the common case);
     * - both paint and `opacity < 1` → paint alphas stay unmultiplied
     *   and [PathLike.opacity] carries the compositing alpha for the
     *   renderer's `saveLayer` (the stroke must cover the fill edge,
     *   not blend against it).
     *
     * When a stroke is present, [bounds] is outset (via
     * [ShapeGeometry.outset]) by `stroke.width / 2` so the returned
     * [PathLike.bounds] already accounts for stroke width.
     */
    private fun pathLike(
        node: SvgNode,
        style: Style,
        path: PathData,
        bounds: Rect,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        // Clip resolves against the GEOMETRY bounds (pre-stroke-outset):
        // the object bounding box per spec excludes stroke width.
        val clipDefinition =
            when (val clip = ClipProjection.resolve(ctx.doc, style.clipPath, bounds, visited, lowering(ctx))) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        val resolved = style.resolved()
        val elementOpacity = resolved.opacity
        val fill = PaintProjection.resolveFill(style, ctx.doc, bounds, ctx.onIssue)
        val stroke = PaintProjection.resolveStroke(style, ctx.doc, bounds, ctx.onIssue)
        val fillPaints =
            when (fill) {
                ResolvedPaint.None -> false

                is ResolvedPaint.Solid,
                is ResolvedPaint.Linear,
                is ResolvedPaint.Radial,
                -> true
            }
        val composite = elementOpacity < 1f && fillPaints && stroke != null
        return PathLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            path = path,
            fill = if (composite) fill else PaintProjection.scaleAlpha(fill, elementOpacity),
            fillRule = resolved.fillRule,
            stroke = if (composite) stroke else stroke?.let { PaintProjection.scaleAlpha(it, elementOpacity) },
            bounds =
                if (stroke != null) {
                    ShapeGeometry.strokeBounds(path, bounds, stroke.width, stroke.lineJoin, stroke.miterLimit)
                } else {
                    bounds
                },
            opacity = if (composite) elementOpacity else 1f,
            clip = clipDefinition,
        )
    }

    private fun unionMappedBounds(children: List<Renderable>): Rect =
        children
            .map { it.ctm.apply(it.localBounds) }
            .filterNot { it.isEmpty }
            .reduceOrNull(Rect::union)
            ?: Rect(0f, 0f, 0f, 0f)

    companion object {
        /**
         * The standard Bézier approximation constant for a quarter
         * circle: `4 * (√2 − 1) / 3`. Delegates to [ShapeGeometry.KAPPA]
         * (the owner after the issue #27 split) so the existing
         * `BasicShapesProjectGeometry.KAPPA` test reference keeps compiling.
         */
        const val KAPPA: Float = ShapeGeometry.KAPPA
    }
}

/**
 * Derive a document-wide definition epoch — a coarse integer that changes
 * whenever any `<clipPath>`, `<linearGradient>`, or `<radialGradient>`
 * definition in [doc] changes. Used as the [ProjectionKey.defsEpoch] axis.
 *
 * Walks the document once, hashing every definition node encountered via
 * [combineDefHashes]. A mutated definition produces a new node value with
 * a different hash → different epoch → cache miss on any referencing subtree,
 * even when that subtree's own value is stable.
 *
 * Over-invalidation (epoch bumps when an unrelated definition changes) is
 * safe: it produces unnecessary recomputation, never stale results.
 *
 * Called once per [BasicShapesProjectGeometry.invoke], not per node.
 */
private fun computeDefsEpochForDoc(doc: SvgDocument): Int {
    val acc = DefsEpochAccumulator()
    doc.walk { node -> acc.visit(node) }
    return acc.result()
}

/**
 * Accumulates a polynomial hash of definition nodes encountered during a
 * [SvgDocument.walk], producing a combined epoch integer via [result].
 *
 * Feed every node via [visit]; call [result] once when the walk is done.
 * Not reusable across walks.
 */
private class DefsEpochAccumulator {
    private var combined: Int = 0

    /**
     * Fold [node] into the epoch if it is a definition node (`<clipPath>`,
     * `<linearGradient>`, `<radialGradient>`); silently ignore all others.
     * The exhaustive `when` ensures a new definition type forces a compile-time
     * decision about whether it should affect the epoch.
     */
    fun visit(node: SvgNode) {
        when (node) {
            is SvgClipPath -> combined = combineDefHashes(combined, node.hashCode())

            is SvgLinearGradient -> combined = combineDefHashes(combined, node.hashCode())

            is SvgRadialGradient -> combined = combineDefHashes(combined, node.hashCode())

            // Non-definition nodes: their identity does not affect the epoch.
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgGraphic,
            is SvgUse,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> Unit
        }
    }

    /** Return the combined epoch for all visited definition nodes. */
    fun result(): Int = combined
}

/** Multiplier for [combineDefHashes]' polynomial rolling hash. */
private const val DEFS_HASH_PRIME: Int = 31

/**
 * Fold [hash] into the running epoch [acc] via a polynomial rolling step.
 * Sensitive to both the set and the document-order of definition nodes,
 * so distinct definition sets do not accidentally produce the same epoch.
 */
private fun combineDefHashes(
    acc: Int,
    hash: Int,
): Int = DEFS_HASH_PRIME * acc + hash
