package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.MaskContentUnits
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClipPathUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMarkerUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMaskContentUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMaskUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOrient

private const val DEFAULT_MARKER_SIZE = 3f

// Definitional handlers (split from ElementHandlers.kt): the elements
// that define something resolved elsewhere by id — `<clipPath>`, `<mask>`,
// `<marker>`, `<view>`.

internal fun parseClipPath(ctx: ParseContext): SvgClipPath {
    // clipPathUnits is warn-capable and MUST stay before the common triple
    // (parseContainer) to keep the [clipPathUnits, transform] warn ordering;
    // the now-later (warn-free) id read is unobservable.
    val units =
        ctx.readAttr(name = "clipPathUnits", parse = ::parseSvgClipPathUnits) ?: ClipPathUnits.USER_SPACE_ON_USE
    return ctx.parseContainer(name = "clipPath") { children, common ->
        Build.clipPath(
            children = children,
            id = common.id,
            units = units,
            style = common.style,
            transform = common.transform,
        )
    }
}

/**
 * Parse a `<mask>` element into an [SvgMask] definitional container.
 *
 * Reads `maskUnits`, `maskContentUnits`, and the region attributes
 * (`x`/`y`/`width`/`height`) before the common container triple so they
 * are consumed while the START event is still current:
 * - `maskUnits` / `maskContentUnits` are warn-capable (an unrecognised
 *   keyword emits a Warning) and MUST precede the common triple to keep
 *   the warn ordering consistent with [parseClipPath] and [parseSymbol].
 * - Region attrs are warn-free and may appear in any order relative to the
 *   common triple; they are placed here only because the START event window
 *   requires consuming all attributes before [ctx.parseContainer] advances
 *   the pull parser. `null` on any dimension is preserved as-is — the
 *   projection ([MaskProjection.project]) applies the SVG default of
 *   `−10%` or `120%` in that case.
 * - `mask-type` flows through [ParseContext.readCommonStylable] via the
 *   shared `styleHandlers` table; no dedicated read is required here.
 */
internal fun parseMask(ctx: ParseContext): SvgMask {
    // maskUnits / maskContentUnits are warn-capable and MUST stay before the
    // common triple (parseContainer) to keep the warn ordering with transform;
    // the now-later (warn-free) id read is unobservable.
    val maskUnits =
        ctx.readAttr(name = "maskUnits", parse = ::parseSvgMaskUnits) ?: MaskUnits.OBJECT_BOUNDING_BOX
    val maskContentUnits =
        ctx.readAttr(name = "maskContentUnits", parse = ::parseSvgMaskContentUnits)
            ?: MaskContentUnits.USER_SPACE_ON_USE
    // Region attrs are warn-free — read here before parseContainer while the
    // START event is still current. null means "use the SVG default outset".
    val x = ctx.readLengthAttr(name = "x")
    val y = ctx.readLengthAttr(name = "y")
    val width = ctx.readLengthAttr(name = "width")
    val height = ctx.readLengthAttr(name = "height")
    return ctx.parseContainer(name = "mask") { children, common ->
        Build.mask(
            children = children,
            id = common.id,
            maskUnits = maskUnits,
            maskContentUnits = maskContentUnits,
            x = x,
            y = y,
            width = width,
            height = height,
            style = common.style,
            transform = common.transform,
        )
    }
}

/**
 * Parse a `<marker>` element into an [SvgMarker] definitional container.
 *
 * Reads `markerUnits` and `orient` before the common container triple so any
 * warnings they emit keep the same ordering discipline as [parseMask] and
 * [parseClipPath]. The length/viewBox/preserveAspectRatio reads that follow are
 * warn-free and may appear in any order; they are placed here because all
 * attribute reads must complete while the START event is still current (before
 * [ParseContext.parseContainer] advances the pull parser).
 *
 * Defaults mirror the SVG §11.6 lacunae:
 * - `markerUnits` absent or unrecognised → [MarkerUnits.STROKE_WIDTH]
 * - `orient` absent or unrecognised → [MarkerOrient.Angle] of `0f`
 * - `refX`/`refY` → `0` user units
 * - `markerWidth`/`markerHeight` → `3` user units
 * - `viewBox` → `null` (no fitted viewport)
 * - `preserveAspectRatio` → [PreserveAspectRatio.DEFAULT]
 */
internal fun parseMarker(ctx: ParseContext): SvgMarker {
    // warn-capable reads first, mirroring parseMask's warn-ordering discipline
    val markerUnits =
        ctx.readAttr(name = "markerUnits", parse = ::parseSvgMarkerUnits) ?: MarkerUnits.STROKE_WIDTH
    val orient =
        ctx.readAttr(name = "orient", parse = ::parseSvgOrient) ?: MarkerOrient.Angle(degrees = 0f)
    // warn-free length/viewport reads — must complete before parseContainer advances
    val refX = ctx.readLengthAttr(name = "refX") ?: Length(value = 0f, unit = LengthUnit.USER)
    val refY = ctx.readLengthAttr(name = "refY") ?: Length(value = 0f, unit = LengthUnit.USER)
    val markerWidth =
        ctx.readLengthAttr(name = "markerWidth") ?: Length(value = DEFAULT_MARKER_SIZE, unit = LengthUnit.USER)
    val markerHeight =
        ctx.readLengthAttr(name = "markerHeight") ?: Length(value = DEFAULT_MARKER_SIZE, unit = LengthUnit.USER)
    val viewBox = readViewBoxAttr(ctx = ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx = ctx)
    return ctx.parseContainer(name = "marker") { children, common ->
        Build.marker(
            children = children,
            id = common.id,
            refX = refX,
            refY = refY,
            markerWidth = markerWidth,
            markerHeight = markerHeight,
            markerUnits = markerUnits,
            orient = orient,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            style = common.style,
            transform = common.transform,
        )
    }
}

/**
 * Parse `<view>`. Definitional named viewport indexed
 * by id; navigated to by fragment (`file.svg#viewId`). Mirrors
 * [parseSymbol]'s viewBox / preserveAspectRatio reads.
 *
 * Reads `viewBox` (via [readViewBoxAttr]) and `preserveAspectRatio` (via
 * [readPreserveAspectRatioAttr]) before consuming the element to its closing
 * tag. The [SvgView] is indexed by id in the document's `elementsById` table
 * (standard registration via [Build.view]) so a consumer can look it up by
 * fragment identifier.
 *
 * [name] is the element name the dispatch table matched on, used to skip to
 * the matching end tag without re-spelling the literal here.
 */
internal fun parseView(
    ctx: ParseContext,
    name: String,
): SvgView {
    val id = ctx.readIdAttr()
    val viewBox = readViewBoxAttr(ctx = ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx = ctx)
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = name)
    }
    return Build.view(id = id, viewBox = viewBox, preserveAspectRatio = preserveAspectRatio)
}
