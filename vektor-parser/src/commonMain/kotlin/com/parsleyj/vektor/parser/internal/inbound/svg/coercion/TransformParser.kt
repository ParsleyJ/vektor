package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Affine
import kotlin.math.PI

private const val MATRIX_ARGUMENT_COUNT = 6
private const val MATRIX_D_INDEX = 3
private const val MATRIX_TRANSLATE_X_INDEX = 4
private const val MATRIX_TRANSLATE_Y_INDEX = 5
private const val ROTATE_ABOUT_POINT_ARGUMENT_COUNT = 3

/**
 * Parse the SVG `transform=` attribute mini-language, also used by the CSS
 * `transform` property, `gradientTransform` and `patternTransform`, into a
 * single composed [Affine].
 *
 * Grammar (SVG 1.1 §7.6 / SVG2): a comma-wsp separated list of
 * `matrix(6) | translate(1|2) | scale(1|2) | rotate(1|3) | skewX(1) |
 * skewY(1)` calls. Arguments may also be packed as in path data
 * (`10-20`, `.5.5`): SVG 1.1 asks for a separator, CSS Transforms does
 * not. Function names are case-sensitive; angles without a unit are in
 * degrees (converted to radians here — [Affine] factories take
 * radians). The list composes with the leftmost call outermost:
 * `translate(10) rotate(45)` ≡ `Affine.translate(10,0) * Affine.rotate(…)`,
 * i.e. points are rotated first, then translated.
 *
 * Units, from CSS Transforms, follow their number directly and in any letter
 * case: `px` on both arguments of `translate` and on the centre of `rotate`;
 * `deg`, `rad`, `turn` or `grad` on the angle of `rotate`, `skewX` and
 * `skewY`. `scale` and `matrix` take none. After a unit the next argument
 * needs a separator.
 *
 * **Error policy — whole-attribute invalidation:** ANY error (unknown
 * function, wrong arg count, malformed number, unknown or misplaced
 * unit, angle too large to hold in degrees, unbalanced parens,
 * trailing junk, empty input) returns `null`; the caller warns and
 * treats the attribute as unset (identity). There is no valid-prefix
 * recovery: a half-applied transform chain positions the element
 * somewhere actively misleading. This deliberately differs from the
 * `points` list ([parseSvgPoints]), whose spec rule keeps the valid
 * prefix.
 */
internal fun parseSvgTransform(raw: String): Affine? {
    val scanner = TransformScanner(s = raw)
    scanner.skipWsp()
    if (scanner.atEnd) {
        return null
    }
    var acc = Affine.identity()
    while (true) {
        val name = scanner.readLetters()
        scanner.skipWsp()
        if (!scanner.consume(c = '(')) {
            return null
        }
        val args = scanner.readArguments(function = name) ?: return null
        acc *= transformFunction(name = name, args = args) ?: return null
        scanner.skipWsp()
        if (scanner.atEnd) {
            return acc
        }
        // Between calls: at most one comma; a trailing comma (or a
        // doubled one, which leaves the cursor on `,` where a function
        // name is expected) announces a call that never arrives → error.
        if (scanner.consume(c = ',')) {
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
                        a = args[0],
                        b = args[1],
                        c = args[2],
                        d = args[MATRIX_D_INDEX],
                        e = args[MATRIX_TRANSLATE_X_INDEX],
                        f = args[MATRIX_TRANSLATE_Y_INDEX],
                    )
                }

                else -> {
                    null
                }
            }
        }

        "translate" -> {
            when (args.size) {
                1 -> Affine.translate(tx = args[0], ty = 0f)
                2 -> Affine.translate(tx = args[0], ty = args[1])
                else -> null
            }
        }

        "scale" -> {
            when (args.size) {
                1 -> Affine.scale(sx = args[0], sy = args[0])
                2 -> Affine.scale(sx = args[0], sy = args[1])
                else -> null
            }
        }

        "rotate" -> {
            when (args.size) {
                1 -> Affine.rotate(radians = degreesToRadians(degrees = args[0]))

                ROTATE_ABOUT_POINT_ARGUMENT_COUNT ->
                    Affine.rotate(
                        radians = degreesToRadians(degrees = args[0]),
                        cx = args[1],
                        cy = args[2],
                    )

                else -> null
            }
        }

        "skewX" -> {
            when (args.size) {
                1 -> Affine.skewX(radians = degreesToRadians(degrees = args[0]))
                else -> null
            }
        }

        "skewY" -> {
            when (args.size) {
                1 -> Affine.skewY(radians = degreesToRadians(degrees = args[0]))
                else -> null
            }
        }

        else -> {
            null
        }
    }

/**
 * Value of the argument at [index] of [function] in user units or degrees, or
 * `null` when that argument does not take [unit].
 */
private fun argumentValue(
    function: String,
    index: Int,
    number: Float,
    unit: String,
): Float? =
    when (function) {
        "translate" -> {
            lengthInUserUnits(number = number, unit = unit)
        }

        "rotate" -> {
            if (index == 0) {
                angleInDegrees(value = number, unit = unit)
            } else {
                lengthInUserUnits(number = number, unit = unit)
            }
        }

        "skewX", "skewY" -> {
            angleInDegrees(value = number, unit = unit)
        }

        else -> {
            if (unit.isEmpty()) {
                number
            } else {
                null
            }
        }
    }

private fun lengthInUserUnits(
    number: Float,
    unit: String,
): Float? =
    if (unit.isEmpty() || unit.equals(other = PX_SUFFIX, ignoreCase = true)) {
        number
    } else {
        null
    }

private fun degreesToRadians(degrees: Float): Float = degrees / DEGREES_PER_HALF_TURN * PI.toFloat()

/**
 * Minimal cursor over a transform-attribute string. [readNumber] and
 * [readArguments] return `null` on a grammar violation so
 * [parseSvgTransform] can propagate the whole-attribute failure.
 */
private class TransformScanner(
    s: String,
) : SvgNumberScanner(s = s) {
    /** Read a run of ASCII letters — a transform function name or a unit; empty when there is none. */
    fun readLetters(): String {
        val start = i
        while (!atEnd && (s[i] in 'a'..'z' || s[i] in 'A'..'Z')) {
            i++
        }
        return s.substring(startIndex = start, endIndex = i)
    }

    /**
     * Read `wsp* argument (comma-wsp? argument)* wsp* ")"`, where an argument
     * is a number and an optional unit, returning the [argumentValue]s for
     * [function]. `null` when a number or the closing paren is missing, or when
     * a unit is refused or runs into the next argument. A comma must be
     * followed by a number.
     */
    fun readArguments(function: String): List<Float>? {
        val args = mutableListOf<Float>()
        skipWsp()
        while (true) {
            val number = readNumber() ?: return null
            val unit = readLetters()
            if (unit.isNotEmpty() && !atWsp && peek() != ',' && peek() != ')') {
                return null
            }
            args.add(
                element =
                    argumentValue(function = function, index = args.size, number = number, unit = unit) ?: return null,
            )
            if (!skipCommaWsp() && consume(c = ')')) {
                return args
            }
        }
    }
}
