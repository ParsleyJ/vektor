package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.internal.domain.PERCENT_SCALE

private const val POINTS_PER_INCH: Float = 72f
private const val PICAS_PER_INCH: Float = 6f
private const val MM_PER_INCH: Float = 25.4f
private const val CM_PER_INCH: Float = 2.54f
private const val CSS_REFERENCE_DPI: Float = 96f

/**
 * The unit a [Length] is expressed in.
 *
 * Resolution to a concrete pixel count is performed by [Length.resolve]
 * against a [LengthContext] that supplies the inputs the unit needs
 * (DPI for physical units, font size for `em`/`ex`, viewport length
 * for `%`).
 */
public enum class LengthUnit {
    /** Unitless user-space coordinate. Passes through resolution unchanged. */
    USER,

    /** CSS pixel. Passes through resolution unchanged. */
    PX,

    /** Typographic point — `1/72 in`. Scales with `LengthContext.dpi`. */
    PT,

    /** Pica — `12pt`. Scales with `LengthContext.dpi`. */
    PC,

    /** Millimetre. Scales with `LengthContext.dpi`. */
    MM,

    /** Centimetre. Scales with `LengthContext.dpi`. */
    CM,

    /** Inch. Scales with `LengthContext.dpi`. */
    IN,

    /** One font-size of the current element. Scales with `LengthContext.fontSize`. */
    EM,

    /** Approximate x-height — modelled as `0.5 × fontSize` per the SVG default. */
    EX,

    /**
     * Percentage of the relevant viewport reference length. The caller is
     * responsible for picking the right viewport axis when building the
     * [LengthContext], since `%` resolution is attribute-dependent.
     */
    PERCENT,
}

/**
 * A numeric SVG length tagged with the unit it was authored in.
 *
 * Carries its unit through the model so resolution can be deferred
 * until a [LengthContext] is available — different consumers (parser,
 * renderer, layout) resolve the same `Length` against different contexts.
 *
 * @property value the numeric magnitude as authored.
 * @property unit the unit [value] is expressed in.
 */
public data class Length(
    val value: Float,
    val unit: LengthUnit,
)

/**
 * The contextual inputs that resolution-dependent [LengthUnit]s need.
 *
 * @property viewportRefLength The viewport length that `%` resolves
 *   against. The caller selects the right axis (width / height /
 *   diagonal) based on the attribute being resolved.
 * @property fontSize The current element's font size in user units,
 *   used by [LengthUnit.EM] and [LengthUnit.EX].
 * @property dpi Dots-per-inch used for physical units. Defaults to the
 *   CSS reference DPI of 96.
 */
public data class LengthContext(
    val viewportRefLength: Float,
    val fontSize: Float,
    val dpi: Float = CSS_REFERENCE_DPI,
)

/**
 * Convert this [Length] to a concrete user-space pixel count using [ctx].
 *
 * `USER` and `PX` pass through; physical units (`PT`, `PC`, `MM`, `CM`,
 * `IN`) use [LengthContext.dpi]; `EM`/`EX` use [LengthContext.fontSize];
 * `PERCENT` uses [LengthContext.viewportRefLength].
 */
public fun Length.resolve(ctx: LengthContext): Float =
    when (unit) {
        LengthUnit.USER, LengthUnit.PX -> value
        LengthUnit.PT -> value * (ctx.dpi / POINTS_PER_INCH)
        LengthUnit.PC -> value * (ctx.dpi / PICAS_PER_INCH)
        LengthUnit.MM -> value * (ctx.dpi / MM_PER_INCH)
        LengthUnit.CM -> value * (ctx.dpi / CM_PER_INCH)
        LengthUnit.IN -> value * ctx.dpi
        LengthUnit.EM -> value * ctx.fontSize
        LengthUnit.EX -> value * ctx.fontSize * 0.5f
        LengthUnit.PERCENT -> value / PERCENT_SCALE * ctx.viewportRefLength
    }
