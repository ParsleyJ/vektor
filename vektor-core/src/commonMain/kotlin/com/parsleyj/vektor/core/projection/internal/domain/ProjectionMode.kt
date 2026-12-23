package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry

/**
 * What a projection walk is producing, threaded through the leaf-shape
 * dispatch in [BasicShapesProjectGeometry]. Replaces the old
 * `applyFilter: Boolean` flag, whose name understated its reach: the
 * silhouette mode disables the filter wrap AND the mask wrap AND marker
 * expansion.
 */
internal enum class ProjectionMode {
    /**
     * The normal rendering walk: leaf shapes get the full post-effect
     * treatment — filter wrap, mask wrap, and marker expansion.
     */
    Rendered,

    /**
     * The `<clipPath>`-child walk: per SVG spec, `filter`, `mask`, and
     * markers have NO effect on clip-path children — they contribute
     * only silhouette geometry, so all three wraps are skipped (and the
     * projected shape is never promoted to a synthetic container, which
     * clip resolution would drop).
     */
    ClipSilhouette,
}
