package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.model.FilterPrimitive
import kotlinx.collections.immutable.ImmutableList

/**
 * The value of the CSS `filter` presentation property — either a reference to
 * a `<filter>` element or a CSS filter-function list desugared inline.
 *
 * The two authored forms map to two arms:
 * - `url(#id)` → [Ref]: resolves the named `<filter>` element at projection time.
 * - `<filter-function-list>` → [Inline]: carries the primitives desugared from the
 *   CSS shorthand functions (`blur()`, `grayscale()`, `drop-shadow()`, etc.) directly,
 *   without a document-element intermediary.
 *
 * `null` on [Style.filter] means none/unset (the SVG initial value). There is no
 * non-null encoding of "no filter"; absence is carried by the nullable field rather
 * than a dedicated variant here — mirrors [ClipPathValue].
 */
public sealed interface FilterValue {
    /**
     * The `url(#id)` form: apply the `<filter>` element identified by the bare
     * fragment [id].
     *
     * At projection time [FilterProjection.project] looks [id] up in the document's
     * element index and maps the first supported primitive it finds. An unresolvable
     * reference renders the element unfiltered with a Warning.
     */
    public data class Ref(
        val id: String,
    ) : FilterValue

    /**
     * The CSS filter-function form: apply the [primitives] desugared from a
     * `<filter-function-list>` (e.g. `blur(2px) saturate(150%) drop-shadow(…)`).
     *
     * Desugaring is performed at parse time; [primitives] is the
     * resulting ordered list. The projection consumes [primitives] identically to how
     * it consumes a referenced `<filter>`'s primitive list — no synthetic document
     * element is created.
     *
     * Each primitive takes the result of the one before it. They are applied in sRGB,
     * as Filter Effects 1 defines for these functions; `color-interpolation-filters`
     * and [FilterPrimitive.colorInterpolationLinear] do not count here.
     */
    public data class Inline(
        val primitives: ImmutableList<FilterPrimitive>,
    ) : FilterValue
}
