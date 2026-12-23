package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.CharCursor
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI

private const val CUBIC_ARGUMENT_COUNT = 6
private const val SMOOTH_CUBIC_ARGUMENT_COUNT = 4
private const val QUADRATIC_ARGUMENT_COUNT = 4
private const val CUBIC_SECOND_CONTROL_Y = 3
private const val CUBIC_END_X = 4
private const val CUBIC_END_Y = 5
private const val TWO_PAIR_END_Y = 3

/**
 * Result of parsing a `d` attribute: the [data] recovered and whether
 * the source was [complete] — `false` when a malformed token, a bad
 * arc flag, a missing coordinate, or an unknown command letter cut the
 * scan short. Per SVG §9.5.4 the path renders up to (but not
 * including) the first errored command, so the caller records a
 * warning while keeping the valid prefix — the same recovery as
 * `points` ([PointsParse]) and deliberately UNLIKE the `transform`
 * whole-attribute policy.
 */
internal data class PathDataParse(
    val data: PathData,
    val complete: Boolean,
)

/**
 * Parse the SVG `d=` path-data mini-language into absolute
 * [PathCommand]s.
 *
 * All ten command letters (M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t,
 * A/a, Z/z) are supported. The output is normalized:
 * - relative (lowercase) variants are resolved against the current
 *   point at parse time — every emitted command is absolute;
 * - `H`/`V` lower to [PathCommand.LineTo];
 * - `S`/`T` lower to [PathCommand.CubicTo]/[PathCommand.QuadTo] with
 *   the spec's control-point reflection (reflection only chains within
 *   the same curve family);
 * - `A` keeps [PathCommand.ArcTo] as a first-class primitive, with
 *   `xAxisRotation` converted from the attribute's degrees to RADIANS
 *   (the [PathCommand.ArcTo] contract);
 * - implicit repetition is resolved (`M 0 0 10 0` emits an implicit
 *   `LineTo`; repeated argument runs repeat their command).
 *
 * Number grammar matches SVG: optional sign, decimals without leading
 * zero, scientific notation, packed tokens (`10-20` is two numbers;
 * `1.5.5` is `1.5` and `.5`). Arc flags are single `0`/`1` characters
 * that need no separator from the following number.
 */
internal fun parseSvgPathData(raw: String): PathDataParse {
    val scanner = PathScanner(raw)
    val out = mutableListOf<PathCommand>()

    scanner.skipWsp()
    if (scanner.atEnd) {
        return PathDataParse(PathData(persistentListOf()), complete = true)
    }
    // The first command must be a moveto.
    if (scanner.peek() != 'M' && scanner.peek() != 'm') {
        return pathPrefix(out)
    }

    // Current point, subpath start, and the reflection state for S/T:
    // the last control point of the previous cubic/quadratic.
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    var reflX = 0f
    var reflY = 0f
    var prevCubic = false
    var prevQuad = false

    var cmd = ' '
    while (true) {
        scanner.skipCommaWsp()
        if (scanner.atEnd) {
            return pathDone(out)
        }
        if (scanner.peekIsLetter()) {
            cmd = scanner.readLetter()
            scanner.skipWsp()
        } else {
            // Implicit repetition: extra argument runs repeat the previous
            // command; after a moveto they are linetos; after a closepath
            // a bare coordinate is an error.
            cmd =
                when (cmd) {
                    'M' -> 'L'
                    'm' -> 'l'
                    'Z', 'z' -> return pathPrefix(out)
                    else -> cmd
                }
        }
        val relative = cmd in 'a'..'z'
        when (cmd) {
            'M', 'm' -> {
                val x = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val y = scanner.readNumber() ?: return pathPrefix(out)
                cx =
                    if (relative) {
                        cx + x
                    } else {
                        x
                    }
                cy =
                    if (relative) {
                        cy + y
                    } else {
                        y
                    }
                sx = cx
                sy = cy
                out += PathCommand.MoveTo(cx, cy)
                prevCubic = false
                prevQuad = false
            }

            'L', 'l' -> {
                val x = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val y = scanner.readNumber() ?: return pathPrefix(out)
                cx =
                    if (relative) {
                        cx + x
                    } else {
                        x
                    }
                cy =
                    if (relative) {
                        cy + y
                    } else {
                        y
                    }
                out += PathCommand.LineTo(cx, cy)
                prevCubic = false
                prevQuad = false
            }

            'H', 'h' -> {
                val x = scanner.readNumber() ?: return pathPrefix(out)
                cx =
                    if (relative) {
                        cx + x
                    } else {
                        x
                    }
                out += PathCommand.LineTo(cx, cy)
                prevCubic = false
                prevQuad = false
            }

            'V', 'v' -> {
                val y = scanner.readNumber() ?: return pathPrefix(out)
                cy =
                    if (relative) {
                        cy + y
                    } else {
                        y
                    }
                out += PathCommand.LineTo(cx, cy)
                prevCubic = false
                prevQuad = false
            }

            'C', 'c' -> {
                val n = scanner.readNumbers(CUBIC_ARGUMENT_COUNT) ?: return pathPrefix(out)
                val bx =
                    if (relative) {
                        cx
                    } else {
                        0f
                    }
                val by =
                    if (relative) {
                        cy
                    } else {
                        0f
                    }
                val x1 = bx + n[0]
                val y1 = by + n[1]
                val x2 = bx + n[2]
                val y2 = by + n[CUBIC_SECOND_CONTROL_Y]
                cx = bx + n[CUBIC_END_X]
                cy = by + n[CUBIC_END_Y]
                out += PathCommand.CubicTo(x1, y1, x2, y2, cx, cy)
                reflX = x2
                reflY = y2
                prevCubic = true
                prevQuad = false
            }

            'S', 's' -> {
                val n = scanner.readNumbers(SMOOTH_CUBIC_ARGUMENT_COUNT) ?: return pathPrefix(out)
                val x1 =
                    if (prevCubic) {
                        2f * cx - reflX
                    } else {
                        cx
                    }
                val y1 =
                    if (prevCubic) {
                        2f * cy - reflY
                    } else {
                        cy
                    }
                val bx =
                    if (relative) {
                        cx
                    } else {
                        0f
                    }
                val by =
                    if (relative) {
                        cy
                    } else {
                        0f
                    }
                val x2 = bx + n[0]
                val y2 = by + n[1]
                cx = bx + n[2]
                cy = by + n[TWO_PAIR_END_Y]
                out += PathCommand.CubicTo(x1, y1, x2, y2, cx, cy)
                reflX = x2
                reflY = y2
                prevCubic = true
                prevQuad = false
            }

            'Q', 'q' -> {
                val n = scanner.readNumbers(QUADRATIC_ARGUMENT_COUNT) ?: return pathPrefix(out)
                val bx =
                    if (relative) {
                        cx
                    } else {
                        0f
                    }
                val by =
                    if (relative) {
                        cy
                    } else {
                        0f
                    }
                val x1 = bx + n[0]
                val y1 = by + n[1]
                cx = bx + n[2]
                cy = by + n[TWO_PAIR_END_Y]
                out += PathCommand.QuadTo(x1, y1, cx, cy)
                reflX = x1
                reflY = y1
                prevCubic = false
                prevQuad = true
            }

            'T', 't' -> {
                val n = scanner.readNumbers(2) ?: return pathPrefix(out)
                val x1 =
                    if (prevQuad) {
                        2f * cx - reflX
                    } else {
                        cx
                    }
                val y1 =
                    if (prevQuad) {
                        2f * cy - reflY
                    } else {
                        cy
                    }
                val bx =
                    if (relative) {
                        cx
                    } else {
                        0f
                    }
                val by =
                    if (relative) {
                        cy
                    } else {
                        0f
                    }
                cx = bx + n[0]
                cy = by + n[1]
                out += PathCommand.QuadTo(x1, y1, cx, cy)
                reflX = x1
                reflY = y1
                prevCubic = false
                prevQuad = true
            }

            'A', 'a' -> {
                val rx = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val ry = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val rotDeg = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val largeArc = scanner.readFlag() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val sweep = scanner.readFlag() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val x = scanner.readNumber() ?: return pathPrefix(out)
                scanner.skipCommaWsp()
                val y = scanner.readNumber() ?: return pathPrefix(out)
                cx =
                    if (relative) {
                        cx + x
                    } else {
                        x
                    }
                cy =
                    if (relative) {
                        cy + y
                    } else {
                        y
                    }
                out +=
                    PathCommand.ArcTo(
                        rx = rx,
                        ry = ry,
                        xAxisRotation = rotDeg / DEGREES_PER_HALF_TURN * PI.toFloat(),
                        largeArc = largeArc,
                        sweep = sweep,
                        x = cx,
                        y = cy,
                    )
                prevCubic = false
                prevQuad = false
            }

            'Z', 'z' -> {
                out += PathCommand.Close
                cx = sx
                cy = sy
                prevCubic = false
                prevQuad = false
            }

            else -> {
                return pathPrefix(out)
            }
        }
    }
}

/** The valid-PREFIX result: [out] holds every command parsed before the first error. */
private fun pathPrefix(out: List<PathCommand>): PathDataParse = PathDataParse(PathData(out.toPersistentList()), complete = false)

/** The COMPLETE result: [out] is the full command list, parsed cleanly to the end. */
private fun pathDone(out: List<PathCommand>): PathDataParse = PathDataParse(PathData(out.toPersistentList()), complete = true)

/**
 * Cursor over a `d` attribute string. `read*` methods return `null`
 * on a grammar violation so [parseSvgPathData] can stop at the valid
 * prefix.
 */
private class PathScanner(
    s: String,
) : CharCursor(s) {
    fun peekIsLetter(): Boolean = !atEnd && (s[i] in 'a'..'z' || s[i] in 'A'..'Z')

    fun readLetter(): Char = s[i++]

    /** Consume `wsp* [","] wsp*` — at most one comma. */
    fun skipCommaWsp() {
        skipWsp()
        if (!atEnd && s[i] == ',') {
            i++
            skipWsp()
        }
    }

    /**
     * Read one SVG number by grammar — `sign? (digits frac? | frac)
     * exponent?` — NOT by charset run, so packed forms split correctly:
     * a second `.` or a sign starts the next number (`1.5.5`, `10-20`).
     */
    fun readNumber(): Float? {
        val start = i
        if (!atEnd && (s[i] == '+' || s[i] == '-')) {
            i++
        }
        var sawDigit = false
        while (!atEnd && s[i].isDigit()) {
            i++
            sawDigit = true
        }
        if (!atEnd && s[i] == '.') {
            i++
            while (!atEnd && s[i].isDigit()) {
                i++
                sawDigit = true
            }
        }
        if (!sawDigit) {
            i = start
            return null
        }
        if (!atEnd && (s[i] == 'e' || s[i] == 'E')) {
            val expStart = i
            i++
            if (!atEnd && (s[i] == '+' || s[i] == '-')) {
                i++
            }
            var expDigit = false
            while (!atEnd && s[i].isDigit()) {
                i++
                expDigit = true
            }
            // A bare `e` with no digits is not an exponent — leave it
            // for the caller (it will fail as an unknown command).
            if (!expDigit) {
                i = expStart
            }
        }
        return s.substring(start, i).toFloatOrNull()
    }

    /** Read [count] comma-wsp-separated numbers, or `null` if any fails. */
    fun readNumbers(count: Int): FloatArray? {
        val result = FloatArray(count)
        for (k in 0 until count) {
            if (k > 0) {
                skipCommaWsp()
            }
            result[k] = readNumber() ?: return null
        }
        return result
    }

    /**
     * Read an arc flag: exactly one `0` or `1` character. Flags need no
     * separator from what follows (`"1140"` is two flags then `40`).
     */
    fun readFlag(): Boolean? =
        when (peek()) {
            '0' -> {
                i++
                false
            }

            '1' -> {
                i++
                true
            }

            else -> {
                null
            }
        }
}
