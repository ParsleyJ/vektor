package com.parsleyj.vektor.core

/**
 * A paint specification — what color or pattern fills (or strokes) a
 * geometric primitive.
 *
 * This is the complete v1 surface; the sealed shape is fixed, so new
 * variants wait for v2. Only [Solid] and [None] draw today:
 * [CurrentColor] is resolved by the style cascade (issue 09) and
 * [Ref] by paint-server lookup (issue 11) before anything reaches a
 * renderer — until those land, the renderer applies the spec-correct
 * fallbacks (initial color black; unresolvable reference paints
 * nothing).
 */
sealed interface Paint {
    /** A flat fill of the given [color] — the simplest paint. */
    data class Solid(
        val color: Color,
    ) : Paint

    /** `fill="none"` / `stroke="none"` — the primitive is not painted. */
    data object None : Paint

    /**
     * `fill="currentColor"` — deferred reference to the element's
     * inherited `color` property, resolved during the style cascade.
     */
    data object CurrentColor : Paint

    /**
     * `fill="url(#id)"` — a reference to a paint server (gradient or
     * pattern) by its SVG `id`, resolved at projection time once
     * `<defs>` support lands.
     *
     * @property id the referenced paint server's SVG `id`.
     */
    data class Ref(
        val id: String,
    ) : Paint
}
