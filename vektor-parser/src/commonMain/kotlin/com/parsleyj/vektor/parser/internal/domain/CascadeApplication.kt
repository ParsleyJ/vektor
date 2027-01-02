package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set

/**
 * Write the collected cascade [updates] onto [root] through the document's
 * typed lenses, in order, and return the rewritten root.
 */
internal fun applyCascadeUpdates(
    root: SvgSvg,
    updates: List<NodeCascadeUpdate>,
): SvgSvg {
    var current = Build.document(root = root)
    for (update in updates) {
        when (update) {
            is NodeCascadeUpdate.StyleChange -> {
                current = current.set(id = update.nodeId, attr = Attributes.Style, value = update.style)
            }

            is NodeCascadeUpdate.TransformChange -> {
                current = current.set(id = update.nodeId, attr = Attributes.Transform, value = update.transform)
            }

            is NodeCascadeUpdate.GeometryChange -> {
                current = applyGeometryCascadeUpdate(doc = current, update = update)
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
        val found = current.findById(id = update.nodeId) ?: break
        when (found) {
            is SvgStylable ->
                current =
                    applyGeometryCssToDoc(doc = current, nodeId = update.nodeId, node = found, geometry = geometry)

            is SvgFilter,
            is SvgGradient,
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
            applyRectGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
        }

        is SvgCircle -> {
            applyCircleGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
        }

        is SvgEllipse -> {
            applyEllipseGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
        }

        is SvgLine -> {
            applyLineGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
        }

        is SvgImage -> {
            applyImageGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
        }

        is SvgUse -> {
            applyUseGeometryToDoc(doc = doc, nodeId = nodeId, geometry = geometry)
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
        is SvgPattern,
        is SvgDefs,
        is SvgSymbol,
        -> {
            doc
        }
    }

/** Applies one `<rect>` geometry declaration, including auto corner radii. */
private fun applyRectGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X -> doc.set(id = nodeId, attr = SvgRect.X, value = geometry.value)

        is GeometryUpdate.Y -> doc.set(id = nodeId, attr = SvgRect.Y, value = geometry.value)

        is GeometryUpdate.Width -> doc.set(id = nodeId, attr = SvgRect.Width, value = geometry.value ?: 0f)

        is GeometryUpdate.Height -> doc.set(id = nodeId, attr = SvgRect.Height, value = geometry.value ?: 0f)

        is GeometryUpdate.Rx -> doc.set(id = nodeId, attr = SvgRect.Rx, value = geometry.value)

        is GeometryUpdate.Ry -> doc.set(id = nodeId, attr = SvgRect.Ry, value = geometry.value)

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
        is GeometryUpdate.Cx -> doc.set(id = nodeId, attr = SvgCircle.Cx, value = geometry.value)

        is GeometryUpdate.Cy -> doc.set(id = nodeId, attr = SvgCircle.Cy, value = geometry.value)

        is GeometryUpdate.R -> doc.set(id = nodeId, attr = SvgCircle.R, value = geometry.value)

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
        is GeometryUpdate.Cx -> doc.set(id = nodeId, attr = SvgEllipse.Cx, value = geometry.value)

        is GeometryUpdate.Cy -> doc.set(id = nodeId, attr = SvgEllipse.Cy, value = geometry.value)

        is GeometryUpdate.Rx -> doc.set(id = nodeId, attr = SvgEllipse.Rx, value = geometry.value)

        is GeometryUpdate.Ry -> doc.set(id = nodeId, attr = SvgEllipse.Ry, value = geometry.value)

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
        is GeometryUpdate.X1 -> doc.set(id = nodeId, attr = SvgLine.X1, value = geometry.value)

        is GeometryUpdate.Y1 -> doc.set(id = nodeId, attr = SvgLine.Y1, value = geometry.value)

        is GeometryUpdate.X2 -> doc.set(id = nodeId, attr = SvgLine.X2, value = geometry.value)

        is GeometryUpdate.Y2 -> doc.set(id = nodeId, attr = SvgLine.Y2, value = geometry.value)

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
        is GeometryUpdate.X -> doc.set(id = nodeId, attr = SvgImage.X, value = geometry.value)

        is GeometryUpdate.Y -> doc.set(id = nodeId, attr = SvgImage.Y, value = geometry.value)

        is GeometryUpdate.Width -> doc.set(id = nodeId, attr = SvgImage.Width, value = geometry.value)

        is GeometryUpdate.Height -> doc.set(id = nodeId, attr = SvgImage.Height, value = geometry.value)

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
        is GeometryUpdate.X -> doc.set(id = nodeId, attr = SvgUse.X, value = geometry.value)

        is GeometryUpdate.Y -> doc.set(id = nodeId, attr = SvgUse.Y, value = geometry.value)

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
