package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.NodeId

/** An [issue] of a walk. One with the same [about] is given only once per walk. */
internal class WalkIssue(
    internal val issue: SvgIssue,
    internal val about: NodeId? = null,
)

/**
 * Passes the issues of one walk on to [target] and remembers them, so that the
 * [ProjectionCache] can keep those of a part together with its projection.
 * Also remembers which parts that cache stored in this walk.
 */
internal class WalkIssues(
    private val target: IssueSink,
) : IssueSink {
    private val reported = mutableListOf<WalkIssue>()
    private val parts = mutableListOf<KeptPart>()
    private val nodesReported = mutableSetOf<NodeId>()

    /** How many issues the walk gave so far. */
    internal val count: Int get() = reported.size

    /** How many parts were stored so far, without those inside another one. */
    internal val partCount: Int get() = parts.size

    override fun report(issue: SvgIssue) {
        report(issue = WalkIssue(issue = issue))
    }

    internal fun report(issue: WalkIssue) {
        reported += issue
        if (issue.about == null || nodesReported.add(element = issue.about)) {
            target.report(issue = issue.issue)
        }
    }

    /** The issues that came after the first [count]. */
    internal fun after(count: Int): List<WalkIssue> = reported.drop(n = count)

    /** The parts that came after the first [count]. */
    internal fun partsAfter(count: Int): List<KeptPart> = parts.drop(n = count)

    /** Remember [part] in the place of those inside it, all that came after the first [count]. */
    internal fun stored(
        part: KeptPart,
        count: Int,
    ) {
        parts.subList(fromIndex = count, toIndex = parts.size).clear()
        parts += part
    }
}
