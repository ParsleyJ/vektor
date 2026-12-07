package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.projection.internal.ClipProjection
import com.parsleyj.vektor.core.projection.internal.ContainerProjection
import com.parsleyj.vektor.core.projection.internal.EffectWrapping
import com.parsleyj.vektor.core.projection.internal.FilterProjection
import com.parsleyj.vektor.core.projection.internal.ImageProjection
import com.parsleyj.vektor.core.projection.internal.MarkerProjection
import com.parsleyj.vektor.core.projection.internal.MaskProjection
import com.parsleyj.vektor.core.projection.internal.ShapeProjection
import com.parsleyj.vektor.core.projection.internal.TextFlattening
import com.parsleyj.vektor.core.projection.internal.pivotedCtm
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 3: project the (post-cascade, post-expand) [SvgDocument]
 * into a tree of [Renderable]s ready for the on-screen renderer
 * or the off-screen rasterize path.
 *
 * The [isSlot] predicate routes a matched node into a [SlotMarker]
 * (pruning its subtree) instead of projecting it as a
 * `PathLike`/`Container`/…; the Compose adapter overlays a user
 * composable there.
 *
 * **Stage contract (#264):** input must already be use-expanded
 * ([ExpandUses], stage 1) and cascade-resolved (`CascadeStyle`, stage 2).
 * Violations fail soft but not silently: a raw [SvgUse] reaching this
 * stage reports a Warning [SvgIssue] and renders nothing; an un-cascaded
 * document falls back to SVG *initial* values (via [ResolvedStyle]'s
 * defaulting) instead of inherited ones. The canonical stage order is
 * stated once at [com.parsleyj.vektor.core.VektorPipeline.renderTree].
 */
internal fun interface ProjectGeometry {
    public operator fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        viewport: Rect?,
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
 * This class owns exactly one thing: **the walk**. The memo, the
 * viewport-cull gate, the slot gate, the sealed-node dispatch, and the
 * [ProjectionScope] that carries the walk position to everyone else. It is
 * also the only holder of mutable state in the stage — the injected [cache].
 *
 * Everything else is a stateless collaborator reached through a
 * [ProjectionScope] (ADR-0001 §3): geometry → [ShapeProjection],
 * `<image>` → [ImageProjection], `<text>` → the file-level [projectText],
 * container assembly → [ContainerProjection], post-effects → [EffectWrapping], pivot
 * math → [pivotedCtm], paint → [PaintProjection] (`core.paint.internal`),
 * clip/mask/filter/marker reference resolution → [ClipProjection] /
 * [MaskProjection] / [FilterProjection] / [MarkerProjection], text flattening
 * → [TextFlattening]. The projector↔collaborator recursion back-edges are all
 * broken by injecting [NodeLowering] into the scope rather than letting a
 * collaborator call back into this class.
 *
 * Geometry guards live in the projection, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing. Degenerate shapes
 * project to `null` (no [Renderable] emitted).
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
    /**
     * The recursion back-edge handed to every [ProjectionScope] this projector
     * builds. Allocated once per projector (a Koin `single`), never per node.
     *
     * The two modes are two different entries, not two flavours of one — see
     * [ProjectionScope.lower] for the rule: [ProjectionMode.Rendered] re-enters
     * at [project], [ProjectionMode.ClipSilhouette] re-enters at [projectNode],
     * deliberately bypassing [project]'s memo/cull/slot gates.
     */
    private val lowering =
        NodeLowering { node, ctx, parentCtm, visited, mode ->
            when (mode) {
                ProjectionMode.Rendered -> project(node, ctx, parentCtm, visited)
                ProjectionMode.ClipSilhouette -> projectNode(node, ctx, parentCtm, visited, mode)
            }
        }

    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        viewport: Rect?,
        onIssue: IssueSink,
    ): List<Renderable> =
        listOfNotNull(
            project(
                doc.root,
                ProjectionContext(
                    doc = doc,
                    isSlot = isSlot,
                    onIssue = onIssue,
                    defsEpoch = computeDefsEpochForDoc(doc),
                    isSlotToken = isSlot,
                    // Quantise ONCE here so the bucket is the same operand used
                    // BOTH as the cache-key axis AND as the cull intersect rect
                    // null viewport → the stable None sentinel; a
                    // viewport → an outward-rounded Cell (bucket ⊇ viewport,
                    // so the bucket never wrongly culls a node in-viewport).
                    viewportBucket = ViewportCulling.bucketFor(viewport),
                ),
                // The accumulated parent CTM for the root is identity; each
                // container multiplies in its child's node-local transform
                // Used ONLY for the cull test — never stored on a
                // Renderable, so the toCanvas/render contract is untouched.
                Affine.identity(),
                emptySet(),
            ),
        )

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
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        when {
            visited.isNotEmpty() -> {
                projectUncached(node, ctx, parentCtm, visited)
            }

            else -> {
                // The viewport bucket is the 4th key axis: a node
                // culled to null against one bucket recomputes under a different
                // bucket, so scroll-back projects correctly instead of serving a
                // stale culled null. None on the no-cull path keeps the key
                // pre-#78 shaped.
                cache.getOrComputeNullable(
                    ProjectionKey(node, ctx.defsEpoch, ctx.isSlotToken, ctx.viewportBucket),
                ) { projectUncached(node, ctx, parentCtm, emptySet()) }
            }
        }

    /**
     * Today's projection body, lifted out of [project] so the memo can wrap
     * it: route a slot-matched node to a [SlotMarker], everything else to
     * its normal [projectNode] lowering.
     *
     * Issue #78: when a viewport is active, a pre-projection cull gate
     * ([isCulled]) runs FIRST — a node whose mapped bounds fall entirely
     * outside the bucket returns `null` before the expensive projection body.
     * On the no-cull path ([ViewportBucket.None]) the gate is skipped and
     * behaviour is byte-for-byte today's.
     */
    private fun projectUncached(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        when (val bucket = ctx.viewportBucket) {
            // No viewport supplied: no cull gate, exactly today's behaviour.
            ViewportBucket.None -> {
                projectBody(node, ctx, parentCtm, visited)
            }

            // Viewport active: gate on the bucket before the expensive body.
            is ViewportBucket.Cell -> {
                if (ViewportCulling.isCulled(node, parentCtm, bucket)) {
                    null
                } else {
                    projectBody(node, ctx, parentCtm, visited)
                }
            }
        }

    /**
     * The un-gated projection body: route a slot-matched node to a
     * [SlotMarker], everything else to its normal [projectNode] lowering.
     * Kept separate from [projectUncached] so the cull gate wraps it without
     * duplicating the slot dispatch.
     */
    private fun projectBody(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        if (ctx.isSlot(node)) {
            slotMarker(node, ctx, parentCtm, visited)
        } else {
            projectNode(node, ctx, parentCtm, visited)
        }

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
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): SlotMarker? {
        val underlying = projectNode(node, ctx, parentCtm, visited) ?: return null
        return SlotMarker(
            nodeId = node.nodeId,
            ctm = underlying.ctm,
            bounds = underlying.localBounds,
            node = node,
            underlyingKind = underlyingKindOf(underlying),
        )
    }

    /**
     * @param mode see [ProjectionScope.lower] for the Rendered-vs-ClipSilhouette
     *   rule; pass [ProjectionMode.ClipSilhouette] when projecting a `<clipPath>`
     *   child.
     */
    private fun projectNode(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode = ProjectionMode.Rendered,
    ): Renderable? {
        // display:none prunes this node AND its entire subtree.
        // SvgStylable is a cross-cutting capability interface (not a sealed
        // subtype narrowing), so `is SvgStylable` is the right idiom here —
        // it gates on capability (has a style) rather than dispatching over
        // the sealed SvgNode hierarchy.
        if (node is SvgStylable && node.style.resolved().display == Display.None) {
            return null
        }
        val scope = ProjectionScope(ctx, parentCtm, visited, lowering)
        return when (node) {
            // Definitional nodes: their content is reached only through
            // reference resolution (clip-path, filter, href) and never
            // rendered directly. Must precede the generic SvgContainer arm
            // so the dispatcher never descends into their children.
            // - SvgClipPath: resolved via ClipProjection.project (clip-path ref).
            // - SvgDefs: a defs-only bucket; content reached only via href.
            // - SvgSymbol: rendered only when inlined by <use> expansion.
            // - SvgFilter: resolved via FilterProjection.project (filter ref);
            //   the referencing element carries the post-effect on its Container.
            is SvgClipPath,
            is SvgMask,
            // <marker> (#185) is definitional like <mask>/<symbol>: its content is
            // reached only via marker-start/mid/end and never rendered directly.
            // MUST precede the generic SvgContainer arm so the dispatcher never
            // descends into the marker's children. (Marker placement is GREEN #185.)
            is SvgMarker,
            is SvgDefs,
            is SvgSymbol,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            -> {
                null
            }

            // An un-expanded <use> here means stage 1 (ExpandUses) did not
            // run — a pipeline-order violation (#264). Fail soft but LOUD:
            // report a Warning and render nothing, instead of the silent
            // empty output that made the stage order tribal knowledge.
            is SvgUse -> {
                ctx.onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "un-expanded <use> reached projection (renders nothing); " +
                            "ExpandUses must run before ProjectGeometry — renderTree() does",
                        null,
                    ),
                )
                null
            }

            is SvgContainer -> {
                // Accumulate the CTM down the spine for the cull test only:
                // each child's cull basis is parentCtm composed with the
                // child's node-local transform, in child-to-root order
                // (Affine.times applies the right operand first). The stored
                // Renderable.ctm stays node-local — this product is never stored.
                val projectedChildren = node.children.mapNotNull { project(it, ctx, parentCtm * it.transform, visited) }
                // Prune empty containers under an active viewport: all children
                // culled → the subtree has nothing to render. On the no-cull
                // path (None) the empty container is still emitted, so culling
                // never changes the default path's output shape.
                if (projectedChildren.isEmpty()) {
                    when (ctx.viewportBucket) {
                        ViewportBucket.None -> Unit
                        is ViewportBucket.Cell -> return null
                    }
                }
                ContainerProjection.container(node, projectedChildren, scope)
            }

            // The seven shape leaves differ ONLY in which ShapeProjection
            // builder produces their geometry; the wrap-and-marker tail is
            // shared, in projectShapeLeaf.
            is SvgCircle -> {
                projectShapeLeaf(node.style, ShapeProjection.circle(node, scope), scope, mode)
            }

            is SvgRect -> {
                projectShapeLeaf(node.style, ShapeProjection.rect(node, scope), scope, mode)
            }

            is SvgEllipse -> {
                projectShapeLeaf(node.style, ShapeProjection.ellipse(node, scope), scope, mode)
            }

            is SvgLine -> {
                projectShapeLeaf(node.style, ShapeProjection.line(node, scope), scope, mode)
            }

            is SvgPolygon -> {
                projectShapeLeaf(
                    node.style,
                    ShapeProjection.pointChain(node, node.points, node.style, closed = true, scope),
                    scope,
                    mode,
                )
            }

            is SvgPolyline -> {
                projectShapeLeaf(
                    node.style,
                    ShapeProjection.pointChain(node, node.points, node.style, closed = false, scope),
                    scope,
                    mode,
                )
            }

            is SvgPath -> {
                projectShapeLeaf(node.style, ShapeProjection.path(node, scope), scope, mode)
            }

            // <image> and <text> take the same post-effects wrap but carry no
            // path geometry, so no marker expansion applies to them.
            is SvgImage -> {
                EffectWrapping.wrap(node.style, ImageProjection.image(node, scope), scope, mode)
            }

            is SvgText -> {
                EffectWrapping.wrap(node.style, projectText(node, scope), scope, mode)
            }

            // A11y nodes never render — parse-only, reachable via walk().
            // Paint servers are definitional: reached only through
            // url(#id) resolution in PaintProjection.projectPaint.
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            -> {
                null
            }
        }
    }

    internal companion object {
        /**
         * The standard Bézier approximation constant for a quarter
         * circle: `4 * (√2 − 1) / 3`. Delegates to [ShapeGeometry.KAPPA]
         * (the owner after the issue #27 split) so the existing
         * `BasicShapesProjectGeometry.KAPPA` test reference keeps compiling.
         */
        internal const val KAPPA: Float = ShapeGeometry.KAPPA
    }
}

/**
 * The tail shared by all seven shape-leaf arms of the dispatch: wrap the
 * projected [geometry] in its post-effects chain (filter, then mask), then
 * append any `marker-*` instances.
 *
 * The arms differ ONLY in which [ShapeProjection] builder produced
 * [geometry] — every one of them then applies the same two wraps in the same
 * order, and both wraps need the same [style], [scope] and [mode]. Keeping
 * that tail in one place is what stops a new shape arm from silently shipping
 * without markers, or with mask applied before filter.
 *
 * A file-level `private fun` (not a local fun, no instance state) per house
 * rules.
 */
private fun projectShapeLeaf(
    style: Style,
    geometry: PathLike?,
    scope: ProjectionScope,
    mode: ProjectionMode,
): Renderable? = EffectWrapping.withMarkers(EffectWrapping.wrap(style, geometry, scope, mode), geometry, style, scope, mode)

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

/**
 * Geometry lowering for `<text>` into a [TextLike] (#267, folded from the
 * former `TextProjection` object, arch-review-2 projection-scope-seam).
 *
 * The tspan-tree flattening itself lives in [TextFlattening]; this function
 * is the thin layer that turns the flattened runs plus the element's clip
 * into the [TextLike] the renderer consumes.
 *
 * Bounds are the construction-time, glyph-less estimate — core cannot measure
 * glyphs (R5) — which is why `<text>` cannot go through [ShapeProjection]'s
 * `pathLike` assembler and why the viewport cull declines to cull it.
 *
 * Project a `<text>` to a [TextLike]: the tspan tree flattens to ordered
 * `ResolvedTextRun`s (via [TextFlattening.flatten]), each carrying the pen
 * controls of its tspan chain (absolute x/y reset, accumulated dx/dy applied
 * to the chain's FIRST text run) and a fully-folded style (tspan layers
 * replace unset fields over the element's cascaded style). Text with no
 * non-empty content projects to nothing, as does text whose `clip-path`
 * resolves to Hidden.
 *
 * The fold is behaviour-preserving: output is byte-identical to the former
 * `TextProjection.text` for every existing text fixture.
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun projectText(
    node: SvgText,
    scope: ProjectionScope,
): TextLike? {
    val flattened = TextFlattening.flatten(node, scope.doc, scope.onIssue)
    val runs = flattened.runs
    if (runs.isEmpty()) {
        return null
    }
    val resolved = node.style.resolved()
    val anchor = Point(node.x, node.y)
    val estimate = TextFlattening.estimatedBounds(anchor, runs)
    val clipDefinition =
        when (
            val clip =
                ClipProjection.project(
                    scope,
                    node.style.clipPath,
                    estimate,
                    fontSize = resolved.fontSize,
                )
        ) {
            ClipProjection.ClipResolution.Hidden -> return null
            ClipProjection.ClipResolution.None -> null
            is ClipProjection.ClipResolution.Clipped -> clip.definition
        }
    return TextLike(
        nodeId = node.nodeId,
        ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
        anchor = anchor,
        runs = runs.toPersistentList(),
        textAnchor = resolved.textAnchor,
        writingMode = resolved.writingMode,
        localBounds = estimate,
        opacity = resolved.opacity,
        clip = clipDefinition,
        lengthGroups = flattened.lengthGroups.toPersistentList(),
    )
}
