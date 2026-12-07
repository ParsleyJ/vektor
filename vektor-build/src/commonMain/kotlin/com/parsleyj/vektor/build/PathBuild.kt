package com.parsleyj.vektor.build

import com.parsleyj.vektor.build.VektorDsl
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import kotlinx.collections.immutable.toPersistentList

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
    private val commands: MutableList<PathCommand> = mutableListOf()

    internal fun append(command: PathCommand) {
        commands += command
    }

    internal fun toPathData(): PathData = PathData(commands.toPersistentList())
}

/** Append a [PathCommand.MoveTo] — start a new subpath at ([x], [y]). */
context(scope: PathScope)
public fun moveTo(
    x: Float,
    y: Float,
) {
    scope.append(PathCommand.MoveTo(x, y))
}

/** Append a [PathCommand.LineTo] to ([x], [y]). */
context(scope: PathScope)
public fun lineTo(
    x: Float,
    y: Float,
) {
    scope.append(PathCommand.LineTo(x, y))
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
    scope.append(PathCommand.CubicTo(x1, y1, x2, y2, x, y))
}

/** Append a [PathCommand.QuadTo] with control ([x1], [y1]). */
context(scope: PathScope)
public fun quadTo(
    x1: Float,
    y1: Float,
    x: Float,
    y: Float,
) {
    scope.append(PathCommand.QuadTo(x1, y1, x, y))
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
    scope.append(PathCommand.ArcTo(rx, ry, xAxisRotation, largeArc, sweep, x, y))
}

/** Append a [PathCommand.Close], closing the current subpath. */
context(scope: PathScope)
public fun close() {
    scope.append(PathCommand.Close)
}
