package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * The `vector-effect` property: selects a coordinate
 * effect that decouples part of an element's rendering from the current
 * transform matrix (CTM).
 *
 * **Currently the AndroidSVG-supported subset:** only [None] (the SVG
 * initial value) and [NonScalingStroke] are modeled. SVG2's other keywords
 * (`non-scaling-size`, `non-rotation`, `fixed-position`) are OUT OF SCOPE —
 * AndroidSVG does not support them either, so they parse to `null` (unset).
 *
 * **NOT inherited** (the `baseline-shift` precedent): only the element's own
 * authored value is used; parent values never propagate through the cascade.
 * The resolved default ([None]) is applied at the resolved boundary
 * ([ResolvedStyle.vectorEffect]) via [SvgInitialValues.VECTOR_EFFECT].
 */
public enum class VectorEffect {
    /** No vector effect — geometry and stroke both transform normally. The initial value. */
    None,

    /**
     * `non-scaling-stroke`: the stroke draws at its specified width in the
     * VIEWPORT coordinate system, unaffected by any `transform` scale on the
     * element or its ancestors; fill and geometry still transform normally.
     */
    NonScalingStroke,
}
