package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.model.SvgDocument

/**
 * Per-resolution context for `url(#id)` / href lookups: the [doc] that owns the
 * referenced ids, the [visited] ids on the current chain (cycle guard), and the
 * lenient [onIssue] sink for unresolved or cyclic references.
 */
internal class ReferenceResolution(
    internal val doc: SvgDocument,
    internal val visited: Set<String>,
    internal val onIssue: IssueSink,
)
