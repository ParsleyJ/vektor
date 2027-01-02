package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable

/** Projects a document to its viewBox-space renderable tree. */
internal fun interface TreeProjector {
    /** Project [document] with what is left of [budget] for its references, reporting each problem through [onIssue]. */
    public fun project(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>
}

/** Names the filter primitives the platform's effect backend drops when drawing a tree. */
internal fun interface DroppedEffectReporter {
    /** Report each primitive of [tree] the backend drops through [onIssue]. */
    public fun report(
        tree: List<Renderable>,
        onIssue: (SvgIssue) -> Unit,
    )
}

/**
 * Where [ProjectDocument] stores a freshly projected tree after a
 * [ReuseProjection] miss: [cache] under [key], with the load's
 * [dependsOnFonts] and the call's [fontResolver] as the per-entry font check.
 * [loadIssues] are what the load has reported, to be kept with the tree.
 */
internal class ProjectionStore(
    internal val cache: DocumentProjectionCache,
    internal val key: DocProjectionKey,
    internal val dependsOnFonts: Boolean,
    internal val fontResolver: Any?,
    internal val loadIssues: List<SvgIssue> = emptyList(),
)
