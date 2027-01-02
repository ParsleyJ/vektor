package com.parsleyj.vektor.build

import com.parsleyj.vektor.build.VektorDsl
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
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

    internal fun toPathData(): PathData = PathData(commands = commands.toPersistentList())
}

/**
 * Start a new subpath at ([x], [y]) without drawing to it.
 *
 * Intent: position the cursor for the commands that follow inside `path { ... }`.
 * Behaviour: appends a [PathCommand.MoveTo] with absolute coordinates
 * ([x], [y]) in the path's local (SVG user) space. No segment is drawn, and
 * the previous subpath, if any, is left open. Returns nothing.
 */
context(scope: PathScope)
public fun moveTo(
    x: Float,
    y: Float,
) {
    scope.append(command = PathCommand.MoveTo(x = x, y = y))
}

/**
 * Draw a straight line from the current point to ([x], [y]).
 *
 * Intent: add one straight segment inside `path { ... }`.
 * Behaviour: appends a [PathCommand.LineTo] with the absolute endpoint
 * ([x], [y]) in the path's local space; the segment starts at the current
 * point (the last move/line/curve/arc endpoint, or the subpath start after
 * [close]). Returns nothing.
 */
context(scope: PathScope)
public fun lineTo(
    x: Float,
    y: Float,
) {
    scope.append(command = PathCommand.LineTo(x = x, y = y))
}

/**
 * Draw a cubic Bézier curve from the current point to ([x], [y]).
 *
 * Intent: add one cubic segment inside `path { ... }`.
 * Behaviour: appends a [PathCommand.CubicTo] with absolute control points
 * ([x1], [y1]) and ([x2], [y2]) and absolute endpoint ([x], [y]), all in
 * the path's local space; the curve starts at the current point. Returns
 * nothing.
 */
context(scope: PathScope)
public fun cubicTo(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    x: Float,
    y: Float,
) {
    scope.append(command = PathCommand.CubicTo(x1 = x1, y1 = y1, x2 = x2, y2 = y2, x = x, y = y))
}

/**
 * Draw a quadratic Bézier curve from the current point to ([x], [y]).
 *
 * Intent: add one quadratic segment inside `path { ... }`.
 * Behaviour: appends a [PathCommand.QuadTo] with the absolute control
 * point ([x1], [y1]) and absolute endpoint ([x], [y]), all in the path's
 * local space; the curve starts at the current point. Returns nothing.
 */
context(scope: PathScope)
public fun quadTo(
    x1: Float,
    y1: Float,
    x: Float,
    y: Float,
) {
    scope.append(command = PathCommand.QuadTo(x1 = x1, y1 = y1, x = x, y = y))
}

/**
 * Draw an elliptical arc from the current point to ([x], [y]).
 *
 * Intent: add one SVG arc segment inside `path { ... }`.
 * Behaviour: appends a [PathCommand.ArcTo] with radii ([rx], [ry]) and the
 * absolute endpoint ([x], [y]) in the path's local space. [xAxisRotation]
 * is in RADIANS per the [PathCommand.ArcTo] contract (the SVG attribute's
 * degrees are converted at parse time; DSL callers pass radians directly,
 * e.g. via `deg(degrees)`), and [largeArc]/[sweep] select which of the
 * candidate arcs is drawn. Returns nothing.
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
    scope.append(
        command =
            PathCommand.ArcTo(
                rx = rx,
                ry = ry,
                xAxisRotation = xAxisRotation,
                largeArc = largeArc,
                sweep = sweep,
                x = x,
                y = y,
            ),
    )
}

/**
 * Close the current subpath with a straight line back to its start.
 *
 * Intent: finish a subpath inside `path { ... }` (canonical use: filled shapes).
 * Behaviour: appends a [PathCommand.Close]; the current point becomes the
 * subpath's starting point for any following segment. Returns nothing.
 */
context(scope: PathScope)
public fun close() {
    scope.append(command = PathCommand.Close)
}
