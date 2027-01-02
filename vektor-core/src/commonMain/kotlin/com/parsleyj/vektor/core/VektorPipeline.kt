package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.internal.di.coreCascadeStyle
import com.parsleyj.vektor.core.internal.di.coreExpandUses
import com.parsleyj.vektor.core.internal.di.coreProjectGeometry
import com.parsleyj.vektor.core.internal.di.coreToCanvas
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.Expansion
import com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.SubtreeMemo
import com.parsleyj.vektor.core.projection.internal.domain.ToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.ViewportBucket
import com.parsleyj.vektor.core.projection.internal.domain.limitReferences
import com.parsleyj.vektor.core.style.internal.domain.CascadeStyle

/**
 * How many elements the references of a document may create unless a call sets `maxCreatedElements`.
 *
 * `<use>`, markers, patterns, masks, clip paths, `<tref>` and `feImage` copy what they refer to, and copies
 * of copies multiply: a file of one kilobyte can ask for millions of elements. When a document asks for more
 * than the limit, one [Severity.Error] issue says so and what would go over it is not drawn; the rest is.
 *
 * Every element of a copy counts, and so do the groups around it; a marker, pattern, mask, clip path or filter
 * that is used once does not count. The default is enough for a chart of 10,000 points with a marker on each,
 * or for 6,600 letters that are each a `<use>` of a glyph; 4,000 when the glyphs are symbols that clip, which is
 * their default. A dense page exported from a PDF may need a higher value.
 *
 * What a file writes itself does not count: for files from unknown sources, limit the file size as well.
 */
public const val DEFAULT_MAX_CREATED_ELEMENTS: Int = 20_000

/**
 * The `:vektor-core` pipeline: projects an [SvgDocument] into viewBox-space
 * [Renderable]s ([renderTree]) and maps them into canvas space ([toCanvas]).
 *
 * Use the default instance through the companion, `VektorPipeline.renderTree(doc)`.
 * The constructor is internal; the module factory supplies collaborators.
 */
public open class VektorPipeline internal constructor(
    private val expandUses: ExpandUses,
    private val cascadeStyle: CascadeStyle,
    private val projectGeometry: ProjectGeometry,
    private val fitToCanvas: ToCanvas,
) {
    /**
     * Projects [document] into a tree of [Renderable]s in **viewBox space**.
     *
     * The output is canvas-agnostic: no fit transform is applied. Callers pass the
     * result to [toCanvas] with a [viewBoxFit]-derived affine to obtain
     * canvas-space renderables. Splitting the two steps enables a two-level memo:
     * the viewBox tree is stable for the lifetime of the document; the canvas tree
     * must be recomputed only when canvas size or content-scale changes.
     *
     * The return shape is tree-preserving: for a single-root SVG document the list
     * contains exactly one [Renderable.Container] wrapping the recursively projected
     * children. Future grouping containers (e.g. `<g>`) preserve this structure.
     *
     * **Canonical stage order:** [ExpandUses] (1) → [CascadeStyle] (2) →
     * [ProjectGeometry] (3), with [limitReferences] in front of the last, encoded HERE and
     * only here — the factory supplies the stage implementations but not their order. Each stage interface's
     * KDoc states its precondition; calling a stage directly (as
     * stage-isolation tests do) skips the upstream guarantees. The violations
     * fail soft but loud: stage 3 reports a Warning [SvgIssue] when a raw
     * un-expanded `<use>` reaches it.
     *
     * @param document The document to project.
     * @param viewport Optional cull rectangle in **user/viewBox space**. `null`
     *   (the default) disables culling entirely. When supplied, a subtree whose
     *   mapped bounds fall entirely outside this rectangle is skipped (returns no
     *   [Renderable]); nodes that are fully in-view, partially overlapping the
     *   edge, or whose stroke halo straddles the boundary are kept. The caller
     *   maps the canvas viewport into viewBox space itself (e.g.
     *   `fit.inverse().apply(canvasRect)`); no Compose/canvas type crosses the
     *   `vektor-core` boundary.
     *
     *   **Gotcha:** the cull composes with the projection cache via a coarse
     *   outward-rounded [ViewportBucket] in the cache key. Small pans that stay
     *   within the same bucket reuse cached entries; a node scrolled back into
     *   view under a *different* bucket is always recomputed — never served a
     *   stale culled `null`. The bucket is a strict superset of the raw viewport,
     *   so the cull can only over-include, never wrongly drop a visible node.
     * @param maxCreatedElements How many elements the references of [document] may create together;
     *   see [DEFAULT_MAX_CREATED_ELEMENTS].
     * @param onIssue Receiver for runtime [SvgIssue]s raised under the
     *   lenient-runtime contract (use cycles, unresolved references), all of
     *   them on every call; the default discards them.
     * @return A list of [Renderable]s in viewBox user-space coordinates.
     *
     * @see toCanvas
     * @see viewBoxFit
     */
    public fun renderTree(
        document: SvgDocument,
        viewport: Rect? = null,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
        onIssue: (SvgIssue) -> Unit = {},
    ): List<Renderable> =
        renderTree(
            document = document,
            viewport = viewport,
            budget = CreationBudget(maxCreatedElements = maxCreatedElements),
            issues = IssueSink(function = onIssue),
        )

    /** Like the other [renderTree], with what is left of a [budget] that several documents share. */
    @InternalVektorApi
    public fun renderTree(
        document: SvgDocument,
        viewport: Rect?,
        budget: CreationBudget,
        issues: IssueSink,
        projectionCache: ProjectionCache? = null,
    ): List<Renderable> {
        val expansion = Expansion(doc = document, onIssue = issues, budget = budget)
        val expanded = expandUses.expand(expansion = expansion)
        val cascaded = cascadeStyle(doc = expanded, onIssue = expansion.onIssue)
        val projector =
            if (projectionCache == null) {
                projectGeometry
            } else {
                val memo: Any = projectionCache.subtreeMemo()
                require(value = memo is SubtreeMemo) {
                    "projectionCache must come from the render module's projectionCache() factory"
                }
                projectGeometry.withCache(cache = memo)
            }
        return projector(
            doc = limitReferences(doc = cascaded, expansion = expansion),
            viewport = viewport,
            onIssue = expansion.onIssue,
        )
    }

    /**
     * Measures [document]'s content in **user (viewBox) space** by unioning the
     * stroke-aware bounds from this pipeline's [renderTree], mapped through
     * the projected nodes' CTMs. Projection runs without slots or viewport culling.
     *
     * [TextLike] nodes contribute their glyph-less [TextLike.localBounds]: core cannot
     * measure glyphs, so the bounds of a document with text are usually too large.
     *
     * @param document The document to project and measure.
     * @param maxCreatedElements The limit that the document is drawn with; see [DEFAULT_MAX_CREATED_ELEMENTS].
     * @return The projected content bounds, or `Rect(0, 0, 0, 0)` for an empty document.
     */
    public fun intrinsicBounds(
        document: SvgDocument,
        maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    ): Rect =
        renderTree(
            document = document,
            maxCreatedElements = maxCreatedElements,
        ).fold(initial = Rect(x = 0f, y = 0f, width = 0f, height = 0f)) { acc, renderable ->
            val mapped = mappedBounds(renderable = renderable)
            if (acc.isEmpty) {
                mapped
            } else if (mapped.isEmpty) {
                acc
            } else {
                acc.union(other = mapped)
            }
        }

    /**
     * Maps the viewBox-space [tree] into canvas space by applying [fit].
     *
     * The complement to [renderTree]: call `renderTree(doc)` once per document
     * (memo on the document), then `toCanvas(tree, fit)` per canvas size or
     * content-scale change (memo on the tree + fit affine). Only the fit step
     * re-runs when the canvas is resized.
     *
     * Obtain [fit] from [viewBoxFit] for pure-SVG consumers, or from the Compose
     * adapter's `ContentScale` → affine mapping for Compose consumers.
     *
     * @param tree The viewBox-space tree produced by [renderTree].
     * @param fit The viewBox-to-canvas affine, typically produced by [viewBoxFit].
     * @return A new list of [Renderable]s with root-level CTMs adjusted for the
     *   target canvas. Nested children are unchanged.
     */
    public fun toCanvas(
        tree: List<Renderable>,
        fit: Affine,
    ): List<Renderable> = fitToCanvas(tree = tree, fit = fit)

    /** The default pipeline, without a retained memo. */
    public companion object Default : VektorPipeline(
        expandUses = coreExpandUses(),
        cascadeStyle = coreCascadeStyle(),
        projectGeometry = coreProjectGeometry(),
        fitToCanvas = coreToCanvas(),
    )
}

/** Maps local bounds through the node's CTM, skipping empty children in each container's union. */
private fun mappedBounds(renderable: Renderable): Rect =
    when (renderable) {
        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> {
            renderable.ctm.apply(r = renderable.localBounds)
        }

        is Container -> {
            val childUnion =
                renderable.children
                    .map { mappedBounds(renderable = it) }
                    .filterNot { it.isEmpty }
                    .reduceOrNull(operation = Rect::union)
                    ?: Rect(x = 0f, y = 0f, width = 0f, height = 0f)
            renderable.ctm.apply(r = childUnion)
        }
    }
