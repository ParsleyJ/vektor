package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.CharCursor

// Numeric attribute coercers (split from AttributeCoercion.kt): the
// number/length/angle tier map and its parsers.

// ---- number parsing: the tier map ------------------------------------------
// An attribute-level numeric value parses through exactly ONE of these, picked
// by the grammar the attribute accepts — do not add another float parser:
//   * parseSvgFloat   — bare `<number>`, no units (filter-primitive numerics).
//   * parseSvgNumber  — `<number>` with the `px` alias only (geometry
//                       presentation attributes).
//   * parseSvgLength  — full `<length>` with units (%/px/pt/pc/mm/cm/in/em/ex).
//   * parseSvgOpacity — `<alpha-value>`: number or percentage, clamped [0, 1].
//   * parseSvgAngle   — bare degrees or a number with deg/rad/grad/turn.
// All tiers require one complete, finite SVG number after removing any unit.
// Paths, transforms and points use the same SvgNumberScanner directly to split
// packed numbers. Each grammar decides what follows a number and how to recover.
// CSS filter functions and core's CSS colors have separate component readers.

/** The number grammar shared by attributes and packed coordinate lists. */
internal open class SvgNumberScanner(
    s: String,
) : CharCursor(s) {
    /** True where a number may end: before a separator, before the next packed number, or at the end. */
    internal val atNumberBoundary: Boolean
        get() = atEnd || atWsp || s[i] == ',' || s[i] == '+' || s[i] == '-' || s[i] == '.'

    /** Consume `wsp* [","] wsp*` — at most one comma — and report whether there was one. */
    internal fun skipCommaWsp(): Boolean {
        skipWsp()
        val comma = consume(',')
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
        if (consume('.')) {
            digits += skipDigits()
        }
        if (digits == 0) {
            i = start
            return null
        }
        skipExponent()
        return finiteOrNull(s.substring(start, i).toFloatOrNull())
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
        if (!consume('e') && !consume('E')) {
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
private fun finiteOrNull(value: Float?): Float? {
    if (value == null) {
        return null
    }
    val single = Float.fromBits(value.toRawBits())
    return when {
        !single.isFinite() -> null
        single == 0f -> single
        else -> value
    }
}

private fun parseNumberToken(token: String): Float? {
    val scanner = SvgNumberScanner(token)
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
 * the `px`-alias form use [parseSvgNumber]; for full units use
 * [parseSvgLength]. See the tier map above.
 */
internal fun parseSvgFloat(raw: String): Float? = parseNumberToken(raw.trim())

private const val LIST_SEPARATOR_PATTERN = "[\\s,]+"

/**
 * Shared `<list-of-Ts>` separator run: commas and/or whitespace.
 *
 * Splits lists with explicit separators (viewBox, dash-array, clip).
 */
internal val LIST_SEPARATORS: Regex = Regex(LIST_SEPARATOR_PATTERN)
private const val WHITESPACE_PATTERN = "\\s+"
internal val WHITESPACE_RUN: Regex = Regex(WHITESPACE_PATTERN)

internal const val PERCENT_SCALE: Float = 100f
internal const val PERCENT_SUFFIX: String = "%"
internal const val DEGREES_PER_HALF_TURN: Float = 180f
internal const val DEGREES_PER_TURN: Float = 360f
internal const val DEGREES_PER_GRAD: Float = 0.9f
private const val DOUBLE_DEGREES_PER_HALF_TURN = 180.0
internal const val ANGLE_UNIT_DEG: String = "deg"
internal const val ANGLE_UNIT_RAD: String = "rad"
internal const val ANGLE_UNIT_GRAD: String = "grad"
internal const val ANGLE_UNIT_TURN: String = "turn"
private const val PX_SUFFIX = "px"

/**
 * Parse a presentation-attribute number that may carry a `px` suffix.
 *
 * Accepts a plain float (`"3"`, `"-1.5"`, `"0.25"`) or the same with a
 * trailing `px` (`"3px"`) — `px` is treated as a 1:1 user-unit alias.
 * Any other unit (`em`, `%`, `pt`, …) → `null`; the caller warns and
 * leaves the attribute unset.
 *
 * Distinct from [parseSvgFloat] (bare numbers only) and [parseSvgLength]
 * (full unit grammar) — see the tier map above [parseSvgFloat].
 *
 * @return the value in user units, or `null` if unparseable or an
 *   unsupported unit suffix is present.
 */
internal fun parseSvgNumber(raw: String): Float? = parseNumberToken(raw.trim().removeSuffix(PX_SUFFIX))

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
        if (trimmed.endsWith(PERCENT_SUFFIX)) {
            val num = parseSvgFloat(trimmed.dropLast(1)) ?: return null
            num / PERCENT_SCALE
        } else {
            parseNumberToken(trimmed) ?: return null
        }
    return value.coerceIn(0f, 1f)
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
    val (numStr, unit) = splitAngleUnit(trimmed)
    val num = parseSvgFloat(numStr) ?: return null
    return when (unit.lowercase()) {
        "", ANGLE_UNIT_DEG -> num
        ANGLE_UNIT_RAD -> finiteOrNull((num * DOUBLE_DEGREES_PER_HALF_TURN / kotlin.math.PI).toFloat())
        ANGLE_UNIT_GRAD -> num * DEGREES_PER_GRAD
        ANGLE_UNIT_TURN -> finiteOrNull(num * DEGREES_PER_TURN)
        else -> null
    }
}

/**
 * Split a trimmed angle string into its numeric prefix and unit suffix.
 *
 * Scans backwards from the end of [s] consuming ASCII letters to find the
 * unit suffix; the remainder is the numeric part. A string with no trailing
 * letters returns the whole string as the numeric part with an empty unit.
 */
private fun splitAngleUnit(s: String): Pair<String, String> {
    var unitStart = s.length
    while (unitStart > 0 && s[unitStart - 1].isLetter()) {
        unitStart--
    }
    return s.substring(0, unitStart) to s.substring(unitStart)
}

/**
 * SVG `<length>` unit suffixes paired with their [LengthUnit], in
 * match order. Iterated by [parseSvgLength]; the first suffix that the
 * trimmed value ends with wins. A bare number (no suffix) is
 * [LengthUnit.USER].
 *
 * The order is load-bearing: matching is a first-`endsWith`-wins scan,
 * so do not reorder the entries or convert this to a `Map`. A `Map`
 * cannot express suffix matching (lookup is by key equality, not
 * suffix), and reordering changes which suffix wins for any value whose
 * tail matches more than one entry.
 */
private val LENGTH_UNITS: List<Pair<String, LengthUnit>> =
    listOf(
        "%" to LengthUnit.PERCENT,
        "px" to LengthUnit.PX,
        "pt" to LengthUnit.PT,
        "pc" to LengthUnit.PC,
        "mm" to LengthUnit.MM,
        "cm" to LengthUnit.CM,
        "in" to LengthUnit.IN,
        "em" to LengthUnit.EM,
        "ex" to LengthUnit.EX,
    )

private val DEFAULT_LENGTH_CONTEXT = LengthContext(viewportRefLength = DEFAULT_FONT_SIZE, fontSize = DEFAULT_FONT_SIZE)

/**
 * Parse an SVG `<length>` value: a number with an optional unit
 * suffix (`%`, `px`, `pt`, `pc`, `mm`, `cm`, `in`, `em`, `ex`). A bare
 * number is a user-space coordinate. Returns `null` on anything else, and
 * on a length too large to hold in user units (`1e38in`), taking the default
 * font size for `em` and `ex`. A larger font or viewport can still overflow later.
 *
 * The widest tier of the number parsers — see the tier map above
 * [parseSvgFloat]; use the narrower [parseSvgNumber] / [parseSvgFloat]
 * when the attribute's grammar does not admit units.
 */
internal fun parseSvgLength(raw: String): Length? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    for (entry in LENGTH_UNITS) {
        val suffix = entry.first
        val unit = entry.second
        if (trimmed.endsWith(suffix)) {
            val num = parseSvgFloat(trimmed.dropLast(suffix.length)) ?: return null
            val length = Length(num, unit)
            return if (finiteOrNull(length.resolve(DEFAULT_LENGTH_CONTEXT)) == null) {
                null
            } else {
                length
            }
        }
    }
    val num = parseNumberToken(trimmed) ?: return null
    return Length(num, LengthUnit.USER)
}

/**
 * First number of a whitespace/comma-separated list — `<text>`/`<tspan>`
 * x/y/dx/dy accept LISTS (per-glyph positioning); the parser honours the first
 * value only.
 */
internal fun parseSvgFirstNumber(raw: String): Float? =
    raw
        .trim()
        .split(' ', ',', '\t', '\n')
        .firstOrNull { it.isNotEmpty() }
        ?.let(::parseSvgFloat)

/**
 * Full whitespace/comma-separated number list — `<text>`/`<tspan>`
 * `x`/`y`/`dx`/`dy`/`rotate` per-character lists. Parsing stops
 * at the first unparseable token (best-effort prefix, mirroring SVG's
 * error-recovery for list attributes); an empty/blank attribute yields an
 * empty list. The first entry always agrees with [parseSvgFirstNumber].
 */
internal fun parseSvgNumberList(raw: String): List<Float> {
    val out = mutableListOf<Float>()
    for (token in raw.trim().split(' ', ',', '\t', '\n')) {
        if (token.isEmpty()) {
            continue
        }
        out += parseSvgFloat(token) ?: break
    }
    return out
}
