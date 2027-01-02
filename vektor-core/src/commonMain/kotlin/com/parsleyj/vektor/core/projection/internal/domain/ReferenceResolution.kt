package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.internal.domain.issueValue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.style.internal.domain.StyleProp

/**
 * Per-resolution context for `url(#id)` / href lookups: the [doc] that owns the
 * referenced ids, the [visited] ids on the current chain (cycle guard), and the
 * lenient [onIssue] sink for unresolved or cyclic references.
 */
internal class ReferenceResolution(
    internal val doc: SvgDocument,
    internal val visited: Set<String>,
    internal val onIssue: IssueSink,
    internal val viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
)

/** Report that the [property] of an element refers to an [id] that no element of the kind it needs has. */
internal fun IssueSink.reportMissing(
    property: StyleProp<*, *>,
    id: String,
) {
    report(
        issue =
            SvgIssue(
                severity = Severity.Warning,
                message = "${property.cssName} reference url(#${id.issueValue()}) could not be resolved; element renders without it",
                source = null,
            ),
    )
}
