package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.CharCursor

// Numeric attribute coercers (split from AttributeCoercion.kt): the
// number/length/angle tier map and its parsers.

// ---- number parsing: the tier map ------------------------------------------
// An attribute-level numeric value parses through exactly ONE of these, picked
// by the grammar the attribute accepts — do not add another float parser:
//   * parseSvgFloat   — bare `<number>`, no units (filter-primitive numerics).
//   * parseLengthInUserUnits — `<length>` in user units
//                       (stroke lengths, geometry in style sheets).
//   * parseSvgLength  — full `<length>` with units (%/px/pt/pc/mm/cm/in/em/ex).
//   * parseSvgOpacity — `<alpha-value>`: number or percentage, clamped [0, 1].
//   * parseSvgAngle   — bare degrees or a number with deg/rad/grad/turn.
// All tiers require one complete, finite SVG number after removing any unit.
// Paths, transforms and points use the same SvgNumberScanner directly to split
// packed numbers. Each grammar decides what follows a number and how to recover.
// Core's CSS colors have their own component reader.

/** The number grammar shared by attributes and packed coordinate lists. */
internal open class SvgNumberScanner(
    s: String,
) : CharCursor(s = s) {
    /** True where a number may end: before a separator, before the next packed number, or at the end. */
    internal val atNumberBoundary: Boolean
        get() = atEnd || atWsp || s[i] == ',' || s[i] == '+' || s[i] == '-' || s[i] == '.'

    /** Consume `wsp* [","] wsp*` — at most one comma — and report whether there was one. */
    internal fun skipCommaWsp(): Boolean {
        skipWsp()
        val comma = consume(c = ',')
        if (comma) {
            skipWsp()
        }
        return comma
    }

    /** Skip a run of SVG whitespace and commas. */
    internal fun skipListSeparators() {
        while (atWsp || peek() == ',') {
            i++
        }
    }

    /**
     * Read one SVG number by grammar — `sign? (digits frac? | frac)
     * exponent?` — NOT by charset run, so packed forms split correctly:
     * a second `.` or a sign starts the next number (`1.5.5`, `10-20`).
     * Returns `null` when there is no number here or it is not finite.
     */
    internal fun readNumber(): Float? {
        val start = i
        skipSign()
        var digits = skipDigits()
        if (consume(c = '.')) {
            digits += skipDigits()
        }
        if (digits == 0) {
            i = start
            return null
        }
        skipExponent()
        return finiteOrNull(value = s.substring(startIndex = start, endIndex = i).toFloatOrNull())
    }

    private fun skipSign() {
        if (!atEnd && (s[i] == '+' || s[i] == '-')) {
            i++
        }
    }

    /** Skip a run of digits and return its length. */
    private fun skipDigits(): Int {
        val start = i
        while (!atEnd && s[i] in '0'..'9') {
            i++
        }
        return i - start
    }

    /** A bare `e` with no digits is not an exponent: leave it for the caller to refuse. */
    private fun skipExponent() {
        val start = i
        if (!consume(c = 'e') && !consume(c = 'E')) {
            return
        }
        skipSign()
        if (skipDigits() == 0) {
            i = start
        }
    }
}

// A Float on JS keeps double precision, so `1e39` is finite and `1e-60` is not 0
// there. Judge the 32-bit value instead; other numbers keep the digits as written.
internal fun finiteOrNull(value: Float?): Float? {
    if (value == null) {
        return null
    }
    val single = Float.fromBits(bits = value.toRawBits())
    return when {
        !single.isFinite() -> null
        single == 0f -> single
        else -> value
    }
}

private fun parseNumberToken(token: String): Float? {
    val scanner = SvgNumberScanner(s = token)
    val value = scanner.readNumber()
    return if (scanner.atEnd) {
        value
    } else {
        null
    }
}

/**
 * Parse a bare `<number>` attribute value — no unit suffixes at all.
 *
 * Used for the unitless numeric attributes (filter-primitive scalars such as
 * `stdDeviation`, `surfaceScale`, `k1..k4`, light-source coordinates). For
 * lengths use [parseLengthInUserUnits] or [parseSvgLength]. See the tier map
 * above.
 */
internal fun parseSvgFloat(raw: String): Float? = parseNumberToken(token = raw.trim())

private const val LIST_SEPARATOR_PATTERN = "[\\s,]+"

/**
 * Shared `<list-of-Ts>` separator run: commas and/or whitespace.
 *
 * Splits lists with explicit separators (viewBox, dash-array, clip).
 */
internal val LIST_SEPARATORS: Regex = Regex(pattern = LIST_SEPARATOR_PATTERN)
private const val WHITESPACE_PATTERN = "\\s+"
internal val WHITESPACE_RUN: Regex = Regex(pattern = WHITESPACE_PATTERN)

internal const val PERCENT_SCALE: Float = 100f
internal const val PERCENT_SUFFIX: String = "%"
internal const val DEGREES_PER_HALF_TURN: Float = 180f
private const val DEGREES_PER_TURN: Float = 360f
private const val DEGREES_PER_GRAD: Float = 0.9f
private const val DOUBLE_DEGREES_PER_HALF_TURN = 180.0
private const val ANGLE_UNIT_DEG: String = "deg"
private const val ANGLE_UNIT_RAD: String = "rad"
private const val ANGLE_UNIT_GRAD: String = "grad"
private const val ANGLE_UNIT_TURN: String = "turn"
internal const val PX_SUFFIX: String = "px"

/**
 * Parse a length in user units: a bare number, `px`, a physical unit at 96
 * per inch, `em`/`ex` of the element's font size, or a percentage of the
 * element's viewport on the [axis].
 *
 * A percentage without a viewport and anything unreadable → `null`; the caller
 * warns and leaves the attribute unset. See the tier map above.
 */
internal fun parseLengthInUserUnits(
    raw: String,
    sizes: FontSizes = FontSizes(),
    axis: ViewportAxis = ViewportAxis.DIAGONAL,
): Float? {
    val length = parseSvgLength(raw = raw) ?: return null
    return if (length.unit == LengthUnit.PERCENT) {
        sizes.viewport?.let { finiteOrNull(value = length.value / PERCENT_SCALE * it.along(axis = axis)) }
    } else {
        length.toUserUnits { sizes.own }
    }
}

/**
 * Parse an opacity-valued attribute (`fill-opacity`, `stroke-opacity`,
 * `opacity`) to a number clamped into `[0, 1]`.
 *
 * Accepts a plain number (`"0.5"`, `"1"`, `"2"`→clamped to `1`) **and** a
 * percentage (`"50%"`→`0.5`), per the CSS opacity grammar. `px` is **not**
 * accepted (opacity is unitless). Unparseable input (other units,
 * non-numeric) returns `null`; the caller warns and leaves the attribute
 * unset.
 *
 * @return the clamped opacity in `[0, 1]`, or `null` if unparseable.
 */
internal fun parseSvgOpacity(raw: String): Float? {
    val trimmed = raw.trim()
    val value: Float =
        if (trimmed.endsWith(suffix = PERCENT_SUFFIX)) {
            val num = parseSvgFloat(raw = trimmed.dropLast(n = 1)) ?: return null
            num / PERCENT_SCALE
        } else {
            parseNumberToken(token = trimmed) ?: return null
        }
    return value.coerceIn(minimumValue = 0f, maximumValue = 1f)
}

/**
 * Parse an SVG `<angle>` value into a magnitude in DEGREES.
 *
 * Accepts the four CSS angle units (case-insensitive suffix):
 * - bare number or `deg` suffix → value as-is (already in degrees)
 * - `rad` → value × 180/π
 * - `grad` → value × 0.9 (400 grad = 360°)
 * - `turn` → value × 360
 *
 * Returns `null` when the numeric part is missing or non-numeric, or the unit
 * suffix is not one of the above. Sign is preserved.
 */
internal fun parseSvgAngle(raw: String): Float? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    val number = trimmed.trimEnd { it.isLetter() }
    val value = parseSvgFloat(raw = number) ?: return null
    return angleInDegrees(value = value, unit = trimmed.removePrefix(prefix = number))
}

/**
 * Convert [value] from [unit] (in any letter case, degrees when empty) to
 * degrees. `null` when the unit is unknown or the result too large to hold.
 */
internal fun angleInDegrees(
    value: Float,
    unit: String,
): Float? =
    when (unit.lowercase()) {
        "", ANGLE_UNIT_DEG -> value
        ANGLE_UNIT_RAD -> finiteOrNull(value = (value * DOUBLE_DEGREES_PER_HALF_TURN / kotlin.math.PI).toFloat())
        ANGLE_UNIT_GRAD -> value * DEGREES_PER_GRAD
        ANGLE_UNIT_TURN -> finiteOrNull(value = value * DEGREES_PER_TURN)
        else -> null
    }

/** The unit suffixes of an SVG `<length>`, in lower case. */
private val LENGTH_UNITS: Map<String, LengthUnit> =
    mapOf(
        "" to LengthUnit.USER,
        PERCENT_SUFFIX to LengthUnit.PERCENT,
        "px" to LengthUnit.PX,
        "pt" to LengthUnit.PT,
        "pc" to LengthUnit.PC,
        "mm" to LengthUnit.MM,
        "cm" to LengthUnit.CM,
        "in" to LengthUnit.IN,
        "em" to LengthUnit.EM,
        "ex" to LengthUnit.EX,
    )

/** Sizes for a length read where the font and the viewport of its element aren't known. */
private val DEFAULT_LENGTH_CONTEXT =
    LengthContext(viewportRefLength = DEFAULT_FONT_SIZE, fontSize = DEFAULT_FONT_SIZE)

/**
 * Parse an SVG `<length>` value: a number and, directly after it, an
 * optional unit (`%`, `px`, `pt`, `pc`, `mm`, `cm`, `in`, `em`, `ex`) in
 * lower or upper case. A bare number is a user-space coordinate. Returns
 * `null` on anything else, a space before the unit included, as browsers do,
 * and on a length too large to hold in user units (`1e38in`), taking the
 * default font size for `em`/`ex` and leaving a percentage to its caller.
 *
 * Use the narrower [parseLengthInUserUnits] / [parseSvgFloat] when the grammar
 * excludes units — see the tier map above.
 */
internal fun parseSvgLength(raw: String): Length? {
    val trimmed = raw.trim()
    val unitStart = trimmed.indexOfLast { it.isDigit() || it == '.' } + 1
    val unit = LENGTH_UNITS[trimmed.substring(startIndex = unitStart).lowercase()] ?: return null
    val number = parseNumberToken(token = trimmed.substring(startIndex = 0, endIndex = unitStart)) ?: return null
    val length = Length(value = number, unit = unit)
    return if (finiteOrNull(value = length.resolve(ctx = DEFAULT_LENGTH_CONTEXT)) == null) {
        null
    } else {
        length
    }
}

/**
 * First number of a whitespace/comma-separated list, for the filter
 * attributes that take one or two numbers and are read as one.
 */
internal fun parseSvgFirstNumber(raw: String): Float? =
    raw
        .trim()
        .split(' ', ',', '\t', '\n', '\r')
        .firstOrNull { it.isNotEmpty() }
        ?.let(block = ::parseSvgFloat)

/**
 * Full whitespace/comma-separated number list. Parsing stops
 * at the first unparseable token (best-effort prefix, mirroring SVG's
 * error-recovery for list attributes); an empty/blank attribute yields an
 * empty list. The first entry always agrees with [parseSvgFirstNumber].
 */
internal fun parseSvgNumberList(raw: String): List<Float> {
    val out = mutableListOf<Float>()
    for (token in raw.trim().split(' ', ',', '\t', '\n', '\r')) {
        if (token.isEmpty()) {
            continue
        }
        out += parseSvgFloat(raw = token) ?: break
    }
    return out
}
