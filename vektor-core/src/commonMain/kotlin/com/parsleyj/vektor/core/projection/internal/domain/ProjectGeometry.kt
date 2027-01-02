package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.internal.domain.TextBounds
import com.parsleyj.vektor.scene.projection.internal.domain.estimatedTextBounds
import com.parsleyj.vektor.scene.projection.withCtm
import com.parsleyj.vektor.document.projection.internal.domain.ctmOf
import com.parsleyj.vektor.document.projection.internal.domain.pivotedCtm
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.viewportInside
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 3: project the (post-cascade, post-expand) [SvgDocument]
 * into a tree of [Renderable]s ready for the on-screen renderer
 * or the off-screen rasterize path.
 *
 * **Stage contract:** input must already be use-expanded
 * ([ExpandUses], stage 1) and cascade-resolved (`CascadeStyle`, stage 2).
 * Violations fail soft but not silently: a raw [SvgUse] reaching this
 * stage reports a Warning [SvgIssue] and renders nothing; an un-cascaded
 * document falls back to SVG *initial* values (via [ResolvedStyle]'s
 * defaulting) instead of inherited ones. The canonical stage order is
 * stated once at [com.parsleyj.vektor.core.VektorPipeline.renderTree].
 */
@InternalVektorApi
public fun interface ProjectGeometry {
    public operator fun invoke(
        doc: SvgDocument,
        viewport: Rect?,
        onIssue: IssueSink,
    ): List<Renderable>

    /** This stage with its memo replaced by [cache]; stages without a memo keep themselves. */
    public fun withCache(cache: SubtreeMemo): ProjectGeometry = this
}

/**
 * The current projection: containers → [com.parsleyj.vektor.scene.projection.Container]; the basic shapes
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
 * math → [pivotedCtm], paint → [PaintProjection] (`core.paint.internal.domain`),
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
 * Per-subtree memo: a [ProjectionCache] (the injected
 * [cache], supplied by the consumer's holder) memoizes
 * `project(node, ∅)` so subtrees value-equal to a previously-
 * projected version, under the same [ProjectionKey] axes, are reused
 * instead of re-walked — O(depth)
 * re-projection on a single-knob `doc.set` instead of O(N). This is the
 * *subtree memo*, the intra-tree level beneath `ToCanvas`'s *canvas memo*.
 * The recursion inside a reference (non-empty `visited`: clip, mask, marker,
 * pattern tile) is NOT memoized.
 */
@InternalVektorApi
public class BasicShapesProjectGeometry(
    private val cache: ProjectionCache = ProjectionCache(),
) : ProjectGeometry {
    /**
     * The recursion back-edge handed to every [ProjectionScope] this projector
     * builds. Allocated once per projector, never per node.
     *
     * The two modes are two different entries, not two flavours of one — see
     * [ProjectionScope.lower] for the rule: [ProjectionMode.Rendered] re-enters
     * at [project], [ProjectionMode.ClipSilhouette] re-enters at [projectNode],
     * deliberately bypassing [project]'s memo/cull/slot gates.
     */
    private val lowering =
        NodeLowering { node, ctx, parentCtm, visited, mode ->
            when (mode) {
                ProjectionMode.Rendered -> project(node = node, ctx = ctx, parentCtm = parentCtm, visited = visited)

                ProjectionMode.ClipSilhouette ->
                    projectNode(
                        node = node,
                        ctx = ctx,
                        parentCtm = parentCtm,
                        visited = visited,
                        mode = mode,
                    )
            }
        }

    override fun withCache(cache: SubtreeMemo): ProjectGeometry = BasicShapesProjectGeometry(cache = cache)

    override fun invoke(
        doc: SvgDocument,
        viewport: Rect?,
        onIssue: IssueSink,
    ): List<Renderable> =
        listOfNotNull(
            element =
                project(
                    node = doc.root,
                    ctx =
                        ProjectionContext(
                            doc = doc,
                            issues = onIssue,
                            defsEpoch = computeDefsEpochForDoc(doc = doc),
                            // Quantise ONCE here so the bucket is the same operand used
                            // BOTH as the cache-key axis AND as the cull intersect rect
                            // null viewport → the stable None sentinel; a
                            // viewport → an outward-rounded Cell (bucket ⊇ viewport,
                            // so the bucket never wrongly culls a node in-viewport).
                            viewportBucket = ViewportCulling.bucketFor(viewport = viewport),
                        ),
                    // The accumulated CTM starts with the root's own transform; each
                    // container multiplies in its child's node-local transform.
                    // Used for the cull test and the non-scaling stroke width —
                    // never stored on a Renderable, so the toCanvas/render
                    // contract is untouched.
                    parentCtm = ctmOf(node = doc.root, viewport = rootViewportOf(root = doc.root)),
                    visited = emptySet(),
                ),
        )

    /**
     * Project the content of a `<pattern>` [tile] through the same walk as the
     * document, with [contentCtm] composed onto each child. [viewport] is the size
     * of the one around the pattern that the tile comes from.
     *
     * [ReferenceResolution.visited] holds the pattern's own id, so a tile that
     * reaches its pattern again ends at the cycle guard, and the walk bypasses
     * the memo: nothing reads the context's defs epoch.
     */
    internal fun projectTile(
        tile: List<SvgNode>,
        contentCtm: Affine,
        viewport: Size?,
        references: ReferenceResolution,
    ): List<Renderable> {
        val ctx =
            ProjectionContext(
                doc = references.doc,
                issues = references.onIssue,
                defsEpoch = DefsEpoch(nodes = emptyList()),
                viewportBucket = ViewportBucket.None,
                viewport = viewport,
            )
        // Tile coordinates start at (0,0). For bounding-box units the box origin
        // is already in ResolvedPaint.Pattern.transform; adding it here would
        // shift the children a second time and could clip the entire tile.
        return tile
            .mapNotNull { child ->
                project(node = child, ctx = ctx, parentCtm = contentCtm * child.transform, visited = references.visited)
            }.map { child -> child.withCtm(ctm = contentCtm * child.ctm) }
    }

    /**
     * The recursion entry consulted at EVERY node. [visited] is the set of
     * ids on the CURRENT reference resolution chain — empty on the document's
     * own walk — and guards against reference cycles.
     *
     * The `visited == ∅` walk routes through the per-subtree memo ([cache]):
     * an unchanged container subtree short-circuits at its top
     * without descending — the O(depth) win. The recursion inside a
     * reference (non-empty [visited]) bypasses the cache and always recomputes
     * (rare, shallow, and its key would need [visited] in it). So does a part
     * that holds a picture ([PictureParts]).
     */
    private fun project(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        when {
            visited.isNotEmpty() || ctx.pictureParts.includes(node = node) -> {
                projectUncached(node = node, ctx = ctx, parentCtm = parentCtm, visited = visited)
            }

            else -> {
                // The viewport bucket is a key axis: a node culled to null
                // against one bucket recomputes under a different bucket, so
                // scroll-back projects correctly instead of serving a stale
                // culled null. The parent CTM joins the key only when this walk
                // reads it (cull or non-scaling stroke), so an ancestor
                // transform edit still reuses unchanged descendants otherwise.
                cache.getOrComputeNullable(
                    key =
                        ProjectionKey(
                            subtree = node,
                            defsEpoch = ctx.defsEpoch,
                            viewportBucket = ctx.viewportBucket,
                            parentCtm =
                                if (ctx.readsParentCtm) {
                                    parentCtm
                                } else {
                                    null
                                },
                            viewport = ctx.viewport,
                        ),
                    issues = ctx.onIssue,
                ) { projectUncached(node = node, ctx = ctx, parentCtm = parentCtm, visited = emptySet()) }
            }
        }

    /**
     * Today's projection body, lifted out of [project] so the memo can wrap
     * it: lower the node via [projectNode].
     *
     * When a viewport is active, a pre-projection cull gate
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
                projectNode(node = node, ctx = ctx, parentCtm = parentCtm, visited = visited)
            }

            // Viewport active: gate on the bucket before the expensive body.
            is ViewportBucket.Cell -> {
                if (ViewportCulling.isCulled(node = node, parentCtm = parentCtm, bucket = bucket)) {
                    return null
                }
                val drawn = projectNode(node = node, ctx = ctx, parentCtm = parentCtm, visited = visited)
                if (drawn != null &&
                    ViewportCulling.isMarkedShapeCulled(
                        node = node,
                        drawn = drawn,
                        parentCtm = parentCtm,
                        bucket = bucket,
                    )
                ) {
                    null
                } else {
                    drawn
                }
            }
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
        val scope =
            ProjectionScope(ctx = ctx, parentCtm = parentCtm, visited = visited, lowering = lowering, mode = mode)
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
            // <marker> is definitional like <mask>/<symbol>: its content is
            // reached only via marker-start/mid/end and never rendered directly.
            // MUST precede the generic SvgContainer arm so the dispatcher never
            // descends into the marker's children.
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
            // run — a pipeline-order violation. Fail soft but LOUD:
            // report a Warning and render nothing, instead of the silent
            // empty output that made the stage order tribal knowledge.
            is SvgUse -> {
                ctx.onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message =
                                "un-expanded <use> reached projection (renders nothing); " +
                                    "ExpandUses must run before ProjectGeometry — renderTree() does",
                            source = null,
                        ),
                )
                null
            }

            is SvgContainer -> {
                // Accumulate the CTM down the spine for the cull test and the
                // non-scaling stroke width:
                // each child's cull basis is parentCtm composed with the
                // child's node-local transform, in child-to-root order
                // (Affine.times applies the right operand first). The stored
                // Renderable.ctm stays node-local — this product is never stored.
                val inside = ctx.inside(viewport = viewportInside(node = node, around = ctx.viewport))
                val group = node.asGroupOrNull()
                val frame = group?.let(block = ::nestedSvgFrame)
                val projectedChildren =
                    node.children.mapNotNull { child ->
                        val drawn = child.withoutCopyGroup(viewport = inside.viewport)
                        project(
                            node = drawn,
                            ctx = inside,
                            parentCtm =
                                parentCtm * (frame?.fit ?: Affine.identity()) *
                                    ctmOf(node = drawn, viewport = inside.viewport),
                            visited = visited,
                        )
                    }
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
                if (group != null && frame != null &&
                    (
                        group.style.filter != null || group.style.clipPath != null || group.style.mask != null ||
                            group.effect != null
                    )
                ) {
                    nestedSvgWithEffects(node = group, frame = frame, children = projectedChildren, scope = scope)
                } else {
                    val content =
                        if (group != null && frame != null) {
                            nestedSvgContent(node = group, frame = frame, children = projectedChildren)
                        } else {
                            projectedChildren
                        }
                    ContainerProjection.container(node = node, children = content, scope = scope)
                }
            }

            // The seven shape leaves differ ONLY in which ShapeProjection
            // builder produces their geometry; the wrap-and-marker tail is
            // shared, in projectShapeLeaf.
            is SvgCircle -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry = ShapeProjection.circle(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgRect -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry = ShapeProjection.rect(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgEllipse -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry = ShapeProjection.ellipse(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgLine -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry = ShapeProjection.line(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgPolygon -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry =
                        ShapeProjection.pointChain(
                            node = node,
                            points = node.points,
                            style = node.style,
                            closed = true,
                            scope = scope,
                        ),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgPolyline -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry =
                        ShapeProjection.pointChain(
                            node = node,
                            points = node.points,
                            style = node.style,
                            closed = false,
                            scope = scope,
                        ),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgPath -> {
                projectShapeLeaf(
                    style = node.style,
                    geometry = ShapeProjection.path(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            // <image> and <text> take the same post-effects wrap but carry no
            // path geometry, so no marker expansion applies to them.
            is SvgImage -> {
                projectLeaf(
                    style = node.style,
                    geometry = ImageProjection.image(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
            }

            is SvgText -> {
                projectLeaf(
                    style = node.style,
                    geometry = projectText(node = node, scope = scope),
                    scope = scope,
                    mode = mode,
                    effectName = node.effect,
                )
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
         * (the owner of the constant) so the existing
         * `BasicShapesProjectGeometry.KAPPA` test reference keeps compiling.
         */
        internal const val KAPPA: Float = ShapeGeometry.KAPPA
    }
}

/**
 * The tail shared by all seven shape-leaf arms of the dispatch: join the
 * projected [geometry] with its `marker-*` instances, then wrap the result in
 * the post-effects chain (filter, then mask), so the effects cover the markers.
 *
 * The arms differ ONLY in which [ShapeProjection] builder produced
 * [geometry] — every one of them then applies the same steps in the same
 * order, and all steps need the same [style], [scope] and [mode]. Keeping
 * that tail in one place is what stops a new shape arm from silently shipping
 * without markers, or with mask applied before filter.
 *
 * A file-level `private fun` (not a local fun, no instance state) per house
 * rules.
 */
private fun projectShapeLeaf(
    style: Style,
    geometry: ProjectedLeaf<PathLike>?,
    scope: ProjectionScope,
    mode: ProjectionMode,
    effectName: String?,
): Renderable? {
    if (geometry == null) {
        return null
    }
    val rendered =
        EffectWrapping.wrap(
            style = style,
            raw = EffectWrapping.withMarkers(shape = geometry.node, style = style, scope = scope, mode = mode),
            scope = scope,
            mode = mode,
            effectName = effectName,
        )
    return EffectWrapping.withGlyphClip(raw = rendered, mask = geometry.clipMask, style = style)
}

private fun projectLeaf(
    style: Style,
    geometry: ProjectedLeaf<out Renderable>?,
    scope: ProjectionScope,
    mode: ProjectionMode,
    effectName: String?,
): Renderable? {
    if (geometry == null) {
        return null
    }
    return EffectWrapping.withGlyphClip(
        raw =
            EffectWrapping.wrap(
                style = style,
                raw = geometry.node,
                scope = scope,
                mode = mode,
                effectName = effectName,
            ),
        mask = geometry.clipMask,
        style = style,
    )
}

/**
 * Geometry lowering for `<text>` into a [TextLike] (folded from the
 * former `TextProjection` object).
 *
 * The tspan-tree flattening itself lives in [TextFlattening]; this function
 * is the thin layer that turns the flattened runs plus the element's clip
 * into the [TextLike] the renderer consumes.
 *
 * Bounds are the construction-time, glyph-less estimates of [estimatedTextBounds]:
 * core cannot measure glyphs, which is why `<text>` cannot go through
 * [ShapeProjection]'s `pathLike` assembler and why the viewport cull declines to
 * cull it. The clip takes the geometry box, [TextLike.localBounds] the layer box.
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
): ProjectedLeaf<TextLike>? {
    val paints =
        TextPaints(
            doc = scope.doc,
            onIssue = scope.onIssue,
            visited = scope.visited,
            parentCtm = scope.parentCtm,
            mode = scope.mode,
            viewportMemo = scope.ctx.viewportLookup,
        ) {
            val unpainted =
                TextFlattening.flatten(
                    text = node,
                    doc = scope.doc,
                    onIssue = NoopIssueSink,
                    paints =
                        TextPaints(
                            doc = scope.doc,
                            onIssue = NoopIssueSink,
                            viewportMemo = scope.ctx.viewportLookup,
                        ),
                    viewport = scope.viewport,
                )
            boundsOf(node = node, flattened = unpainted).reference
        }
    val flattened =
        TextFlattening.flatten(
            text = node,
            doc = scope.doc,
            onIssue = scope.onIssue,
            paints = paints,
            viewport = scope.viewport,
        )
    val runs = flattened.runs
    if (runs.isEmpty()) {
        return null
    }
    val resolved = node.style.resolved()
    val bounds = boundsOf(node = node, flattened = flattened)
    val clip =
        ClipProjection.project(
            scope = scope,
            clipPath = node.style.clipPath,
            targetBounds = bounds.reference,
            strokeWidth = effectiveStrokeWidth(style = node.style),
            fontSize = resolved.fontSize,
        )
    if (clip == ClipProjection.ClipResolution.Hidden) {
        return null
    }
    val text =
        TextLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(style = node.style, nodeTransform = node.transform, viewport = scope.viewport),
            anchor = Point(x = node.x, y = node.y),
            runs = runs.toPersistentList(),
            textAnchor = resolved.textAnchor,
            writingMode = resolved.writingMode,
            localBounds = ShapeGeometry.outset(rect = bounds.layer, d = runs.maxOf(selector = ::outlineReach)),
            opacity =
                if (scope.mode == ProjectionMode.ClipSilhouette) {
                    1f
                } else {
                    resolved.opacity
                },
            clip = clip.definition,
            lengthGroups = flattened.lengthGroups.toPersistentList(),
        )
    return ProjectedLeaf(node = text, clipMask = clip.mask)
}

private fun boundsOf(
    node: SvgText,
    flattened: TextFlattening.FlattenedText,
): TextBounds =
    estimatedTextBounds(
        anchor = Point(x = node.x, y = node.y),
        runs = flattened.runs,
        lengthGroups = flattened.lengthGroups,
        writingMode = node.style.resolved().writingMode,
    )

/** How far the outlines of [run] and of its lines reach out of its letters at most. */
private fun outlineReach(run: ResolvedTextRun): Float =
    maxOf(
        a = outlineReach(stroke = run.style.stroke),
        b =
            run.style.textDecoration.paints
                .maxOfOrNull { outlineReach(stroke = it.stroke) } ?: 0f,
    )

private fun outlineReach(stroke: ResolvedStroke?): Float {
    if (stroke == null) {
        return 0f
    }
    return when (stroke.lineJoin) {
        StrokeLineJoin.Miter -> stroke.width / 2f * maxOf(a = 1f, b = stroke.miterLimit)

        StrokeLineJoin.Round,
        StrokeLineJoin.Bevel,
        -> stroke.width / 2f
    }
}
