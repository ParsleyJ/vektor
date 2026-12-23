package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.CharCursor
import kotlin.math.PI

private const val MATRIX_ARGUMENT_COUNT = 6
private const val MATRIX_D_INDEX = 3
private const val MATRIX_TRANSLATE_X_INDEX = 4
private const val MATRIX_TRANSLATE_Y_INDEX = 5
private const val ROTATE_ABOUT_POINT_ARGUMENT_COUNT = 3
private const val NUMBER_SIGN_DECIMAL_AND_EXPONENT = "+-.eE"

/**
 * Parse the SVG `transform=` attribute mini-language into a single
 * composed [Affine].
 *
 * Grammar (SVG 1.1 §7.6 / SVG2): a comma-wsp separated list of
 * `matrix(6) | translate(1|2) | scale(1|2) | rotate(1|3) | skewX(1) |
 * skewY(1)` calls. Function names are case-sensitive; angles are in
 * degrees (converted to radians here — [Affine] factories take
 * radians). The list composes with the leftmost call outermost:
 * `translate(10) rotate(45)` ≡ `Affine.translate(10,0) * Affine.rotate(…)`,
 * i.e. points are rotated first, then translated.
 *
 * **Error policy — whole-attribute invalidation:** ANY error (unknown
 * function, wrong arg count, malformed number, unbalanced parens,
 * trailing junk, empty input) returns `null`; the caller warns and
 * treats the attribute as unset (identity). There is no valid-prefix
 * recovery: a half-applied transform chain positions the element
 * somewhere actively misleading. This deliberately differs from the
 * `points` list ([parseSvgPoints]), whose spec rule keeps the valid
 * prefix.
 */
internal fun parseSvgTransform(raw: String): Affine? {
    val scanner = TransformScanner(raw)
    scanner.skipWsp()
    if (scanner.atEnd) {
        return null
    }
    var acc = Affine.identity()
    while (true) {
        val name = scanner.readFunctionName() ?: return null
        scanner.skipWsp()
        if (!scanner.consume('(')) {
            return null
        }
        val args = scanner.readArguments() ?: return null
        acc *= transformFunction(name, args) ?: return null
        scanner.skipWsp()
        if (scanner.atEnd) {
            return acc
        }
        // Between calls: at most one comma; a trailing comma (or a
        // doubled one, which leaves the cursor on `,` where a function
        // name is expected) announces a call that never arrives → error.
        if (scanner.consume(',')) {
            scanner.skipWsp()
            if (scanner.atEnd) {
                return null
            }
        }
    }
}

/**
 * Map one transform-function call to its [Affine], or `null` when the
 * name is unknown or [args] has an arity the function does not accept.
 */
private fun transformFunction(
    name: String,
    args: List<Float>,
): Affine? =
    when (name) {
        "matrix" -> {
            when (args.size) {
                MATRIX_ARGUMENT_COUNT -> {
                    Affine.matrix(
                        args[0],
                        args[1],
                        args[2],
                        args[MATRIX_D_INDEX],
                        args[MATRIX_TRANSLATE_X_INDEX],
                        args[MATRIX_TRANSLATE_Y_INDEX],
                    )
                }

                else -> {
                    null
                }
            }
        }

        "translate" -> {
            when (args.size) {
                1 -> Affine.translate(args[0], 0f)
                2 -> Affine.translate(args[0], args[1])
                else -> null
            }
        }

        "scale" -> {
            when (args.size) {
                1 -> Affine.scale(args[0], args[0])
                2 -> Affine.scale(args[0], args[1])
                else -> null
            }
        }

        "rotate" -> {
            when (args.size) {
                1 -> Affine.rotate(degreesToRadians(args[0]))
                ROTATE_ABOUT_POINT_ARGUMENT_COUNT -> Affine.rotate(degreesToRadians(args[0]), args[1], args[2])
                else -> null
            }
        }

        "skewX" -> {
            when (args.size) {
                1 -> Affine.skewX(degreesToRadians(args[0]))
                else -> null
            }
        }

        "skewY" -> {
            when (args.size) {
                1 -> Affine.skewY(degreesToRadians(args[0]))
                else -> null
            }
        }

        else -> {
            null
        }
    }

private fun degreesToRadians(degrees: Float): Float = degrees / DEGREES_PER_HALF_TURN * PI.toFloat()

/**
 * Minimal cursor over a transform-attribute string. All `read*` methods
 * return `null` on a grammar violation so [parseSvgTransform] can
 * propagate the whole-attribute failure.
 */
private class TransformScanner(
    s: String,
) : CharCursor(s) {
    /**
     * Consume `wsp* [","] wsp*` — the separator between arguments.
     * Returns `false` when MORE than one comma is found (`"10,,20"` is
     * malformed). A zero-length separator is accepted.
     */
    fun skipCommaWsp(): Boolean {
        skipWsp()
        if (!atEnd && s[i] == ',') {
            i++
            skipWsp()
            if (!atEnd && s[i] == ',') {
                return false
            }
        }
        return true
    }

    /** Read a run of ASCII letters — a transform function name. */
    fun readFunctionName(): String? {
        val start = i
        while (!atEnd && (s[i] in 'a'..'z' || s[i] in 'A'..'Z')) {
            i++
        }
        return if (i == start) {
            null
        } else {
            s.substring(start, i)
        }
    }

    /**
     * Read `wsp* number (comma-wsp number)* wsp* ")"`, returning the
     * argument list. Returns `null` on a malformed number, a missing
     * closing paren, an empty argument list, or a doubled comma.
     */
    fun readArguments(): List<Float>? {
        val args = mutableListOf<Float>()
        skipWsp()
        while (true) {
            if (atEnd) {
                return null
            }
            if (s[i] == ')') {
                i++
                return args.ifEmpty { null }
            }
            val value = readNumber() ?: return null
            args.add(value)
            if (!skipCommaWsp()) {
                return null
            }
        }
    }

    /**
     * Read one float token: the longest run of characters from the SVG
     * number charset (sign, digits, decimal point, exponent), validated
     * by [String.toFloatOrNull]. `"10-20"` scans as one token and fails
     * validation — transform arguments require comma-wsp separation.
     */
    private fun readNumber(): Float? {
        val start = i
        while (!atEnd && (s[i].isDigit() || s[i] in NUMBER_SIGN_DECIMAL_AND_EXPONENT)) {
            i++
        }
        if (i == start) {
            return null
        }
        return s.substring(start, i).toFloatOrNull()
    }
}
