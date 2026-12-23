package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParser
import com.parsleyj.vektor.parser.internal.inbound.svg.applyCssCascade
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.AUTO_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgNumber

internal const val TRANSFORM_PROPERTY: String = "transform"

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
 * @property transform the cascaded `transform` string, or `null` when no CSS
 *   rule set one. Parsed via `parseSvgTransform` before writing through
 *   `Attributes.Transform`. Malformed values are silently ignored.
 * @property geometry the cascaded geometry declarations, already coerced to
 *   typed [GeometryUpdate]s — the string→value step happens here, once,
 *   so [SvgParser] only routes them to the per-shape lenses. At most one entry
 *   per property; empty when no geometry property was set or none coerced.
 */
internal data class CascadeResult(
    val style: Style,
    val transform: String? = null,
    val geometry: List<GeometryUpdate> = emptyList(),
)

/**
 * One geometry declaration that won the cascade, carrying its coerced value.
 *
 * A `sealed interface` with one subtype per CSS geometry property, so the
 * per-shape write channel in [SvgParser] dispatches with an exhaustive `when`
 * over types instead of re-parsing raw strings against string keys.
 * Coercion happens exactly once, here in the cascade layer, via
 * [parseSvgNumber]; a value that does not coerce never becomes a
 * [GeometryUpdate] at all and is therefore silently dropped — the same
 * observable outcome as the earlier per-shape parse-and-skip.
 *
 * Gotcha: [Rx]/[Ry] carry a nullable value because `rx`/`ry` additionally
 * accept the keyword `auto` (`value == null`), which is meaningful only on
 * `<ellipse>` (SVG2 §10.4: mirror the other axis). Shapes with no `auto`
 * radius ignore that case.
 */
internal sealed interface GeometryUpdate {
    /** `x: <number>`. */
    public data class X(
        val value: Float,
    ) : GeometryUpdate

    /** `y: <number>`. */
    public data class Y(
        val value: Float,
    ) : GeometryUpdate

    /** `width: <number>`. */
    public data class Width(
        val value: Float,
    ) : GeometryUpdate

    /** `height: <number>`. */
    public data class Height(
        val value: Float,
    ) : GeometryUpdate

    /** `rx: <number> | auto` — `null` is the `auto` keyword. */
    public data class Rx(
        val value: Float?,
    ) : GeometryUpdate

    /** `ry: <number> | auto` — `null` is the `auto` keyword. */
    public data class Ry(
        val value: Float?,
    ) : GeometryUpdate

    /** `cx: <number>`. */
    public data class Cx(
        val value: Float,
    ) : GeometryUpdate

    /** `cy: <number>`. */
    public data class Cy(
        val value: Float,
    ) : GeometryUpdate

    /** `r: <number>`. */
    public data class R(
        val value: Float,
    ) : GeometryUpdate

    /** `x1: <number>`. */
    public data class X1(
        val value: Float,
    ) : GeometryUpdate

    /** `y1: <number>`. */
    public data class Y1(
        val value: Float,
    ) : GeometryUpdate

    /** `x2: <number>`. */
    public data class X2(
        val value: Float,
    ) : GeometryUpdate

    /** `y2: <number>`. */
    public data class Y2(
        val value: Float,
    ) : GeometryUpdate
}

/**
 * Coerce the geometry half of the node-level accumulator into typed
 * [GeometryUpdate]s, preserving the accumulator's per-property last-write-wins
 * outcome and its insertion order.
 *
 * Only the winning raw value of each property is coerced (never the losers), so
 * a later unparseable declaration still shadows an earlier valid one exactly as
 * it did when the raw strings travelled to [SvgParser]. `transform` is not a
 * geometry property and is filtered out here.
 */
internal fun coerceGeometryUpdates(nodeLevelAcc: Map<String, String>): List<GeometryUpdate> =
    nodeLevelAcc.mapNotNull { (property, raw) -> coerceGeometryUpdate(property, raw) }

/**
 * The CSS property name → [GeometryUpdate] constructor table for the geometry
 * properties whose value is a plain number.
 *
 * `rx`/`ry` are deliberately absent: they also accept the `auto` keyword and go
 * through [coerceRadius] instead. `transform` is absent because it is not a
 * geometry property — its absence here is what filters it out of the geometry
 * channel.
 */
private val NUMERIC_GEOMETRY_UPDATES: Map<String, (Float) -> GeometryUpdate> =
    mapOf(
        "x" to GeometryUpdate::X,
        "y" to GeometryUpdate::Y,
        "width" to GeometryUpdate::Width,
        "height" to GeometryUpdate::Height,
        "cx" to GeometryUpdate::Cx,
        "cy" to GeometryUpdate::Cy,
        "r" to GeometryUpdate::R,
        "x1" to GeometryUpdate::X1,
        "y1" to GeometryUpdate::Y1,
        "x2" to GeometryUpdate::X2,
        "y2" to GeometryUpdate::Y2,
    )

/**
 * Coerce one node-level declaration into a [GeometryUpdate], or `null` when the
 * property is not a geometry property (`transform`) or the value does not parse.
 */
private fun coerceGeometryUpdate(
    property: String,
    raw: String,
): GeometryUpdate? =
    when (property) {
        "rx" -> coerceRadius(raw)?.let { GeometryUpdate.Rx(it.value) }
        "ry" -> coerceRadius(raw)?.let { GeometryUpdate.Ry(it.value) }
        else -> NUMERIC_GEOMETRY_UPDATES[property]?.let { build -> parseSvgNumber(raw)?.let(build) }
    }

/**
 * A coerced `rx`/`ry` value: `auto` (SVG2 §10.4) arrives as a present box
 * holding `null`, an unparseable value as no box at all — the distinction the
 * plain nullable `Float` cannot carry.
 */
private class CoercedRadius(
    val value: Float?,
)

/** Coerce an `rx`/`ry` value, mapping the `auto` keyword to a null radius. */
private fun coerceRadius(raw: String): CoercedRadius? =
    if (raw.trim() == AUTO_KEYWORD) {
        CoercedRadius(null)
    } else {
        parseSvgNumber(raw)?.let(::CoercedRadius)
    }

/**
 * The single recognition set the cascade consults to route a declaration to a
 * node-level attribute (`transform` or a geometry lens) instead of folding it
 * into [Style].
 *
 * Properties in this set are diverted from the presentation-style fold into
 * [CascadeResult.transform] or [CascadeResult.geometry]; the geometry write
 * channel then applies them via per-shape lenses in [SvgParser].
 */
internal val NODE_LEVEL_CSS_PROPERTIES: Set<String> =
    setOf(
        TRANSFORM_PROPERTY,
        // Geometry properties (Stage 2):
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
