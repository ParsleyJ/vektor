package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues

/**
 * One paintable layer of a shape, as ordered by `paint-order`: the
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
 * **Known limitation: [MARKERS] is inert.** Markers (`marker-start`/`-mid`/`-end`)
 * are unimplemented (not yet implemented), so the [MARKERS] slot
 * paints nothing. The slot is still parsed, cascaded, and ordered for
 * round-trip fidelity, so that `paint-order` round-trips and the
 * fill/stroke sequence honours the authored order; honouring the
 * [MARKERS] position in the paint loop is a no-op until markers land.
 *
 * @see com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues.PAINT_ORDER
 * @see ResolvedStyle.paintOrder
 */
public enum class PaintOrderSlot {
    /** The fill layer. First in the canonical initial order. */
    FILL,

    /** The stroke layer. Second in the canonical initial order. */
    STROKE,

    /** The markers layer. Last in the canonical initial order; inert (not yet implemented). */
    MARKERS,
}
