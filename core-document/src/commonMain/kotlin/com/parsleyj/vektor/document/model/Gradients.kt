package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * Coordinate-system choice for gradient geometry (`gradientUnits`).
 */
public enum class GradientUnits {
    /** Coordinates are user-space values at reference time. */
    USER_SPACE_ON_USE,

    /** Coordinates are fractions of the PAINTED element's geometry bounding box. Default. */
    OBJECT_BOUNDING_BOX,
}

/** What a gradient paints beyond its defined vector (`spreadMethod`). */
public enum class SpreadMethod {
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
 * it to the `color` in force where the gradient is defined.
 *
 * @property offset position along the gradient vector, normalized to `0..1`
 *   and non-decreasing within the stop list.
 * @property stopColor the stop color; may be [Color.CurrentColor], resolved
 *   against the `color` in force where the gradient is defined.
 * @property stopOpacity per-stop alpha multiplier in `0..1` (default `1`).
 */
public data class SvgStop(
    val offset: Float,
    val stopColor: Color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
    val stopOpacity: Float = 1f,
)

/**
 * The sealed marker shared by the two gradient paint servers
 * ([SvgLinearGradient] and [SvgRadialGradient]).
 *
 * It exposes the inheritance-bearing fields common to both gradient
 * types — every attribute that the `href` template chain can borrow —
 * so a pass that merges them (the paint owner's `href` chain merge) reads
 * them through a single [SvgGradient]-typed code path instead of
 * duplicating identical reads per concrete leaf. Geometry stays
 * per-type: the linear vector (`x1/y1/x2/y2`) and the radial circles
 * (`cx/cy/r/fx/fy/fr`) are NOT on this interface, so a pass that needs
 * geometry still narrows to the concrete type. [id] (and
 * [nodeId]/[transform]) are inherited from [SvgNode]; [id] is already
 * nullable there.
 *
 * Mirrors the [SvgGraphic]/[SvgContainer] marker pattern in
 * `SvgNode.kt`: an exhaustive `when` over the closed set of gradient
 * leaves still breaks at compile time when a new gradient type is
 * introduced.
 *
 * @property gradientUnits coordinate system for the geometry (default objectBoundingBox).
 * @property gradientTransform extra affine applied to gradient space.
 * @property spreadMethod how the gradient paints beyond its vector (default pad).
 * @property href id of another gradient to inherit unset attributes/stops from.
 * @property stops the color stops; empty means "inherit via [href]".
 * @property color the element's `color`, feeding `stop-color="currentColor"`.
 * @property colorInterpolation the element's `color-interpolation`; unset takes it from the elements around
 *   the gradient, not from [href].
 */
public sealed interface SvgGradient : SvgNode {
    public val gradientUnits: GradientUnits?
    public val gradientTransform: Affine?
    public val spreadMethod: SpreadMethod?
    public val href: String?
    public val stops: ImmutableList<SvgStop>
    public val color: Color?
    public val colorInterpolation: ColorInterpolation?
}

/**
 * The `<linearGradient>` paint server: a definitional leaf node
 * referenced via `fill="url(#id)"` / `stroke="url(#id)"` and lowered
 * by [com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint]
 * at projection time. Never rendered directly.
 * Implements [SvgGradient], carrying the seven inheritance-bearing
 * fields shared with [SvgRadialGradient].
 *
 * Every attribute is NULLABLE so `href` template inheritance can
 * distinguish authored values from defaults — unset attributes borrow
 * from the [href] chain first; the spec defaults (`x1=0% y1=0% x2=100%
 * y2=0%`, objectBoundingBox, pad) apply only at resolution.
 *
 * [color] and [colorInterpolation] are the only style-ish surface a paint
 * server carries. [color] feeds `stop-color="currentColor"` resolution, which
 * the cascade performs at the DEFINITION site (this element's `color`, else the
 * color inherited from its ancestors); [colorInterpolation] is inherited there too.
 *
 * The primary constructor is `internal`; mint via
 * [Build.linearGradient] or the `linearGradient(id) { stop(...) }`
 * DSL block.
 *
 * @property x1 gradient-vector start x (unset borrows from [href], else `0%`).
 * @property y1 gradient-vector start y (unset borrows from [href], else `0%`).
 * @property x2 gradient-vector end x (unset borrows from [href], else `100%`).
 * @property y2 gradient-vector end y (unset borrows from [href], else `0%`).
 * @property gradientUnits coordinate system for the vector (default objectBoundingBox).
 * @property gradientTransform extra affine applied to gradient space.
 * @property spreadMethod how the gradient paints beyond its vector (default pad).
 * @property href id of another gradient to inherit unset attributes/stops from.
 * @property stops the color stops; empty means "inherit via [href]".
 * @property color the element's `color`, feeding `stop-color="currentColor"`.
 * @property colorInterpolation the element's `color-interpolation`; unset takes it from the elements around
 *   the gradient, not from [href].
 */
@ConsistentCopyVisibility
public data class SvgLinearGradient internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val x1: Length? = null,
    val y1: Length? = null,
    val x2: Length? = null,
    val y2: Length? = null,
    override val gradientUnits: GradientUnits? = null,
    override val gradientTransform: Affine? = null,
    override val spreadMethod: SpreadMethod? = null,
    override val href: String? = null,
    override val stops: ImmutableList<SvgStop> = persistentListOf(),
    override val color: Color? = null,
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val colorInterpolation: ColorInterpolation? = null,
) : SvgGradient

/**
 * The `<radialGradient>` paint server — see [SvgLinearGradient] for
 * the nullable-attribute / `href` inheritance contract. Implements
 * [SvgGradient], carrying the seven inheritance-bearing fields shared
 * with [SvgLinearGradient]. Defaults at resolution: `cx=cy=r=50%`,
 * focal point at the center, [fr] (the SVG2 focal radius) `0%`.
 *
 * The primary constructor is `internal`; mint via
 * [Build.radialGradient] or the `radialGradient(id) { stop(...) }`
 * DSL block.
 *
 * @property cx outer-circle center x (unset borrows from [href], else `50%`).
 * @property cy outer-circle center y (unset borrows from [href], else `50%`).
 * @property r outer-circle radius (unset borrows from [href], else `50%`).
 * @property fx focal-point x (unset defaults to [cx]).
 * @property fy focal-point y (unset defaults to [cy]).
 * @property fr SVG2 focal radius (unset defaults to `0%`).
 * @property gradientUnits coordinate system for the geometry (default objectBoundingBox).
 * @property gradientTransform extra affine applied to gradient space.
 * @property spreadMethod how the gradient paints beyond its radius (default pad).
 * @property href id of another gradient to inherit unset attributes/stops from.
 * @property stops the color stops; empty means "inherit via [href]".
 * @property color the element's `color`, feeding `stop-color="currentColor"`.
 * @property colorInterpolation the element's `color-interpolation`; unset takes it from the elements around
 *   the gradient, not from [href].
 */
@ConsistentCopyVisibility
public data class SvgRadialGradient internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val cx: Length? = null,
    val cy: Length? = null,
    val r: Length? = null,
    val fx: Length? = null,
    val fy: Length? = null,
    val fr: Length? = null,
    override val gradientUnits: GradientUnits? = null,
    override val gradientTransform: Affine? = null,
    override val spreadMethod: SpreadMethod? = null,
    override val href: String? = null,
    override val stops: ImmutableList<SvgStop> = persistentListOf(),
    override val color: Color? = null,
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val colorInterpolation: ColorInterpolation? = null,
) : SvgGradient
