package com.parsleyj.vektor.document.style

/**
 * The value of the `clip-path` presentation property.
 *
 * A `clip-path` is either a reference to a `<clipPath>` element
 * ([Ref], the `url(#id)` form) or a CSS Shapes `<basic-shape>`
 * positioned against a [GeometryBox] ([Shape]). `null` on
 * [Style.clipPath] means none/unset — there is no non-null encoding of
 * "no clip", so the absence is carried by the nullable field rather
 * than a variant here.
 */
public sealed interface ClipPathValue {
    /**
     * The `url(#id)` form: clip to the `<clipPath>` element identified
     * by the bare fragment [id].
     */
    public data class Ref(
        val id: String,
    ) : ClipPathValue

    /**
     * The CSS `<basic-shape>` form: clip to [shape] positioned against
     * [referenceBox]. Produced from `circle(...)`, `ellipse(...)`,
     * `inset(...)`, `polygon(...)`, and `path(...)` CSS values.
     */
    public data class Shape(
        val shape: BasicShape,
        val referenceBox: GeometryBox,
    ) : ClipPathValue
}
