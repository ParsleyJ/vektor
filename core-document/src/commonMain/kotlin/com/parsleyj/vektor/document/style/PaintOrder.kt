package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues

/**
 * One paintable layer of a shape or text, as ordered by `paint-order`: the
 * element's fill, its stroke, or its markers.
 *
 * The `paint-order` property carries an ordered list of these slots (a
 * 3-permutation) controlling the sequence in which a shape's fill,
 * stroke, and markers are painted. The canonical initial order is
 * [FILL], [STROKE], [MARKERS] — fill first, stroke over it, markers on
 * top.
 *
 * **Inherited.** A `null` [Style.paintOrder] means "unset — inherit from
 * parent"; the resolved boundary ([ResolvedStyle.paintOrder]) defaults
 * `null` → the canonical `FILL, STROKE, MARKERS` order via
 * [SvgInitialValues.PAINT_ORDER].
 *
 * The projection honours the position of [MARKERS]: markers are drawn before,
 * between or after the shape's fill and stroke (ADR-0008). Text has no markers.
 *
 * @see com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues.PAINT_ORDER
 * @see ResolvedStyle.paintOrder
 */
public enum class PaintOrderSlot {
    /** The fill layer. First in the canonical initial order. */
    FILL,

    /** The stroke layer. Second in the canonical initial order. */
    STROKE,

    /** The markers layer. Last in the canonical initial order. */
    MARKERS,
}
