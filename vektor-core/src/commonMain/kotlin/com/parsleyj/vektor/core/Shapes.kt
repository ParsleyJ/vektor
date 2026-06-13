package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList

/**
 * A `<rect>` shape at ([x], [y]) with size [width]×[height] and
 * optional corner radii.
 *
 * [rx]/[ry] follow the SVG `auto` semantics: `null` means "use the
 * other radius", both `null` means sharp corners. Resolution and the
 * clamp to half-width/half-height happen at projection time, so the
 * model preserves exactly what the document said.
 *
 * The primary constructor is `internal`; mint via `Build.rect(...)`.
 */
@ConsistentCopyVisibility
data class SvgRect internal constructor(
    override val nodeId: NodeId,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val rx: Float? = null,
    val ry: Float? = null,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** Left edge (`x`). */
        val X: Attribute<SvgRect, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Top edge (`y`). */
        val Y: Attribute<SvgRect, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )

        /** Width (`width`). */
        val Width: Attribute<SvgRect, Float> =
            attribute(
                get = { it.width },
                set = { node, value -> node.copy(width = value) },
            )

        /** Height (`height`). */
        val Height: Attribute<SvgRect, Float> =
            attribute(
                get = { it.height },
                set = { node, value -> node.copy(height = value) },
            )

        /** Corner X radius (`rx`); `null` = auto (mirror [Ry]). */
        val Rx: Attribute<SvgRect, Float?> =
            attribute(
                get = { it.rx },
                set = { node, value -> node.copy(rx = value) },
            )

        /** Corner Y radius (`ry`); `null` = auto (mirror [Rx]). */
        val Ry: Attribute<SvgRect, Float?> =
            attribute(
                get = { it.ry },
                set = { node, value -> node.copy(ry = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgRect, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgRect, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgRect, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * An `<ellipse>` shape with center ([cx], [cy]) and radii ([rx], [ry]).
 *
 * The primary constructor is `internal`; mint via `Build.ellipse(...)`.
 */
@ConsistentCopyVisibility
data class SvgEllipse internal constructor(
    override val nodeId: NodeId,
    val cx: Float,
    val cy: Float,
    val rx: Float,
    val ry: Float,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** Center X (`cx`). */
        val Cx: Attribute<SvgEllipse, Float> =
            attribute(
                get = { it.cx },
                set = { node, value -> node.copy(cx = value) },
            )

        /** Center Y (`cy`). */
        val Cy: Attribute<SvgEllipse, Float> =
            attribute(
                get = { it.cy },
                set = { node, value -> node.copy(cy = value) },
            )

        /** X radius (`rx`). */
        val Rx: Attribute<SvgEllipse, Float> =
            attribute(
                get = { it.rx },
                set = { node, value -> node.copy(rx = value) },
            )

        /** Y radius (`ry`). */
        val Ry: Attribute<SvgEllipse, Float> =
            attribute(
                get = { it.ry },
                set = { node, value -> node.copy(ry = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgEllipse, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgEllipse, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgEllipse, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * A `<line>` segment from ([x1], [y1]) to ([x2], [y2]).
 *
 * Lines have zero area, so fill never paints them — they become
 * visible once stroke support lands (issue 09). They still project
 * to a [PathLike] so stroke can attach without a model change.
 *
 * The primary constructor is `internal`; mint via `Build.line(...)`.
 */
@ConsistentCopyVisibility
data class SvgLine internal constructor(
    override val nodeId: NodeId,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** Start X (`x1`). */
        val X1: Attribute<SvgLine, Float> =
            attribute(
                get = { it.x1 },
                set = { node, value -> node.copy(x1 = value) },
            )

        /** Start Y (`y1`). */
        val Y1: Attribute<SvgLine, Float> =
            attribute(
                get = { it.y1 },
                set = { node, value -> node.copy(y1 = value) },
            )

        /** End X (`x2`). */
        val X2: Attribute<SvgLine, Float> =
            attribute(
                get = { it.x2 },
                set = { node, value -> node.copy(x2 = value) },
            )

        /** End Y (`y2`). */
        val Y2: Attribute<SvgLine, Float> =
            attribute(
                get = { it.y2 },
                set = { node, value -> node.copy(y2 = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgLine, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgLine, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgLine, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * A `<polygon>` — the closed variant of the points-list shapes.
 *
 * The primary constructor is `internal`; mint via `Build.polygon(...)`.
 *
 * @property points the polygon vertices, in order.
 */
@ConsistentCopyVisibility
data class SvgPolygon internal constructor(
    override val nodeId: NodeId,
    val points: ImmutableList<Point>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** Vertex list (`points`). */
        val Points: Attribute<SvgPolygon, ImmutableList<Point>> =
            attribute(
                get = { it.points },
                set = { node, value -> node.copy(points = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgPolygon, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgPolygon, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgPolygon, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * A `<polyline>` — the open variant of the points-list shapes. Fill
 * paints the implicitly-closed region (per spec); the outline stays
 * open for stroking (issue 09).
 *
 * The primary constructor is `internal`; mint via `Build.polyline(...)`.
 *
 * @property points the polyline vertices, in order.
 */
@ConsistentCopyVisibility
data class SvgPolyline internal constructor(
    override val nodeId: NodeId,
    val points: ImmutableList<Point>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** Vertex list (`points`). */
        val Points: Attribute<SvgPolyline, ImmutableList<Point>> =
            attribute(
                get = { it.points },
                set = { node, value -> node.copy(points = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgPolyline, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgPolyline, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgPolyline, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * A `<path>` shape: arbitrary geometry expressed as the absolute
 * [PathCommand] list in [d].
 *
 * [d] is already normalized by the parser or the `path { ... }` DSL —
 * every command is absolute, `H`/`V`/`S`/`T` are lowered, and
 * [PathCommand.ArcTo] carries radians. Projection passes [d] through
 * to the renderable by REFERENCE (the renderer's translation cache
 * keys on it), so mutation should swap whole [PathData] values via
 * [D] rather than rebuild equal copies.
 *
 * The primary constructor is `internal`; mint via `Build.path(...)`
 * or the `path { moveTo(...) }` DSL block.
 */
@ConsistentCopyVisibility
data class SvgPath internal constructor(
    override val nodeId: NodeId,
    val d: PathData,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this shape's fields, used by the mutation API. */
    companion object {
        /** The path geometry (`d`). */
        val D: Attribute<SvgPath, PathData> =
            attribute(
                get = { it.d },
                set = { node, value -> node.copy(d = value) },
            )

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgPath, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgPath, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgPath, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}
