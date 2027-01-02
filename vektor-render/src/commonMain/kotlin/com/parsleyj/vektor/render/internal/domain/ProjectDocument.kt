package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable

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
 * - With a [ProjectionStore], the tree is put into its cache with the issues of
 *   loading and projecting, before the dropped-effect report; without one, no cache
 *   is touched. A tree with parts left out for a limit is not kept, so that
 *   the next call reports it as well.
 * - Failures of the ports propagate unchanged.
 */
internal class ProjectDocument(
    private val droppedEffects: DroppedEffectReporter,
) {
    /**
     * Project [document] through [projector] with what is left of [budget] for its references, store the
     * tree in [store] when given, and report issues through [onIssue].
     */
    public operator fun invoke(
        document: SvgDocument,
        projector: TreeProjector,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
        store: ProjectionStore?,
    ): List<Renderable> {
        val issues = store?.loadIssues.orEmpty().toMutableList()
        val tree =
            projector.project(document = document, budget = budget) { issue ->
                issues += issue
                onIssue(issue)
            }
        if (store != null && !budget.hasLeftOut) {
            store.cache.put(
                key = store.key,
                projection =
                    KeptProjection(
                        tree = tree,
                        issues = issues,
                        dependsOnFonts = store.dependsOnFonts,
                        fontResolver = store.fontResolver,
                    ),
                drawn = document,
            )
        }
        droppedEffects.report(tree = tree, onIssue = onIssue)
        return tree
    }
}
