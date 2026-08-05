package com.parsleyj.vektor.core.paint

/**
 * A paint specification — what color or pattern fills (or strokes) a
 * geometric primitive.
 *
 * This is the complete surface; the sealed shape is fixed, so new
 * variants wait for a later version. Only [Solid] and [None] draw today:
 * [CurrentColor] is resolved by the style cascade and
 * [Ref] by paint-server lookup before anything reaches a
 * renderer — until those land, the renderer applies the spec-correct
 * fallbacks (initial color black; unresolvable reference paints
 * nothing).
 */
public sealed interface Paint {
    /** A flat fill of the given [color] — the simplest paint. */
    public data class Solid(
        val color: Color,
    ) : Paint

    /** `fill="none"` / `stroke="none"` — the primitive is not painted. */
    public data object None : Paint

    /**
     * `fill="currentColor"` — deferred reference to the element's
     * inherited `color` property, resolved during the style cascade.
     */
    public data object CurrentColor : Paint

    /**
     * `fill="url(#id)"` — a reference to a paint server (gradient or
     * pattern) by its SVG `id`, resolved at projection time.
     *
     * @property id the referenced paint server's SVG `id`.
     * @property fallback the paint after the reference (`fill="url(#id) green"`),
     *   used when the server paints nothing — a missing id, a non-invertible
     *   `gradientTransform`, a stop-less gradient, etc. `null` when no fallback
     *   was given. Per the SVG `<paint>` grammar the fallback is a `<color>` or
     *   `none`, so it is only ever [Solid], [CurrentColor], or [None].
     */
    public data class Ref(
        val id: String,
        val fallback: Paint? = null,
    ) : Paint

    /**
     * `fill="context-fill"` (SVG 2, issue #186): defers to the FILL of the
     * element that references this content through a shadow tree — the
     * marker-bearing shape for `<marker>` content (substituted at marker
     * expansion, where the shape's resolved style is in hand) or the `<use>`
     * element for use-shadow content (lowered to plain inheritance at
     * expansion, since the instantiated clone inherits through the `<use>`
     * position). With no context — reaching paint resolution un-substituted —
     * it falls back to no paint, mirroring `none`.
     */
    public data object ContextFill : Paint

    /**
     * `fill="context-stroke"` (SVG 2, issue #186): like [ContextFill] but
     * defers to the referencing element's STROKE paint. Same substitution
     * points and same no-context fallback.
     */
    public data object ContextStroke : Paint
}
