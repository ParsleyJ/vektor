package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList

/**
 * Shape of a stroke's endpoints (`stroke-linecap`).
 */
enum class StrokeLineCap { Butt, Round, Square }

/**
 * Shape of a stroke's corners (`stroke-linejoin`).
 */
enum class StrokeLineJoin { Miter, Round, Bevel }

/**
 * Winding rule used to decide interior-ness when filling (`fill-rule`).
 */
enum class FillRule { NonZero, EvenOdd }

/**
 * The presentation attributes of one SVG element, as written in the
 * source document — *not* the values that take effect when drawing.
 *
 * Every field is nullable: `null` means the attribute was not
 * specified on the element, so its effective value comes from the
 * inheritance cascade (issue 09) or, at the root, from the SVG
 * initial value (e.g. black fill, no stroke). This unset/set
 * distinction is what makes inheritance representable — a default
 * like `fill = black` could not tell "explicitly black" apart from
 * "inherit whatever the parent has".
 *
 * The full v1 field surface is declared here so node classes never
 * change shape again, but the current slice (issue 06) parses and
 * renders only [fill]; the cascade that consumes the rest lands in
 * issue 09.
 */
data class Style(
    /** Fill paint (`fill`). Initial: solid black. */
    val fill: Paint? = null,
    /** Stroke paint (`stroke`). Initial: [Paint.None]. */
    val stroke: Paint? = null,
    /** Stroke width in user units (`stroke-width`). Initial: 1. */
    val strokeWidth: Float? = null,
    /** Stroke endpoint shape (`stroke-linecap`). Initial: [StrokeLineCap.Butt]. */
    val strokeLineCap: StrokeLineCap? = null,
    /** Stroke corner shape (`stroke-linejoin`). Initial: [StrokeLineJoin.Miter]. */
    val strokeLineJoin: StrokeLineJoin? = null,
    /** Miter-length cutoff (`stroke-miterlimit`). Initial: 4. */
    val strokeMiterLimit: Float? = null,
    /** Dash pattern lengths (`stroke-dasharray`). Initial: none (solid). */
    val strokeDashArray: ImmutableList<Float>? = null,
    /** Offset into the dash pattern (`stroke-dashoffset`). Initial: 0. */
    val strokeDashOffset: Float? = null,
    /** Fill alpha multiplier (`fill-opacity`). Initial: 1. */
    val fillOpacity: Float? = null,
    /** Stroke alpha multiplier (`stroke-opacity`). Initial: 1. */
    val strokeOpacity: Float? = null,
    /** Element alpha multiplier (`opacity`). Initial: 1. */
    val opacity: Float? = null,
    /** Fill winding rule (`fill-rule`). Initial: [FillRule.NonZero]. */
    val fillRule: FillRule? = null,
    /** The color `currentColor` resolves to (`color`). Initial: black. */
    val color: Color? = null,
)
