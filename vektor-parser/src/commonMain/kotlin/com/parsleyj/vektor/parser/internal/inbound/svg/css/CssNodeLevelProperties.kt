package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParser
import com.parsleyj.vektor.parser.internal.inbound.svg.applyCssCascade
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.AUTO_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.NONE_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseLengthInUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform

internal const val TRANSFORM_PROPERTY: String = "transform"

private const val RECT_ELEMENT = "rect"
private const val RECT_GEOMETRY = "x y width height rx ry"
private const val CIRCLE_ELEMENT = "circle"
private const val CIRCLE_GEOMETRY = "cx cy r"
private const val ELLIPSE_ELEMENT = "ellipse"
private const val ELLIPSE_GEOMETRY = "cx cy rx ry"
private const val LINE_ELEMENT = "line"
private const val LINE_GEOMETRY = "x1 y1 x2 y2"
private const val IMAGE_ELEMENT = "image"
private const val IMAGE_GEOMETRY = "x y width height"
private const val USE_ELEMENT = "use"
private const val USE_GEOMETRY = "x y"
private const val WIDTH_PROPERTY = "width"
private const val HEIGHT_PROPERTY = "height"
private const val RX_PROPERTY = "rx"
private const val RY_PROPERTY = "ry"
private const val REVERT_LAYER_KEYWORD = "revert-layer"
private const val ZERO_LENGTH = "0"

// Node-level CSS write channel (split from CssStyleSheet.kt): the
// cascade outcome plus the typed geometry updates it coerces once.

// =============================================================================
// Node-level CSS write channel (transform + geometry)
// =============================================================================

/**
 * The outcome of cascading author CSS onto one element: the resolved
 * presentation [style] plus the node-level properties that do NOT live on
 * [Style] — the element's `transform` and its geometry attributes
 * (`x`, `width`, `cx`, …).
 *
 * Returned by [matchAndMerge]; consumed by [applyCssCascade], which writes
 * each field through the typed document lens API (`Attributes.Style`,
 * `Attributes.Transform`, per-shape geometry lenses such as `SvgRect.Width`).
 *
 * @property style the resolved presentation style after the full cascade.
 * @property transform the cascaded `transform`, or `null` when no readable
 *   declaration set one.
 * @property geometry the cascaded geometry declarations, already coerced to
 *   typed [GeometryUpdate]s — [SvgParser] only routes them to the per-shape
 *   lenses. At most one entry per property; empty when no readable declaration
 *   set one.
 */
internal data class CascadeResult(
    val style: Style,
    val transform: Affine? = null,
    val geometry: List<GeometryUpdate> = emptyList(),
)

/** Read a node-level [property], resolving reset keywords to its initial value. */
internal fun readNodeLevelValue(
    property: String,
    raw: String,
    sizes: FontSizes,
): DeclaredValue {
    val value =
        if (clearsProperty(raw = raw) && !raw.trim().equals(other = REVERT_LAYER_KEYWORD, ignoreCase = true)) {
            when (property) {
                TRANSFORM_PROPERTY -> NONE_KEYWORD
                WIDTH_PROPERTY, HEIGHT_PROPERTY, RX_PROPERTY, RY_PROPERTY -> AUTO_KEYWORD
                else -> ZERO_LENGTH
            }
        } else {
            raw
        }
    return if (property == TRANSFORM_PROPERTY) {
        nodeLevelValue(raw = value, parsed = parseCssTransform(raw = value), valueOf = DeclaredValue::Transform)
    } else {
        nodeLevelValue(
            raw = value,
            parsed = coerceGeometryUpdate(property = property, raw = value, sizes = sizes),
            valueOf = DeclaredValue::Geometry,
        )
    }
}

private fun <T> nodeLevelValue(
    raw: String,
    parsed: T?,
    valueOf: (T?) -> DeclaredValue,
): DeclaredValue =
    if (parsed == null && !clearsProperty(raw = raw)) {
        DeclaredValue.Unreadable()
    } else {
        valueOf(parsed)
    }

/** Parse the value of a CSS `transform`: `none`, or the transform list of the attribute, so without units. */
private fun parseCssTransform(raw: String): Affine? =
    if (raw.trim().equals(other = NONE_KEYWORD, ignoreCase = true)) {
        Affine.identity()
    } else {
        parseSvgTransform(raw = raw.lowercase())
    }

/**
 * The CSS property name → [NumericGeometry] table for the geometry properties
 * whose value is a length.
 *
 * Sizes and radii also accept `auto` and go through [coerceLengthOrAuto] instead.
 */
private val NUMERIC_GEOMETRY_UPDATES: Map<String, NumericGeometry> =
    mapOf(
        "x" to NumericGeometry(axis = ViewportAxis.HORIZONTAL, update = GeometryUpdate::X),
        "y" to NumericGeometry(axis = ViewportAxis.VERTICAL, update = GeometryUpdate::Y),
        "cx" to NumericGeometry(axis = ViewportAxis.HORIZONTAL, update = GeometryUpdate::Cx),
        "cy" to NumericGeometry(axis = ViewportAxis.VERTICAL, update = GeometryUpdate::Cy),
        "r" to NumericGeometry(axis = ViewportAxis.DIAGONAL, update = GeometryUpdate::R, read = ::parseSizeInUserUnits),
        "x1" to NumericGeometry(axis = ViewportAxis.HORIZONTAL, update = GeometryUpdate::X1),
        "y1" to NumericGeometry(axis = ViewportAxis.VERTICAL, update = GeometryUpdate::Y1),
        "x2" to NumericGeometry(axis = ViewportAxis.HORIZONTAL, update = GeometryUpdate::X2),
        "y2" to NumericGeometry(axis = ViewportAxis.VERTICAL, update = GeometryUpdate::Y2),
    )

/** A geometry property that is one length: what its percentages measure, the [update] of its value, and how to [read] it. */
private class NumericGeometry(
    val axis: ViewportAxis,
    val update: (Float) -> GeometryUpdate,
    val read: (String, FontSizes, ViewportAxis) -> Float? = ::parseLengthInUserUnits,
)

/** Like [parseLengthInUserUnits], but also `null` for a negative value, which CSS does not allow for a size. */
internal fun parseSizeInUserUnits(
    raw: String,
    sizes: FontSizes = FontSizes(),
    axis: ViewportAxis = ViewportAxis.DIAGONAL,
): Float? =
    parseLengthInUserUnits(raw = raw, sizes = sizes, axis = axis)?.let { size ->
        if (size < 0f) {
            null
        } else {
            size
        }
    }

/** Coerce one geometry declaration into a [GeometryUpdate], or `null` when the value does not parse. */
private fun coerceGeometryUpdate(
    property: String,
    raw: String,
    sizes: FontSizes,
): GeometryUpdate? =
    when (property) {
        WIDTH_PROPERTY ->
            coerceLengthOrAuto(raw = raw, sizes = sizes, axis = ViewportAxis.HORIZONTAL)?.let {
                GeometryUpdate.Width(value = it.value)
            }

        HEIGHT_PROPERTY ->
            coerceLengthOrAuto(raw = raw, sizes = sizes, axis = ViewportAxis.VERTICAL)?.let {
                GeometryUpdate.Height(value = it.value)
            }

        "rx" ->
            coerceLengthOrAuto(raw = raw, sizes = sizes, axis = ViewportAxis.HORIZONTAL)?.let {
                GeometryUpdate.Rx(value = it.value)
            }

        "ry" ->
            coerceLengthOrAuto(raw = raw, sizes = sizes, axis = ViewportAxis.VERTICAL)?.let {
                GeometryUpdate.Ry(value = it.value)
            }

        else -> NUMERIC_GEOMETRY_UPDATES[property]?.let { it.read(raw, sizes, it.axis)?.let(block = it.update) }
    }

/**
 * A coerced size or radius: `auto` arrives as a present box
 * holding `null`, an unparseable value as no box at all — the distinction the
 * plain nullable `Float` cannot carry.
 */
private class CoercedLengthOrAuto(
    val value: Float?,
)

/** Coerce a size or radius, mapping the `auto` keyword to null. */
private fun coerceLengthOrAuto(
    raw: String,
    sizes: FontSizes,
    axis: ViewportAxis,
): CoercedLengthOrAuto? =
    if (raw.trim().equals(other = AUTO_KEYWORD, ignoreCase = true)) {
        CoercedLengthOrAuto(value = null)
    } else {
        parseSizeInUserUnits(raw = raw, sizes = sizes, axis = axis)?.let(block = ::CoercedLengthOrAuto)
    }

/** The geometry properties that a declaration can set, by element name. */
private val GEOMETRY_PROPERTIES_BY_TAG: Map<String, List<String>> =
    mapOf(
        RECT_ELEMENT to RECT_GEOMETRY.split(' '),
        CIRCLE_ELEMENT to CIRCLE_GEOMETRY.split(' '),
        ELLIPSE_ELEMENT to ELLIPSE_GEOMETRY.split(' '),
        LINE_ELEMENT to LINE_GEOMETRY.split(' '),
        IMAGE_ELEMENT to IMAGE_GEOMETRY.split(' '),
        USE_ELEMENT to USE_GEOMETRY.split(' '),
    )

/** Every property that a declaration can set on some element as a node-level attribute: `transform` and the geometry. */
internal val NODE_LEVEL_CSS_PROPERTIES: Set<String> =
    setOf(
        TRANSFORM_PROPERTY,
        "x",
        "y",
        "width",
        "height",
        "rx",
        "ry",
        "cx",
        "cy",
        "r",
        "x1",
        "y1",
        "x2",
        "y2",
    )

/**
 * Whether a declaration of [property] on the element [tag] sets a node-level
 * attribute (its `transform` or a geometry attribute it has) instead of a part
 * of its [Style]. No element (`null`) has such attributes.
 */
internal fun isNodeLevelProperty(
    property: String,
    tag: String?,
): Boolean = tag != null && (property == TRANSFORM_PROPERTY || property in GEOMETRY_PROPERTIES_BY_TAG[tag].orEmpty())
