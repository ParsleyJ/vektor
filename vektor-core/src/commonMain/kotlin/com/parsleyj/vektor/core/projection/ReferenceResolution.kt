package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.model.SvgDocument

internal class ReferenceResolution(
    internal val doc: SvgDocument,
    internal val visited: Set<String>,
    internal val onIssue: IssueSink,
)
