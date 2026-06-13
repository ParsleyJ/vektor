package com.parsleyj.vektor.core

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
 * Geometry guards live here, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing — so the
 * projection is the only safe gate. Degenerate shapes project to
 * `null` (no [Renderable] emitted). Lines are *not* degenerate: they
 * have zero fillable area but carry geometry for stroking (issue 09).
 *
 * Fill resolution: a leaf's effective fill is `style.fill` or, when
 * unset, the corresponding field on [Style.INITIAL] (solid black per
 * the SVG spec). Once [InheritingCascadeStyle] runs upstream, every
 * leaf's `style.fill` will already be set and the fallback is a
 * safety net only.
 *
 * Each [Renderable]'s `ctm` carries the *node-local* transform; the
 * renderer composes them onto its own draw-scope stack during draw.
 * Each [Renderable]'s `bounds` is in *node-local* space; container
 * bounds union the mapped child bounds (`child.ctm * child.bounds`).
 */
internal class BasicShapesProjectGeometry : ProjectGeometry {
    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        onIssue: IssueSink,
    ): List<Renderable> = listOfNotNull(project(doc.root, Ctx(doc, isSlot, onIssue), emptySet()))

    /**
     * Per-invocation context threaded down the walk: the document (for
     * clip-path and paint-server id lookups), the slot predicate, and
     * the runtime-issue sink.
     */
    private class Ctx(
        val doc: SvgDocument,
        val isSlot: (SvgNode) -> Boolean,
        val onIssue: IssueSink,
    )

    /**
     * [visited] is the set of clipPath ids on the CURRENT clip-reference
     * resolution chain — empty everywhere except inside [resolveClip]'s
     * child lowering, where it guards against reference cycles.
     */
    private fun project(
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
            bounds = underlying.boundsLocal(),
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
            // Definitional containers: their children are never rendered
            // directly; they are reached only through reference resolution
            // (clip-path, href). Must precede the generic SvgContainer arm.
            is SvgClipPath -> {
                null
            }

            is SvgDefs -> {
                null
            }

            is SvgSymbol -> {
                null
            }

            // An unexpanded <use> renders nothing (expansion precedes
            // projection in the pipeline; direct stage calls skip it).
            is SvgUse -> {
                null
            }

            is SvgContainer -> {
                val projectedChildren = node.children.mapNotNull { project(it, ctx, visited) }
                val bounds = unionMappedBounds(projectedChildren)
                when (val clip = resolveClip(ctx, node.style.clipPath, bounds, visited)) {
                    ClipResolution.Hidden -> null
                    ClipResolution.None -> buildContainer(node, projectedChildren, bounds, null)
                    is ClipResolution.Clipped -> buildContainer(node, projectedChildren, bounds, clip.definition)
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
            opacity = node.style.opacity ?: 1f,
            clip = clip,
        )

    /** Outcome of resolving an element's `clip-path` reference. */
    private sealed interface ClipResolution {
        /** No clip applies (unset, `none`, or a lenient missing id). */
        data object None : ClipResolution

        /** Clip to [definition]. */
        data class Clipped(
            val definition: ClipDefinition,
        ) : ClipResolution

        /**
         * The clip region is empty (an empty `<clipPath>`): the element
         * renders NOTHING. (Reference cycles do NOT land here — they are
         * leniently ignored, per the resvg oracle.)
         */
        data object Hidden : ClipResolution
    }

    /**
     * Resolve [refId] against the document's clipPath index into a
     * [ClipDefinition] relative to the clipped element's geometry-only
     * [targetBounds] (used by OBJECT_BOUNDING_BOX units).
     *
     * Clip children are lowered through the normal [project] walk with
     * [visited] extended by [refId]: a child's own `clip-path` lands on
     * its PathLike.clip and becomes [ClipChild.intersect] (its
     * OBJECT_BOUNDING_BOX, if any, resolves against the CHILD's bounds —
     * the child is the referencing element). The `<clipPath>` element's
     * own `clip-path` chains as [ClipDefinition.intersect] against
     * [targetBounds].
     *
     * Lenient corners (both pinned by resvg's masking fixtures): a
     * missing id resolves to [ClipResolution.None], and a reference
     * CYCLE is ignored at the repeating edge (the [visited] set still
     * guarantees termination).
     */
    private fun resolveClip(
        ctx: Ctx,
        refId: String?,
        targetBounds: Rect,
        visited: Set<String>,
    ): ClipResolution {
        if (refId == null) return ClipResolution.None
        // A cyclic reference is IGNORED (as if this clip-path were
        // absent), matching resvg's masking/clipPath/recursive* oracle —
        // NOT the spec's render-nothing error semantics.
        if (refId in visited) return ClipResolution.None
        // Resolve through the document-wide id index; a reference to a
        // node that is not a <clipPath> is lenient-ignored like a
        // missing id.
        val clipNode =
            when (val target = ctx.doc.elementsById[refId]) {
                is SvgClipPath -> target

                null,
                is SvgSvg,
                is SvgG,
                is SvgDefs,
                is SvgSymbol,
                is SvgUse,
                is SvgCircle,
                is SvgRect,
                is SvgEllipse,
                is SvgLine,
                is SvgPolygon,
                is SvgPolyline,
                is SvgPath,
                is SvgImage,
                is SvgText,
                is SvgTitle,
                is SvgDesc,
                is SvgMetadata,
                is SvgLinearGradient,
                is SvgRadialGradient,
                -> return ClipResolution.None
            }
        val nextVisited = visited + refId
        val unitsCtm =
            when (clipNode.clipPathUnits) {
                ClipPathUnits.USER_SPACE_ON_USE -> {
                    Affine.identity()
                }

                ClipPathUnits.OBJECT_BOUNDING_BOX -> {
                    Affine.translate(targetBounds.x, targetBounds.y) *
                        Affine.scale(targetBounds.width, targetBounds.height)
                }
            }
        // The clipPath's transform applies in USER space, OUTSIDE the
        // units mapping (transform ∘ units ∘ childCtm) — pinned by the
        // transform-on-clipPath fixture, whose translate would otherwise
        // be read in bounding-box fractions.
        val baseCtm = clipNode.transform * unitsCtm
        val children = mutableListOf<ClipChild>()
        for (child in clipNode.children) {
            when (val lowered = project(child, ctx, nextVisited)) {
                is PathLike -> {
                    children +=
                        ClipChild(
                            path = lowered.path,
                            ctm = baseCtm * lowered.ctm,
                            fillRule = clipRuleOf(child),
                            intersect = lowered.clip,
                        )
                }

                // Containers, images, and text are invalid inside
                // <clipPath> as we model it (children are restricted
                // to shapes) — skipped. A slot-matched clip child is
                // likewise ignored: a composable cannot contribute clip
                // geometry, so it lenient-drops like the others.
                is Container -> {
                    Unit
                }

                is ImageLike -> {
                    Unit
                }

                is TextLike -> {
                    Unit
                }

                is SlotMarker -> {
                    Unit
                }

                null -> {
                    Unit
                }
            }
        }
        if (children.isEmpty()) return ClipResolution.Hidden
        val ownIntersect =
            when (val r = resolveClip(ctx, clipNode.style.clipPath, targetBounds, nextVisited)) {
                ClipResolution.None -> null
                is ClipResolution.Clipped -> r.definition
                ClipResolution.Hidden -> return ClipResolution.Hidden
            }
        return ClipResolution.Clipped(ClipDefinition(children.toPersistentList(), ownIntersect))
    }

    /** The cascaded `clip-rule` of a clipPath child (initial: nonzero). */
    private fun clipRuleOf(node: SvgNode): FillRule =
        when (node) {
            is SvgStylable -> node.style.clipRule ?: SvgInitialValues.CLIP_RULE

            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> SvgInitialValues.CLIP_RULE
        }

    private fun projectCircle(
        node: SvgCircle,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        if (node.r <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ellipsePath(node.cx, node.cy, node.r, node.r),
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
                sharpRectPath(node.x, node.y, node.width, node.height)
            } else {
                roundedRectPath(node.x, node.y, node.width, node.height, rx, ry)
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
        val rx = mirroredEllipseRadius(node.rx, fallback = node.ry) ?: return null
        val ry = mirroredEllipseRadius(node.ry, fallback = node.rx) ?: return null
        if (rx <= 0f || ry <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ellipsePath(node.cx, node.cy, rx, ry),
            bounds = Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
            ctx = ctx,
            visited = visited,
        )
    }

    /**
     * Returns the effective radius for one ellipse axis per SVG2 §10.4:
     * a negative [value] is invalid and auto-mirrors to [fallback] if
     * [fallback] is positive; if [fallback] is also non-positive, the
     * element must not render — returns `null`.
     */
    private fun mirroredEllipseRadius(
        value: Float,
        fallback: Float,
    ): Float? = if (value < 0f) fallback.takeIf { it > 0f } else value

    /**
     * Project a `<path>`: [SvgPath.d] passes through by REFERENCE (the
     * renderer's translation cache keys on it); bounds come from
     * [pathBounds] (covering hull — see its contract). A path with no
     * geometry projects to nothing.
     */
    private fun projectPath(
        node: SvgPath,
        ctx: Ctx,
        visited: Set<String>,
    ): PathLike? {
        val bounds = pathBounds(node.d) ?: return null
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
            when (val clip = resolveClip(ctx, node.style.clipPath, dst, visited)) {
                ClipResolution.Hidden -> return null
                ClipResolution.None -> null
                is ClipResolution.Clipped -> clip.definition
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
            opacity = node.style.opacity ?: 1f,
            clip = clipDefinition,
        )
    }

    /**
     * Project a `<text>` to a [TextLike]: the tspan tree flattens to
     * ordered [ResolvedTextRun]s, each carrying the pen controls of
     * its tspan chain (absolute x/y reset, accumulated dx/dy applied
     * to the chain's FIRST text run) and a fully-folded style (tspan
     * layers replace unset fields over the element's cascaded style).
     * Text with no non-empty content projects to nothing.
     */
    private fun projectText(
        node: SvgText,
        ctx: Ctx,
        visited: Set<String>,
    ): TextLike? {
        val runs = mutableListOf<ResolvedTextRun>()
        flattenRuns(node.runs, node.style, PenCarry(), runs)
        if (runs.isEmpty()) return null
        val anchor = Point(node.x, node.y)
        val textAnchor = node.style.textAnchor ?: SvgInitialValues.TEXT_ANCHOR
        val provisional = buildTextLike(node, anchor, runs, textAnchor, null)
        val clip = resolveClip(ctx, node.style.clipPath, estimatedTextBounds(provisional), visited)
        return when (clip) {
            ClipResolution.Hidden -> null
            ClipResolution.None -> provisional
            is ClipResolution.Clipped -> buildTextLike(node, anchor, runs, textAnchor, clip.definition)
        }
    }

    /** Assemble a [TextLike] for [node] from the flattened [runs]. */
    private fun buildTextLike(
        node: SvgText,
        anchor: Point,
        runs: List<ResolvedTextRun>,
        textAnchor: TextAnchor,
        clip: ClipDefinition?,
    ): TextLike =
        TextLike(
            nodeId = node.nodeId,
            ctm = node.transform,
            anchor = anchor,
            runs = runs.toPersistentList(),
            textAnchor = textAnchor,
            opacity = node.style.opacity ?: 1f,
            clip = clip,
        )

    /**
     * Pen controls pending for the NEXT emitted text run: a tspan's
     * x/y/dx/dy attach to the first character inside it, so the walk
     * carries them until a non-empty [SvgTextRun.Text] consumes them.
     */
    private class PenCarry(
        var x: Float? = null,
        var y: Float? = null,
        var dx: Float = 0f,
        var dy: Float = 0f,
    )

    private fun flattenRuns(
        runs: List<SvgTextRun>,
        parentStyle: Style,
        carry: PenCarry,
        out: MutableList<ResolvedTextRun>,
    ) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> {
                    if (run.content.isEmpty()) continue
                    out +=
                        ResolvedTextRun(
                            content = run.content,
                            x = carry.x,
                            y = carry.y,
                            dx = carry.dx,
                            dy = carry.dy,
                            style = resolvedTextStyle(parentStyle),
                        )
                    carry.x = null
                    carry.y = null
                    carry.dx = 0f
                    carry.dy = 0f
                }

                is SvgTextRun.Tspan -> {
                    if (run.x != null) carry.x = run.x
                    if (run.y != null) carry.y = run.y
                    carry.dx += run.dx
                    carry.dy += run.dy
                    flattenRuns(run.runs, foldRunStyle(parentStyle, run.style), carry, out)
                }
            }
        }
    }

    /**
     * Layer a tspan's own style over the parent run context —
     * replacement per field, restricted to the properties a text run
     * renders with. The tspan's own `opacity` folds into fill alpha
     * via [resolvedTextStyle]'s fillOpacity product upstream of it.
     */
    private fun foldRunStyle(
        parent: Style,
        own: Style,
    ): Style =
        Style(
            fill = own.fill ?: parent.fill,
            color = own.color ?: parent.color,
            fillOpacity = own.fillOpacity ?: parent.fillOpacity,
            fontFamily = own.fontFamily ?: parent.fontFamily,
            fontSize = own.fontSize ?: parent.fontSize,
            fontWeight = own.fontWeight ?: parent.fontWeight,
            fontStyle = own.fontStyle ?: parent.fontStyle,
            textAnchor = own.textAnchor ?: parent.textAnchor,
        )

    /**
     * Lower a run context [Style] to the no-nulls [ResolvedTextStyle].
     * Paint-server fills on text are best-effort OUT of v1 scope: a
     * [Paint.Ref] run is not painted (null fill).
     */
    private fun resolvedTextStyle(style: Style): ResolvedTextStyle {
        val base: Color.Resolved? =
            when (val p = style.fill ?: SvgInitialValues.FILL) {
                Paint.None -> {
                    null
                }

                is Paint.Solid -> {
                    when (val c = p.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> resolveColorForCurrentColor(style)
                    }
                }

                Paint.CurrentColor -> {
                    resolveColorForCurrentColor(style)
                }

                is Paint.Ref -> {
                    null
                }
            }
        return ResolvedTextStyle(
            fontFamily = style.fontFamily,
            fontSize = style.fontSize ?: SvgInitialValues.FONT_SIZE,
            fontWeight = style.fontWeight ?: SvgInitialValues.FONT_WEIGHT,
            fontStyle = style.fontStyle ?: SvgInitialValues.FONT_STYLE,
            textAnchor = style.textAnchor ?: SvgInitialValues.TEXT_ANCHOR,
            fill = base?.let { it.copy(a = it.a * (style.fillOpacity ?: 1f)) },
        )
    }

    /**
     * A deliberately GENEROUS glyph-less estimate of a [TextLike]'s
     * extent (core cannot measure — R5). Used only where some box is
     * structurally required: container bounds unions and the group
     * alpha saveLayer rect, where an overestimate is safe and an
     * underestimate clips glyphs.
     */
    private fun estimatedTextBounds(text: TextLike): Rect {
        var maxFont = 0f
        var width = 0f
        for (run in text.runs) {
            maxFont = maxOf(maxFont, run.style.fontSize)
            width += run.content.length * run.style.fontSize + kotlin.math.abs(run.dx)
        }
        return Rect(
            text.anchor.x - width,
            text.anchor.y - 2f * maxFont,
            2f * width,
            4f * maxFont,
        )
    }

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
     * Delegates fill/stroke resolution to [resolveFill] and [resolveStroke]
     * (whose alphas exclude element `opacity`), then applies the hybrid
     * element-opacity rule:
     * - at most one of fill/stroke paints → element opacity folds into
     *   that paint's alpha exactly; [PathLike.opacity] stays `1` (no
     *   layer cost for the common case);
     * - both paint and `opacity < 1` → paint alphas stay unmultiplied
     *   and [PathLike.opacity] carries the compositing alpha for the
     *   renderer's `saveLayer` (the stroke must cover the fill edge,
     *   not blend against it).
     *
     * When a stroke is present, [bounds] is outset by `stroke.width / 2`
     * so the returned [PathLike.bounds] already accounts for stroke width.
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
            when (val clip = resolveClip(ctx, style.clipPath, bounds, visited)) {
                ClipResolution.Hidden -> return null
                ClipResolution.None -> null
                is ClipResolution.Clipped -> clip.definition
            }
        val elementOpacity = style.opacity ?: 1f
        val fill = resolveFill(style, ctx, bounds)
        val stroke = resolveStroke(style, ctx, bounds)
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
            fill = if (composite) fill else fill.scaleAlpha(elementOpacity),
            fillRule = style.fillRule ?: SvgInitialValues.FILL_RULE,
            stroke = if (composite) stroke else stroke?.scaleAlpha(elementOpacity),
            bounds = if (stroke != null) bounds.outset(stroke.width / 2f) else bounds,
            opacity = if (composite) elementOpacity else 1f,
            clip = clipDefinition,
        )
    }

    /** Multiply [factor] into this paint's alpha channel; no-op for `>= 1`. */
    private fun ResolvedPaint.scaleAlpha(factor: Float): ResolvedPaint =
        when {
            factor >= 1f -> {
                this
            }

            else -> {
                when (this) {
                    ResolvedPaint.None -> this
                    is ResolvedPaint.Solid -> ResolvedPaint.Solid(color.copy(a = color.a * factor))
                    is ResolvedPaint.Linear -> copy(alpha = alpha * factor)
                    is ResolvedPaint.Radial -> copy(alpha = alpha * factor)
                }
            }
        }

    /** Multiply [factor] into the stroke paint's alpha; no-op for `>= 1`. */
    private fun ResolvedStroke.scaleAlpha(factor: Float): ResolvedStroke =
        if (factor >= 1f) this else copy(paint = paint.scaleAlpha(factor))

    /**
     * Returns the [ResolvedPaint] for this element's fill.
     *
     * Falls back to [Style.INITIAL] when `style.fill` is null (cascade
     * not yet applied). [Paint.None] maps to [ResolvedPaint.None].
     * [Paint.Solid] and [Paint.Ref] carry the composed fill alpha
     * ([resolvedFillAlpha]) premultiplied into [Color.Resolved.a] or
     * [ResolvedPaint.Ref.alpha] respectively. [Paint.CurrentColor] should
     * have been rewritten by [InheritingCascadeStyle] before projection;
     * if encountered here it is resolved defensively via [style.color]
     * (or INITIAL black) — not surfaced as an error.
     */
    private fun resolveFill(
        style: Style,
        ctx: Ctx,
        bounds: Rect,
    ): ResolvedPaint = resolvePaint(style.fill ?: SvgInitialValues.FILL, style, resolvedFillAlpha(style), ctx, bounds)

    /**
     * Returns the [ResolvedStroke] for this element, or `null` when the
     * element is not stroked.
     *
     * Returns `null` when stroke width is `<= 0` or the stroke paint
     * resolves to [Paint.None]. Otherwise returns a [ResolvedStroke]
     * whose paint carries the composed stroke alpha ([resolvedStrokeAlpha])
     * premultiplied in, and whose [ResolvedStroke.dashArray] is normalized
     * per the [ResolvedStroke] contract (odd list doubled; any negative
     * element or all-zero list → empty, meaning solid stroke).
     */
    private fun resolveStroke(
        style: Style,
        ctx: Ctx,
        bounds: Rect,
    ): ResolvedStroke? {
        val strokePaint = style.stroke ?: SvgInitialValues.STROKE
        when (strokePaint) {
            Paint.None -> return null

            is Paint.Solid,
            is Paint.Ref,
            Paint.CurrentColor,
            -> Unit
        }
        val width = style.strokeWidth ?: SvgInitialValues.STROKE_WIDTH
        if (width <= 0f) return null
        val alpha = resolvedStrokeAlpha(style)
        val resolvedPaint = resolvePaint(strokePaint, style, alpha, ctx, bounds)
        // A stroke whose paint reference resolves to nothing paints
        // nothing — same as Paint.None.
        if (resolvedPaint == ResolvedPaint.None) return null
        val rawDash = style.strokeDashArray ?: SvgInitialValues.STROKE_DASH_ARRAY
        // Odd-length → doubled (SVG spec); then any negative → empty; all-zero → empty.
        val evenDash = if (rawDash.size % 2 == 1) (rawDash + rawDash).toPersistentList() else rawDash
        val normalizedDash =
            when {
                evenDash.any { it < 0f } -> persistentListOf()
                evenDash.isNotEmpty() && evenDash.all { it == 0f } -> persistentListOf()
                else -> evenDash
            }
        return ResolvedStroke(
            paint = resolvedPaint,
            width = width,
            lineCap = style.strokeLineCap ?: SvgInitialValues.STROKE_LINE_CAP,
            lineJoin = style.strokeLineJoin ?: SvgInitialValues.STROKE_LINE_JOIN,
            miterLimit = style.strokeMiterLimit ?: SvgInitialValues.STROKE_MITER_LIMIT,
            dashArray = normalizedDash,
            dashOffset = style.strokeDashOffset ?: SvgInitialValues.STROKE_DASH_OFFSET,
        )
    }

    /**
     * Resolves a [Paint] to a [ResolvedPaint], folding [alpha] into the color
     * channel or ref. [Paint.CurrentColor] is treated as a defensive fallback:
     * it should have been rewritten by the cascade, but if encountered here it
     * resolves using [style.color] (or INITIAL black).
     */
    private fun resolvePaint(
        paint: Paint,
        style: Style,
        alpha: Float,
        ctx: Ctx,
        bounds: Rect,
    ): ResolvedPaint =
        when (paint) {
            Paint.None -> {
                ResolvedPaint.None
            }

            is Paint.Solid -> {
                val base: Color.Resolved =
                    when (val c = paint.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> resolveColorForCurrentColor(style)
                    }
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }

            is Paint.Ref -> {
                resolvePaintServer(
                    doc = ctx.doc,
                    refId = paint.id,
                    bounds = bounds,
                    alpha = alpha,
                    currentColor = resolveColorForCurrentColor(style),
                    onIssue = ctx.onIssue,
                )
            }

            Paint.CurrentColor -> {
                val base = resolveColorForCurrentColor(style)
                ResolvedPaint.Solid(base.copy(a = base.a * alpha))
            }
        }

    /**
     * Resolve [Paint.CurrentColor] / [Color.CurrentColor] sentinels encountered
     * during projection (defensive path — the cascade should have resolved these).
     * Falls back to INITIAL black when [style.color] is null or still a sentinel.
     */
    private fun resolveColorForCurrentColor(style: Style): Color.Resolved =
        when (val c = style.color ?: SvgInitialValues.COLOR) {
            is Color.Resolved -> c
            Color.CurrentColor -> SvgInitialValues.COLOR
        }

    /**
     * Fill paint alpha: `fill-opacity` only (defaults to 1 when unset).
     * Element `opacity` is deliberately excluded — [pathLike] folds it
     * in afterwards, or routes it to [PathLike.opacity] per the hybrid
     * rule.
     */
    private fun resolvedFillAlpha(style: Style): Float = style.fillOpacity ?: 1f

    /**
     * Stroke paint alpha: `stroke-opacity` only (defaults to 1 when
     * unset). Element `opacity` is handled by [pathLike], same as for
     * fill.
     */
    private fun resolvedStrokeAlpha(style: Style): Float = style.strokeOpacity ?: 1f

    /**
     * Returns a new [Rect] expanded by [d] on all four sides (x − d,
     * y − d, width + 2d, height + 2d). Used to outset geometry bounds
     * by half the stroke width.
     */
    private fun Rect.outset(d: Float): Rect = Rect(x - d, y - d, width + 2f * d, height + 2f * d)

    private fun unionMappedBounds(children: List<Renderable>): Rect =
        children
            .map { it.ctm.apply(it.boundsLocal()) }
            .filterNot { it.isEmpty }
            .reduceOrNull(Rect::union)
            ?: Rect(0f, 0f, 0f, 0f)

    private fun Renderable.boundsLocal(): Rect =
        when (this) {
            is PathLike -> bounds

            is Container -> bounds

            is ImageLike -> dst

            // Text has no measured bounds in core (R5: the adapter
            // measures); estimate generously so an ancestor's group-alpha
            // saveLayer rect does not clip the glyphs away.
            is TextLike -> estimatedTextBounds(this)

            is SlotMarker -> bounds
        }

    /**
     * The standard 4-cubic-Bézier ellipse approximation, with the
     * control distance scaled per-axis by [KAPPA]. Starts at the
     * rightmost point and winds clockwise (+y down).
     */
    private fun ellipsePath(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(cx + rx, cy),
                PathCommand.CubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry),
                PathCommand.CubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy),
                PathCommand.CubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry),
                PathCommand.CubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy),
                PathCommand.Close,
            ),
        )
    }

    private fun sharpRectPath(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
    ): PathData =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(x, y),
                PathCommand.LineTo(x + w, y),
                PathCommand.LineTo(x + w, y + h),
                PathCommand.LineTo(x, y + h),
                PathCommand.Close,
            ),
        )

    /**
     * Rounded rect outline: clockwise from the end of the top-left
     * corner arc, alternating edge [PathCommand.LineTo]s with
     * quarter-ellipse corner cubics ([KAPPA]-scaled controls).
     */
    private fun roundedRectPath(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        rx: Float,
        ry: Float,
    ): PathData {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        val right = x + w
        val bottom = y + h
        return PathData(
            persistentListOf(
                PathCommand.MoveTo(x + rx, y),
                PathCommand.LineTo(right - rx, y),
                PathCommand.CubicTo(right - rx + kx, y, right, y + ry - ky, right, y + ry),
                PathCommand.LineTo(right, bottom - ry),
                PathCommand.CubicTo(right, bottom - ry + ky, right - rx + kx, bottom, right - rx, bottom),
                PathCommand.LineTo(x + rx, bottom),
                PathCommand.CubicTo(x + rx - kx, bottom, x, bottom - ry + ky, x, bottom - ry),
                PathCommand.LineTo(x, y + ry),
                PathCommand.CubicTo(x, y + ry - ky, x + rx - kx, y, x + rx, y),
                PathCommand.Close,
            ),
        )
    }

    companion object {
        /**
         * The standard Bézier approximation constant for a quarter
         * circle: `4 * (√2 − 1) / 3`. With this multiplier, four
         * cubic Béziers reproduce a circle with maximum radial error
         * of about `0.00027 · r`.
         */
        const val KAPPA: Float = 0.5522847498f
    }
}
