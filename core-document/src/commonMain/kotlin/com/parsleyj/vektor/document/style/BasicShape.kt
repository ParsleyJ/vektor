package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.path.PathData
import kotlinx.collections.immutable.ImmutableList

/**
 * A CSS Shapes `<basic-shape>` used as a `clip-path` region
 * (`circle()`, `ellipse()`, `inset()`, `polygon()`, `path()`).
 *
 * Geometry is carried in authored, unresolved form: lengths retain their
 * units and resolve against the [GeometryBox] reference box at render
 * time. The closed sum enables exhaustive dispatch across all five shape
 * kinds.
 */
public sealed interface BasicShape {
    /**
     * `circle(<radius> at <cx> <cy>)`. [radius] is a [ShapeRadius]
     * (fixed length or a `closest-side` / `farthest-side` keyword);
     * [cx]/[cy] are the centre position.
     */
    public data class Circle(
        val radius: ShapeRadius,
        val cx: Length,
        val cy: Length,
    ) : BasicShape

    /**
     * `ellipse(<rx> <ry> at <cx> <cy>)`. [rx]/[ry] are per-axis
     * [ShapeRadius]; [cx]/[cy] are the centre position.
     */
    public data class Ellipse(
        val rx: ShapeRadius,
        val ry: ShapeRadius,
        val cx: Length,
        val cy: Length,
    ) : BasicShape

    /**
     * `inset(<top> <right> <bottom> <left> round <radii>)`: an
     * axis-aligned rectangle inset from the reference box edges with
     * optional corner radii.
     */
    public data class Inset(
        /** Inset offset from the top edge of the reference box. */
        val top: Length,
        /** Inset offset from the right edge of the reference box. */
        val right: Length,
        /** Inset offset from the bottom edge of the reference box. */
        val bottom: Length,
        /** Inset offset from the left edge of the reference box. */
        val left: Length,
        /** Corner radii in clockwise order. */
        val radii: InsetRadii,
    ) : BasicShape

    /**
     * `polygon(<fill-rule>? <x> <y>, …)`: a closed polygon over the
     * listed vertices, filled by [rule].
     */
    public data class Polygon(
        val rule: FillRule,
        /** Polygon vertices as (x, y) [Length] pairs in authored order. */
        val points: ImmutableList<Pair<Length, Length>>,
    ) : BasicShape

    /**
     * `path(<fill-rule>? "<path-data>")`: an arbitrary path region
     * filled by [rule].
     */
    public data class Path(
        val rule: FillRule,
        /** The authored path data defining the clip region. */
        val data: PathData,
    ) : BasicShape
}

/** Horizontal and vertical radii of one inset corner. */
public data class InsetCorner(
    /** Radius along the horizontal axis. */
    val horizontal: Length,
    /** Radius along the vertical axis. */
    val vertical: Length,
)

private val ZERO_INSET_CORNER =
    InsetCorner(
        horizontal = Length(value = 0f, unit = LengthUnit.USER),
        vertical = Length(value = 0f, unit = LengthUnit.USER),
    )

/** Inset corner radii, starting at the top left and proceeding clockwise. */
public data class InsetRadii(
    /** Top-left corner. */
    val topLeft: InsetCorner,
    /** Top-right corner. */
    val topRight: InsetCorner,
    /** Bottom-right corner. */
    val bottomRight: InsetCorner,
    /** Bottom-left corner. */
    val bottomLeft: InsetCorner,
) {
    /** Common inset radius values. */
    public companion object {
        /** Four sharp corners. */
        public val SHARP: InsetRadii =
            InsetRadii(
                topLeft = ZERO_INSET_CORNER,
                topRight = ZERO_INSET_CORNER,
                bottomRight = ZERO_INSET_CORNER,
                bottomLeft = ZERO_INSET_CORNER,
            )
    }
}

/**
 * The radius argument of a `circle()` / `ellipse()` basic shape:
 * either a fixed [Length] or one of the two CSS sizing keywords that
 * resolve against the reference box at projection time.
 */
public sealed interface ShapeRadius {
    /** A fixed authored radius (resolves its [length]'s unit at projection). */
    public data class Fixed(
        val length: Length,
    ) : ShapeRadius

    /** `closest-side`: the distance to the nearest reference-box edge. */
    public data object ClosestSide : ShapeRadius

    /** `farthest-side`: the distance to the farthest reference-box edge. */
    public data object FarthestSide : ShapeRadius
}

/**
 * The CSS reference box a `<basic-shape>` is positioned and sized
 * against (`clip-path: <basic-shape> <geometry-box>`).
 *
 * Lengths and percentages within the shape resolve against the coordinate
 * system of this box. For SVG elements each value collapses onto the
 * element's geometry or viewport box at render time.
 */
public enum class GeometryBox {
    /** `border-box` — the box when none is given; in SVG the same as [StrokeBox]. */
    BorderBox,

    /** `fill-box` — the element's object bounding box, without its stroke. */
    FillBox,

    /** `stroke-box` — the element's stroke bounding box. */
    StrokeBox,

    /** `view-box` — the nearest SVG viewport's coordinate box. */
    ViewBox,
}
