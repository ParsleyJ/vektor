package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set

/**
 * Write the collected cascade [updates] onto [root] through the document's
 * typed lenses, in order, and return the rewritten root.
 */
internal fun applyCascadeUpdates(
    root: SvgSvg,
    updates: List<NodeCascadeUpdate>,
): SvgSvg {
    var current = Build.document(root)
    for (update in updates) {
        when (update) {
            is NodeCascadeUpdate.StyleChange -> {
                current = current.set(update.nodeId, Attributes.Style, update.style).withViewportClipUpdated(update.nodeId)
            }

            is NodeCascadeUpdate.TransformChange -> {
                current = current.set(update.nodeId, Attributes.Transform, update.transform)
            }

            is NodeCascadeUpdate.GeometryChange -> {
                current = applyGeometryCascadeUpdate(current, update)
            }
        }
    }
    return current.root
}

/**
 * Apply a [NodeCascadeUpdate.GeometryChange] to [doc] by looking up the node
 * and routing each already-coerced [GeometryUpdate] via [applyGeometryCssToDoc].
 * Each non-applicable property is silently skipped. Returns the updated document.
 */
private fun applyGeometryCascadeUpdate(
    doc: SvgDocument,
    update: NodeCascadeUpdate.GeometryChange,
): SvgDocument {
    var current = doc
    for (geometry in update.geometry) {
        val found = current.findById(update.nodeId) ?: break
        when (found) {
            is SvgStylable -> current = applyGeometryCssToDoc(current, update.nodeId, found, geometry)

            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> break
        }
    }
    return current
}

/**
 * Apply one coerced geometry declaration to the node in [doc] identified by
 * [nodeId]. Returns [doc] unchanged when the property does not apply to the
 * shape — value coercion already happened in the cascade, so nothing
 * is re-parsed here.
 *
 * Dispatches through the typed per-shape attribute lenses so the update goes
 * through the document's structural-sharing path.
 */
private fun applyGeometryCssToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    node: SvgStylable,
    geometry: GeometryUpdate,
): SvgDocument =
    when (node) {
        is SvgRect -> {
            applyRectGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgCircle -> {
            applyCircleGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgEllipse -> {
            applyEllipseGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgLine -> {
            applyLineGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgImage -> {
            applyImageGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgUse -> {
            applyUseGeometryToDoc(doc, nodeId, geometry)
        }

        // Non-geometry shapes and containers — no geometry properties apply.
        is SvgPath,
        is SvgPolygon,
        is SvgPolyline,
        is SvgText,
        is SvgG,
        is SvgSvg,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        -> {
            doc
        }
    }

/**
 * Applies one `<rect>` geometry declaration. `<rect>` has no `auto` radius
 * (that is an `<ellipse>` feature), so an `auto` `rx`/`ry` is ignored.
 */
private fun applyRectGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X -> doc.set(nodeId, SvgRect.X, geometry.value)

        is GeometryUpdate.Y -> doc.set(nodeId, SvgRect.Y, geometry.value)

        is GeometryUpdate.Width -> doc.set(nodeId, SvgRect.Width, geometry.value ?: 0f)

        is GeometryUpdate.Height -> doc.set(nodeId, SvgRect.Height, geometry.value ?: 0f)

        is GeometryUpdate.Rx -> geometry.value?.let { doc.set(nodeId, SvgRect.Rx, it) } ?: doc

        is GeometryUpdate.Ry -> geometry.value?.let { doc.set(nodeId, SvgRect.Ry, it) } ?: doc

        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Applies one `<circle>` geometry declaration; `cx`, `cy` and `r` apply. */
private fun applyCircleGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.Cx -> doc.set(nodeId, SvgCircle.Cx, geometry.value)

        is GeometryUpdate.Cy -> doc.set(nodeId, SvgCircle.Cy, geometry.value)

        is GeometryUpdate.R -> doc.set(nodeId, SvgCircle.R, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/**
 * Applies one `<ellipse>` geometry declaration. `rx`/`ry` carry a null value
 * for the keyword `auto`, written straight through as a null radius (mirroring
 * the other axis per SVG2 §10.4).
 */
private fun applyEllipseGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.Cx -> doc.set(nodeId, SvgEllipse.Cx, geometry.value)

        is GeometryUpdate.Cy -> doc.set(nodeId, SvgEllipse.Cy, geometry.value)

        is GeometryUpdate.Rx -> doc.set(nodeId, SvgEllipse.Rx, geometry.value)

        is GeometryUpdate.Ry -> doc.set(nodeId, SvgEllipse.Ry, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Applies one `<line>` geometry declaration; the endpoint coordinates apply. */
private fun applyLineGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X1 -> doc.set(nodeId, SvgLine.X1, geometry.value)

        is GeometryUpdate.Y1 -> doc.set(nodeId, SvgLine.Y1, geometry.value)

        is GeometryUpdate.X2 -> doc.set(nodeId, SvgLine.X2, geometry.value)

        is GeometryUpdate.Y2 -> doc.set(nodeId, SvgLine.Y2, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        -> doc
    }

/** Applies one `<image>` geometry declaration; `x`, `y`, `width` and `height` apply. */
private fun applyImageGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X -> doc.set(nodeId, SvgImage.X, geometry.value)

        is GeometryUpdate.Y -> doc.set(nodeId, SvgImage.Y, geometry.value)

        is GeometryUpdate.Width -> doc.set(nodeId, SvgImage.Width, geometry.value)

        is GeometryUpdate.Height -> doc.set(nodeId, SvgImage.Height, geometry.value)

        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Applies one `<use>` geometry declaration; `x` and `y` apply. */
private fun applyUseGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X -> doc.set(nodeId, SvgUse.X, geometry.value)

        is GeometryUpdate.Y -> doc.set(nodeId, SvgUse.Y, geometry.value)

        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Sealed hierarchy of cascade updates, one per changed attribute type per node. */
internal sealed interface NodeCascadeUpdate {
    /** The [NodeId] of the node to update. */
    public val nodeId: NodeId

    /** A style-field update — [style] is the full merged [Style]. */
    public class StyleChange(
        override val nodeId: NodeId,
        public val style: Style,
    ) : NodeCascadeUpdate

    /** A transform update — [transform] is the parsed [Affine]. */
    public class TransformChange(
        override val nodeId: NodeId,
        public val transform: Affine,
    ) : NodeCascadeUpdate

    /** A geometry update — [geometry] holds the cascade's coerced declarations. */
    public class GeometryChange(
        override val nodeId: NodeId,
        public val geometry: List<GeometryUpdate>,
    ) : NodeCascadeUpdate
}

/**
 * One geometry declaration that won the cascade, carrying its coerced value.
 *
 * A `sealed interface` with one subtype per CSS geometry property, so the
 * per-shape write channel in [applyCascadeUpdates] dispatches with an exhaustive `when`
 * over types instead of re-parsing raw strings against string keys.
 * Coercion happens exactly once, here in the cascade layer, via
 * `parseLengthInUserUnits`; a value that does not coerce never becomes a
 * [GeometryUpdate] at all and is therefore silently dropped — the same
 * observable outcome as the earlier per-shape parse-and-skip.
 *
 * [Width]/[Height] carry null for `auto`. [Rx]/[Ry] carry a nullable value because `rx`/`ry` additionally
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

    /** `width: <number> | auto` — `null` is the `auto` keyword. */
    public data class Width(
        val value: Float?,
    ) : GeometryUpdate

    /** `height: <number> | auto` — `null` is the `auto` keyword. */
    public data class Height(
        val value: Float?,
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
