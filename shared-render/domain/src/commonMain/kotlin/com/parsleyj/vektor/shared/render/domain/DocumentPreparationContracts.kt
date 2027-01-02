package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.projection.Renderable

/** Projects a document to its viewBox-space renderable tree. */
public fun interface TreeProjector {
    /**
     * Project [document] with what is left of [budget] for its references,
     * reporting each problem through [onIssue].
     */
    public fun project(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>
}

/** Names the filter primitives the platform's effect backend drops when drawing a tree. */
public fun interface DroppedEffectReporter {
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
public class ProjectionStore(
    public val cache: DocumentProjectionCache,
    public val key: DocProjectionKey,
    public val dependsOnFonts: Boolean,
    public val fontResolver: ProjectionToken?,
    public val loadIssues: List<SvgIssue> = emptyList(),
)
