package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.projection.internal.domain.SubtreeMemo
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.scene.ProjectionCacheBudget

/** Creates the opaque subtree memo used by a projection cache implementation. */
@InternalVektorApi
public fun createSubtreeMemo(
    maxEntries: Int,
    maxBytes: Long,
    budget: ProjectionCacheBudget,
): Any = SubtreeMemo(maxEntries = maxEntries, maxBytes = maxBytes, budget = budget)
