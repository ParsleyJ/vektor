package com.parsleyj.vektor.core

/**
 * A paint specification — what color or pattern fills (or strokes) a
 * geometric primitive.
 *
 * Issue 04 only models a single solid-color variant. Later phases add
 * `Paint.None` (for `fill="none"`) and `Paint.Ref` (for gradient and
 * pattern references). The sealed shape is fixed at v1 so new variants
 * wait for v2.
 */
sealed interface Paint {
    /** A flat fill of the given [color] — the simplest paint. */
    data class Solid(val color: Color) : Paint
}
