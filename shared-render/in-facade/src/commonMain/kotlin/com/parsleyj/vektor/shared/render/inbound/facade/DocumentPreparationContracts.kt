package com.parsleyj.vektor.shared.render.inbound.facade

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
 * Where a freshly projected tree is stored after a reuse miss: [cache] under [key], with the load's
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

/** Reuses and stores whole-document projections for one renderer. */
public interface DocumentPreparation {
    /**
     * The tree [cache] holds under [key] for [fontResolver], reported through [onIssue], or `null` on a miss.
     */
    public fun reuseProjection(
        cache: DocumentProjectionCache,
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>?

    /**
     * Project [document] through [projector] with what is left of [budget] for its references, store the
     * tree in [store] when given, and report issues through [onIssue].
     */
    public fun projectDocument(
        document: SvgDocument,
        projector: TreeProjector,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
        store: ProjectionStore?,
    ): List<Renderable>
}
