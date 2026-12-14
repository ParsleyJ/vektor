package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Renderable

/**
 * Looks a projected tree up in a [DocumentProjectionCache] before any load,
 * and names the effects the platform drops through [droppedEffects] when it
 * finds one.
 *
 * Stateless and synchronous, allocating nothing of its own: the cache, key
 * and font resolver arrive as arguments of [invoke], so one instance serves
 * every caller.
 *
 * **Behaviour**
 * - A hit returns the cached tree after reporting its dropped effects, so a
 *   reused tree carries the same diagnosis as a fresh one; it loads and
 *   projects nothing, so it reports no load or projection issue.
 * - A miss returns `null` and reports nothing; the caller loads, then
 *   projects through [ProjectDocument] with a [ProjectionStore] under the
 *   same key.
 */
internal class ReuseProjection(
    private val droppedEffects: DroppedEffectReporter,
) {
    /** The tree [cache] holds under [key] for [fontResolver], reported through [onIssue], or `null` on a miss. */
    public operator fun invoke(
        cache: DocumentProjectionCache,
        key: DocProjectionKey,
        fontResolver: Any?,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable>? {
        val tree = cache.get(key, fontResolver) ?: return null
        droppedEffects.report(tree, onIssue)
        return tree
    }
}
