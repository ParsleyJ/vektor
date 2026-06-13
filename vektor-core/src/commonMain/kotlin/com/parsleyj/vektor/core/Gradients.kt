package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Coordinate-system choice for gradient geometry (`gradientUnits`).
 */
enum class GradientUnits {
    /** Coordinates are user-space values at reference time. */
    USER_SPACE_ON_USE,

    /** Coordinates are fractions of the PAINTED element's geometry bounding box. Default. */
    OBJECT_BOUNDING_BOX,
}

/** What a gradient paints beyond its defined vector (`spreadMethod`). */
enum class SpreadMethod {
    /** Clamp to the terminal stop colors. Default. */
    PAD,

    /** Mirror the stop sequence on each repetition. */
    REFLECT,

    /** Restart the stop sequence on each repetition. */
    REPEAT,
}

/**
 * One `<stop>` of a gradient. [offset] is already normalized by the
 * parser/DSL contract: clamped to `0..1` and non-decreasing within the
 * stop list. [stopColor] may be [Color.CurrentColor]; resolution maps
 * it to the referencing element's cascaded `color`.
 */
data class SvgStop(
    val offset: Float,
    val stopColor: Color = Color.Resolved(0f, 0f, 0f, 1f),
    val stopOpacity: Float = 1f,
)

/**
 * The `<linearGradient>` paint server: a definitional leaf node
 * referenced via `fill="url(#id)"` / `stroke="url(#id)"` and lowered
 * by [resolvePaintServer] at projection time. Never rendered directly.
 *
 * Every attribute is NULLABLE so `href` template inheritance can
 * distinguish authored values from defaults — unset attributes borrow
 * from the [href] chain first; the spec defaults (`x1=0% y1=0% x2=100%
 * y2=0%`, objectBoundingBox, pad) apply only at resolution.
 *
 * [color] is the only style-ish surface a paint server carries: it
 * feeds `stop-color="currentColor"` resolution, which the cascade
 * performs at the DEFINITION site (this element's `color`, else the
 * color inherited from its ancestors).
 *
 * The primary constructor is `internal`; mint via
 * [Build.linearGradient] or the `linearGradient(id) { stop(...) }`
 * DSL block.
 */
@ConsistentCopyVisibility
data class SvgLinearGradient internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val x1: Length? = null,
    val y1: Length? = null,
    val x2: Length? = null,
    val y2: Length? = null,
    val gradientUnits: GradientUnits? = null,
    val gradientTransform: Affine? = null,
    val spreadMethod: SpreadMethod? = null,
    val href: String? = null,
    val stops: ImmutableList<SvgStop> = persistentListOf(),
    val color: Color? = null,
    override val transform: Affine = Affine.identity(),
) : SvgNode

/**
 * The `<radialGradient>` paint server — see [SvgLinearGradient] for
 * the nullable-attribute / `href` inheritance contract. Defaults at
 * resolution: `cx=cy=r=50%`, focal point at the center, [fr] (the
 * SVG2 focal radius) `0%`.
 *
 * The primary constructor is `internal`; mint via
 * [Build.radialGradient] or the `radialGradient(id) { stop(...) }`
 * DSL block.
 */
@ConsistentCopyVisibility
data class SvgRadialGradient internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val cx: Length? = null,
    val cy: Length? = null,
    val r: Length? = null,
    val fx: Length? = null,
    val fy: Length? = null,
    val fr: Length? = null,
    val gradientUnits: GradientUnits? = null,
    val gradientTransform: Affine? = null,
    val spreadMethod: SpreadMethod? = null,
    val href: String? = null,
    val stops: ImmutableList<SvgStop> = persistentListOf(),
    val color: Color? = null,
    override val transform: Affine = Affine.identity(),
) : SvgNode
