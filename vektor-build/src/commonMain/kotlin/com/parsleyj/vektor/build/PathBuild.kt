// The DSL functions below ARE documented, but detekt 1.23.8's bundled Kotlin
// compiler predates context parameters (`context(scope: PathScope)`) and cannot
// associate the preceding KDoc across that line — so it false-positives on
// UndocumentedPublicFunction here. Re-verified against the live gate in #307:
// with the suppression lifted detekt flags all six command functions, every one
// of which is documented.
//
// CAVEAT: the suppression is file-wide, so the KDoc gate cannot see this file at
// all — KDoc here is enforced by review, not by the build. Drop the suppression
// once detekt ships a Kotlin 2.2+ parser and let the gate take over.
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.build.VektorDsl
import com.parsleyj.vektor.core.path.PathCommand

/**
 * Mutable accumulator behind the `path { ... }` DSL block.
 *
 * The command vocabulary ([moveTo], [lineTo], [cubicTo], [quadTo],
 * [arcTo], [close]) is exposed as top-level *context-parameter*
 * functions rather than members: user code can define its own
 * composable helpers —
 *
 * ```kotlin
 * context(_: PathScope)
 * fun star(cx: Float, cy: Float, r: Float) { moveTo(...); lineTo(...) }
 * ```
 *
 * — and call them inside any `path { ... }` block; the enclosing
 * scope satisfies the context parameter without extension-function
 * syntax. The block itself is a context lambda
 * (`context(PathScope) () -> Unit`): the factory provides the
 * `PathScope` context via `with(scope) { block() }`, keeping the
 * call-site syntax identical to the rest of the Build DSL.
 *
 * All coordinates are absolute and in the path's local space —
 * matching the [PathCommand] contract. There are no relative
 * variants; Kotlin call sites compute coordinates directly.
 */
@VektorDsl
public class PathScope internal constructor() {
    internal val commands = mutableListOf<PathCommand>()
}

/** Append a [PathCommand.MoveTo] — start a new subpath at ([x], [y]). */
context(scope: PathScope)
public fun moveTo(
    x: Float,
    y: Float,
) {
    scope.commands += PathCommand.MoveTo(x, y)
}

/** Append a [PathCommand.LineTo] to ([x], [y]). */
context(scope: PathScope)
public fun lineTo(
    x: Float,
    y: Float,
) {
    scope.commands += PathCommand.LineTo(x, y)
}

/** Append a [PathCommand.CubicTo] with controls ([x1], [y1]), ([x2], [y2]). */
context(scope: PathScope)
public fun cubicTo(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    x: Float,
    y: Float,
) {
    scope.commands += PathCommand.CubicTo(x1, y1, x2, y2, x, y)
}

/** Append a [PathCommand.QuadTo] with control ([x1], [y1]). */
context(scope: PathScope)
public fun quadTo(
    x1: Float,
    y1: Float,
    x: Float,
    y: Float,
) {
    scope.commands += PathCommand.QuadTo(x1, y1, x, y)
}

/**
 * Append a [PathCommand.ArcTo]. [xAxisRotation] is in RADIANS per the
 * [PathCommand.ArcTo] contract (the SVG attribute's degrees are
 * converted at parse time; DSL callers pass radians directly).
 */
context(scope: PathScope)
public fun arcTo(
    rx: Float,
    ry: Float,
    xAxisRotation: Float,
    largeArc: Boolean,
    sweep: Boolean,
    x: Float,
    y: Float,
) {
    scope.commands += PathCommand.ArcTo(rx, ry, xAxisRotation, largeArc, sweep, x, y)
}

/** Append a [PathCommand.Close], closing the current subpath. */
context(scope: PathScope)
public fun close() {
    scope.commands += PathCommand.Close
}
