package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable

/**
 * Projects a document that is ready to draw (loaded, or deliberately left
 * unloaded) and names the effects the platform drops through
 * [droppedEffects].
 *
 * Stateless and synchronous: the projector and the optional store arrive as
 * arguments of [invoke], so one instance serves every caller.
 *
 * **Behaviour**
 * - Issues come out in causal order: projection issues, then dropped-effect
 *   issues.
 * - With a [ProjectionStore], the tree is put into its cache after
 *   projecting and before the dropped-effect report; without one, no cache
 *   is touched.
 * - Failures of the ports propagate unchanged.
 */
internal class ProjectDocument(
    private val droppedEffects: DroppedEffectReporter,
) {
    /**
     * Project [document] through [projector] with at most [maxCreatedElements] from references, store the
     * tree in [store] when given, and report issues through [onIssue].
     */
    public operator fun invoke(
        document: SvgDocument,
        projector: TreeProjector,
        maxCreatedElements: Int,
        onIssue: (SvgIssue) -> Unit,
        store: ProjectionStore?,
    ): List<Renderable> {
        val tree = projector.project(document, maxCreatedElements, onIssue)
        if (store != null) {
            store.cache.put(store.key, tree, dependsOnFonts = store.dependsOnFonts, fontResolver = store.fontResolver)
        }
        droppedEffects.report(tree, onIssue)
        return tree
    }
}
