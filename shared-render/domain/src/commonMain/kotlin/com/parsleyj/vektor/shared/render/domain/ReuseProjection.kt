package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.projection.Renderable

/**
 * Looks a projected tree up in a [DocumentProjectionCache] before any load,
 * reports its issues again, and names the effects the platform drops through
 * [droppedEffects] when it finds one.
 *
 * Stateless and synchronous, allocating nothing of its own: the cache, key
 * and font resolver arrive as arguments of [invoke], so one instance serves
 * every caller.
 *
 * **Behaviour**
 * - A hit returns the cached tree after reporting the issues of its load and
 *   projection and then its dropped effects, so a reused tree carries the same
 *   diagnosis as a fresh one.
 * - A miss returns `null` and reports nothing; the caller loads, then
 *   projects through [ProjectDocument] with a [ProjectionStore] under the
 *   same key.
 */
public class ReuseProjection(
    private val droppedEffects: DroppedEffectReporter,
) {
    /** The tree [cache] holds under [key] for [fontResolver], reported through [onIssue], or `null` on a miss. */
    public operator fun invoke(
        cache: DocumentProjectionCache,
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>? {
        val kept = cache.get(key = key, fontResolver = fontResolver) ?: return null
        kept.issues.forEach(action = onIssue)
        droppedEffects.report(tree = kept.tree, onIssue = onIssue)
        return kept.tree
    }
}
