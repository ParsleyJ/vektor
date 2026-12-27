package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.SvgIssue

/**
 * Passes the issues of one walk on to [target] and remembers them, so that the
 * [ProjectionCache] can keep those of a part together with its projection.
 */
internal class WalkIssues(
    private val target: IssueSink,
) : IssueSink {
    private val reported = mutableListOf<SvgIssue>()

    /** How many issues the walk gave so far. */
    internal val count: Int get() = reported.size

    override fun report(issue: SvgIssue) {
        reported += issue
        target.report(issue)
    }

    /** The issues that came after the first [count]. */
    internal fun after(count: Int): List<SvgIssue> = reported.drop(count)
}
