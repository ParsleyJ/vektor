package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.NodeId

/** An [issue] of a walk. One with the same [about] is given only once per walk. */
internal class WalkIssue(
    internal val issue: SvgIssue,
    internal val about: NodeId? = null,
)

/**
 * Passes the issues of one walk on to [target] and remembers them, so that the
 * [ProjectionCache] can keep those of a part together with its projection.
 */
internal class WalkIssues(
    private val target: IssueSink,
) : IssueSink {
    private val reported = mutableListOf<WalkIssue>()
    private val nodesReported = mutableSetOf<NodeId>()

    /** How many issues the walk gave so far. */
    internal val count: Int get() = reported.size

    override fun report(issue: SvgIssue) {
        report(WalkIssue(issue))
    }

    internal fun report(issue: WalkIssue) {
        reported += issue
        if (issue.about == null || nodesReported.add(issue.about)) {
            target.report(issue.issue)
        }
    }

    /** The issues that came after the first [count]. */
    internal fun after(count: Int): List<WalkIssue> = reported.drop(count)
}
