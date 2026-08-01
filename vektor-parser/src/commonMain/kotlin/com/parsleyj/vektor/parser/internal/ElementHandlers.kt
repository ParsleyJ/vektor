package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.ConditionalProcessing
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * One entry in the element-dispatch table: the element [name] and the
 * [handle] that consumes the current START event from a [ParseContext]
 * and returns the produced node(s).
 *
 * Most elements yield exactly one node; `<use>`/`<image>` yield 0..1;
 * unknown/nested-`<svg>` under `RecurseChildren` may yield many.
 *
 * [handle] receives [name] as its second argument (#275): the table key
 * is the single spelling of the element name, and bodies that need it
 * (for `skipToMatchingEnd` / `recordMatchKeyFor`) take it as a parameter
 * instead of re-spelling a literal that could silently drift.
 */
internal class ElementHandler(
    val name: String,
    val handle: (ctx: ParseContext, name: String) -> List<SvgNode>,
)

/**
 * Single source of truth for element dispatch — replaces the giant
 * `when (pull.name)` in the old parser.
 *
 * Gotcha: the `"svg"` key is the *nested*-`<svg>` handler (warn + fall
 * through to the unknown policy), NOT the real `parseSvg`. The document
 * root is dispatched directly from `SvgParser.parse()` via `parseSvg(ctx)`,
 * never through this table, so any in-tree `<svg>` hits the nested path —
 * exactly reproducing the old `"svg" -> { recordIssue(…); handleUnknownStart() }`
 * arm.
 *
 * Adding an element is one entry here plus one `parseX(ctx)` body.
 */
internal val elementHandlersList: List<ElementHandler> =
    listOf(
        // nested <svg>: a viewport-establishing group (issue #179).
        ElementHandler("svg") { ctx, _ -> parseNestedSvg(ctx) },
        ElementHandler("g") { ctx, _ -> listOf(parseG(ctx)) },
        ElementHandler("a") { ctx, _ -> listOf(parseAnchor(ctx)) },
        ElementHandler("switch") { ctx, _ -> listOf(parseSwitch(ctx)) },
        ElementHandler("defs") { ctx, _ -> listOf(parseDefs(ctx)) },
        ElementHandler("use") { ctx, name -> parseUse(ctx, name)?.let(::listOf) ?: emptyList() },
        ElementHandler("image") { ctx, name -> parseImage(ctx, name)?.let(::listOf) ?: emptyList() },
        ElementHandler("text") { ctx, name -> listOf(parseText(ctx, name)) },
        ElementHandler("symbol") { ctx, _ -> listOf(parseSymbol(ctx)) },
        ElementHandler("linearGradient") { ctx, _ -> listOf(parseLinearGradient(ctx)) },
        ElementHandler("radialGradient") { ctx, _ -> listOf(parseRadialGradient(ctx)) },
        ElementHandler("pattern") { ctx, _ -> listOf(parsePattern(ctx)) },
        ElementHandler("clipPath") { ctx, _ -> listOf(parseClipPath(ctx)) },
        ElementHandler("mask") { ctx, _ -> listOf(parseMask(ctx)) },
        ElementHandler("marker") { ctx, _ -> listOf(parseMarker(ctx)) },
        ElementHandler("filter") { ctx, _ -> listOf(parseFilter(ctx)) },
        ElementHandler("solidColor") { ctx, name -> listOf(parseSolidColor(ctx, name)) },
        ElementHandler("view") { ctx, name -> listOf(parseView(ctx, name)) },
        ElementHandler("path") { ctx, name -> listOf(parsePath(ctx, name)) },
        ElementHandler("circle") { ctx, name -> listOf(parseCircle(ctx, name)) },
        ElementHandler("rect") { ctx, name -> listOf(parseRect(ctx, name)) },
        ElementHandler("ellipse") { ctx, name -> listOf(parseEllipse(ctx, name)) },
        ElementHandler("line") { ctx, name -> listOf(parseLine(ctx, name)) },
        ElementHandler("polygon") { ctx, name -> listOf(parsePolygon(ctx, name)) },
        ElementHandler("polyline") { ctx, name -> listOf(parsePolyline(ctx, name)) },
        ElementHandler("title") { ctx, _ -> listOf(parseTitle(ctx)) },
        ElementHandler("desc") { ctx, _ -> listOf(parseDesc(ctx)) },
        ElementHandler("metadata") { ctx, name -> listOf(parseMetadata(ctx, name)) },
    )

/** Element-name index over [elementHandlersList], for `parseStartTag` lookup. */
internal val elementHandlers: Map<String, ElementHandler> =
    elementHandlersList.associateBy { it.name }

// ===========================================================================
// Element handler bodies. Each takes its [ParseContext] explicitly and reads
// the current START's attributes through `ctx`. Handlers are grouped by kind:
// containers, references (<use>/<image>), shapes, gradients, text, and
// document metadata (<title>/<desc>/<metadata>); shared attribute readers
// live at the foot of the file.
// ===========================================================================

// --- containers ------------------------------------------------------------

/**
 * Nested (non-root) `<svg>` (issue #179, STR-4): establishes a new
 * viewport — a coordinate system at (`x`,`y`) of size (`width`,`height`),
 * its `viewBox` mapped in via `preserveAspectRatio`, contents clipped to
 * the viewport unless `overflow:visible`.
 *
 * Lowered AT PARSE TIME to the same shape `ExpandUses` synthesizes for
 * `<symbol>` viewports (the design decision the issue left open — reuse
 * the symbol synthesis SHAPE rather than add a viewport node type): an
 * outer [SvgG] carrying `transform · translate(x,y)` plus a synthetic
 * `<clipPath>` reference, holding an inner [SvgG] whose transform is the
 * [viewBoxFit]. Projection needs no new cases.
 *
 * `%` on `x`/`width` resolve against the PARENT viewport width, `y`/
 * `height` against its height ([ParseContext.currentViewport], SVG §7.10);
 * missing `width`/`height` default to 100%. The children parse with THIS
 * element's viewport pushed, so their own percentages resolve against the
 * nested viewport (its `viewBox` when present, else its resolved size).
 *
 * Divergences followed deliberately (matching resvg):
 * - an authored size ≤ 0 disables rendering (the subtree is consumed and
 *   dropped, SVG §5.1.2);
 * - the viewport clip applies only when a `width` or `height` was
 *   AUTHORED — a nested `<svg>` with only a `viewBox` is not clipped
 *   (resvg `structure/svg/nested-svg-one-with-rect-and-one-with-viewBox`).
 */
internal fun parseNestedSvg(ctx: ParseContext): List<SvgNode> {
    val parent = ctx.currentViewport()
    val xAttr = ctx.readLengthAttr("x")
    val yAttr = ctx.readLengthAttr("y")
    val widthAttr = ctx.readLengthAttr("width")
    val heightAttr = ctx.readLengthAttr("height")
    val viewBox = readViewBoxAttr(ctx)
    val par = readPreserveAspectRatioAttr(ctx)
    val originX = resolveViewportLength(xAttr, parent?.width) ?: 0f
    val originY = resolveViewportLength(yAttr, parent?.height) ?: 0f
    val width = resolveViewportLength(widthAttr, parent?.width) ?: parent?.width
    val height = resolveViewportLength(heightAttr, parent?.height) ?: parent?.height
    val sizeAuthored = widthAttr != null || heightAttr != null
    val disabled = sizeAuthored && (width == null || height == null || width <= 0f || height <= 0f)
    val viewport = if (width != null && height != null && width > 0f && height > 0f) Size(width, height) else null
    // Children resolve their own percentages against THIS viewport: the
    // viewBox when present, else the resolved size, else the parent's.
    val childViewport = viewBox?.let { Size(it.width, it.height) } ?: viewport
    childViewport?.let(ctx::pushViewport)
    val wrapper =
        ctx.parseContainer("svg") { children, common ->
            buildNestedSvgWrapper(
                children = children,
                common = common,
                originX = originX,
                originY = originY,
                fit = if (viewBox != null && viewport != null) viewBoxFit(viewBox, viewport, par) else Affine.identity(),
                viewport = viewport,
                clipViewport = sizeAuthored,
            )
        }
    childViewport?.let { ctx.popViewport() }
    return if (disabled) emptyList() else listOf(wrapper)
}

/**
 * Assemble the parse-time lowering of one nested `<svg>` (see
 * [parseNestedSvg]): `outer G(authored style, transform·translate(x,y))
 * → viewport G(synthetic clip-path ref) → [clipPath def, inner
 * G(viewBoxFit) → children]`. The clip is synthesized as a regular
 * `<clipPath>` node + `clip-path` reference — the symbol-viewport shape
 * from `ExpandUses` — so projection needs no new cases; an authored
 * `clip-path` on the `<svg>` stays on the OUTER wrapper and composes
 * naturally around the viewport clip.
 *
 * The synthetic clip ref deliberately lives on its own match-key-less
 * middle group, NOT on the outer wrapper: the outer carries the
 * element's captured match info, and the author-CSS cascade REBUILDS a
 * match-keyed node's style from its captured attributes — a synthetic
 * `clip-path` on it would be wiped. The middle group is invisible to
 * the cascade.
 *
 * The clip is suppressed when [clipViewport] is false (no authored size,
 * matching resvg) or `overflow:visible` (pre-cascade authored overflow,
 * same known limitation as the symbol path: CSS-delivered overflow is
 * not seen).
 */
private fun buildNestedSvgWrapper(
    children: PersistentList<SvgNode>,
    common: StylableAttrs,
    originX: Float,
    originY: Float,
    fit: Affine,
    viewport: Size?,
    clipViewport: Boolean,
): SvgG {
    val inner = Build.g(children, transform = fit)
    val outerTransform = common.transform * Affine.translate(originX, originY)
    // overflow:auto behaves as VISIBLE on SVG viewport elements (SVG 2
    // §14.3.3; resvg structure/svg/nested-svg-with-overflow-auto agrees) —
    // only the unset default / hidden / scroll clip.
    val overflowClips = common.style.overflow != Overflow.VISIBLE && common.style.overflow != Overflow.AUTO
    if (viewport == null || !clipViewport || !overflowClips) {
        return Build.g(persistentListOf(inner), style = common.style, transform = outerTransform, id = common.id)
    }
    val clipRect = Build.rect(x = 0f, y = 0f, width = viewport.width, height = viewport.height)
    val clipId = "__vektor-nested-svg-viewport-${clipRect.nodeId}"
    val clipNode = Build.clipPath(children = persistentListOf(clipRect), id = clipId)
    val viewportG =
        Build.g(
            persistentListOf(clipNode, inner),
            style = Style(clipPath = ClipPathValue.Ref(clipId)),
        )
    return Build.g(
        persistentListOf(viewportG),
        style = common.style,
        transform = outerTransform,
        id = common.id,
    )
}

/**
 * Resolve a nested-`<svg>` geometry [length] against one axis of the
 * parent viewport: `%` scales [parentRef] (`null` ref → unresolvable →
 * `null`); user units and `px` pass through; physical units resolve at
 * 96 dpi; font-relative units use the 16px parse-time default (the same
 * trade as the other parse-time resolution sites — see issue #234).
 */
private fun resolveViewportLength(
    length: Length?,
    parentRef: Float?,
): Float? {
    if (length == null) return null
    if (length.unit == LengthUnit.PERCENT) {
        val ref = parentRef ?: return null
        return length.value / 100f * ref
    }
    return length.resolve(LengthContext(viewportRefLength = 0f, fontSize = 16f))
}

/**
 * The document-root `<svg>`. Called directly from `SvgParser.parse()`, NOT
 * via the dispatch table (the `"svg"` table key is [parseNestedSvg]).
 *
 * Seeds the parse-time viewport stack (issue #179) for percentage
 * resolution inside the document: the `viewBox` size when present, else
 * the root's absolute `width`/`height` (percentages on the root itself
 * have no parent viewport and yield no seed).
 */
internal fun parseSvg(ctx: ParseContext): SvgSvg {
    // pull.event = START, pull.name = "svg".
    // Element-specific reads run BEFORE the common triple (parseContainer)
    // to keep warning ordering unchanged.
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    val rootViewport = rootViewportSize(viewBox, width, height)
    rootViewport?.let(ctx::pushViewport)
    val svg =
        ctx.parseContainer("svg") { children, common ->
            Build.svg(
                viewBox,
                children,
                preserveAspectRatio,
                style = common.style,
                transform = common.transform,
                id = common.id,
                width = width,
                height = height,
            )
        }
    rootViewport?.let { ctx.popViewport() }
    return svg
}

/**
 * The root `<svg>`'s viewport for the parse-time stack: the `viewBox` size
 * when present, else its non-percent `width`/`height` pair, else `null`
 * (no viewport established — percentages inside stay unresolvable, the
 * pre-#179 behaviour).
 */
private fun rootViewportSize(
    viewBox: Rect?,
    width: Length?,
    height: Length?,
): Size? {
    if (viewBox != null) return Size(viewBox.width, viewBox.height)
    val w = width?.takeIf { it.unit != LengthUnit.PERCENT }?.resolve(LengthContext(viewportRefLength = 0f, fontSize = 16f))
    val h = height?.takeIf { it.unit != LengthUnit.PERCENT }?.resolve(LengthContext(viewportRefLength = 0f, fontSize = 16f))
    if (w == null || h == null || w <= 0f || h <= 0f) return null
    return Size(w, h)
}

internal fun parseG(ctx: ParseContext): SvgG =
    ctx.parseContainer("g") { children, common ->
        Build.g(children, common.style, common.transform, common.id)
    }

/**
 * Parses `<a>` identically to `<g>`: the element is a transparent hyperlink
 * wrapper with no visual distinction from a grouping container. Produces a plain
 * [SvgG] so presentation attributes cascade to children and `transform` applies,
 * but no clip is established and no new node type is introduced.
 *
 * `href`/`xlink:href` is consumed and discarded: VeKTor's model does not yet
 * surface link activation, so the hyperlink target is not retained. This is a
 * known limitation (#237), not a property of the renderer — VeKTor draws
 * into an interactive Compose tree and could expose activation later. Unlike
 * [parseUse] and [parseImage], a missing href is NOT an error and no issue is
 * recorded; the element is always well-formed.
 */
internal fun parseAnchor(ctx: ParseContext): SvgG {
    // Consume href silently — <a> is a supported element; no issue is recorded
    // for a present or absent href (contrast with <use>/<image> which warn on
    // a MISSING href).
    ctx.readHrefAttr()
    return ctx.parseContainer("a") { children, common ->
        Build.g(children, common.style, common.transform, common.id)
    }
}

/**
 * Parse `<switch>` (issue #176 / STR-2, ADR-0012). Produces a transparent
 * [SvgG] whose [NodeId] is registered in [ParseContext.switchGroups] so that
 * [applyConditionalProcessing] applies first-passing-child selection to it,
 * while a plain `<g>` retains all children.
 *
 * The `<switch>` element's own conditional attributes (if any) are evaluated
 * against the ambient context before its children are considered
 * (SVG 1.1 §5.8.1) — see [applyConditionalProcessing] for the full evaluation
 * order.
 */
internal fun parseSwitch(ctx: ParseContext): SvgG {
    val group =
        ctx.parseContainer("switch") { children, common ->
            Build.g(children, common.style, common.transform, common.id)
        }
    ctx.markSwitchGroup(group.nodeId)
    return group
}

internal fun parseDefs(ctx: ParseContext): SvgDefs =
    ctx.parseContainer("defs") { children, common ->
        Build.defs(children, common.style, common.transform, common.id)
    }

internal fun parseSymbol(ctx: ParseContext): SvgSymbol {
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    // `overflow` is a normal presentation attribute: parseContainer's common
    // style reader picks it up into common.style.overflow via the styleProp
    // registration, and ExpandUses reads style.overflow at viewport synthesis.
    // Only explicit `overflow:visible` suppresses the clip; auto/scroll/unset clip.
    return ctx.parseContainer("symbol") { children, common ->
        Build.symbol(
            children = children,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    }
}

internal fun parseClipPath(ctx: ParseContext): SvgClipPath {
    // clipPathUnits is warn-capable and MUST stay before the common triple
    // (parseContainer) to keep the [clipPathUnits, transform] warn ordering;
    // the now-later (warn-free) id read is unobservable.
    val units =
        ctx.readAttr("clipPathUnits", ::parseSvgClipPathUnits) ?: ClipPathUnits.USER_SPACE_ON_USE
    return ctx.parseContainer("clipPath") { children, common ->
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
 *   projection ([MaskProjection.resolve]) applies the SVG default
 *   `−10%..120%` outset in that case.
 * - `mask-type` flows through [ParseContext.readCommonStylable] via the
 *   shared `styleHandlers` table; no dedicated read is required here.
 */
internal fun parseMask(ctx: ParseContext): SvgMask {
    // maskUnits / maskContentUnits are warn-capable and MUST stay before the
    // common triple (parseContainer) to keep the warn ordering with transform;
    // the now-later (warn-free) id read is unobservable.
    val maskUnits =
        ctx.readAttr("maskUnits", ::parseSvgMaskUnits) ?: MaskUnits.OBJECT_BOUNDING_BOX
    val maskContentUnits =
        ctx.readAttr("maskContentUnits", ::parseSvgMaskContentUnits) ?: MaskContentUnits.USER_SPACE_ON_USE
    // Region attrs are warn-free — read here before parseContainer while the
    // START event is still current. null means "use the SVG default outset".
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    return ctx.parseContainer("mask") { children, common ->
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
 * Parse a `<marker>` element into an [SvgMarker] definitional container
 * (issue #185).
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
        ctx.readAttr("markerUnits", ::parseSvgMarkerUnits) ?: MarkerUnits.STROKE_WIDTH
    val orient =
        ctx.readAttr("orient", ::parseSvgOrient) ?: MarkerOrient.Angle(0f)
    // warn-free length/viewport reads — must complete before parseContainer advances
    val refX = ctx.readLengthAttr("refX") ?: Length(0f, LengthUnit.USER)
    val refY = ctx.readLengthAttr("refY") ?: Length(0f, LengthUnit.USER)
    val markerWidth = ctx.readLengthAttr("markerWidth") ?: Length(3f, LengthUnit.USER)
    val markerHeight = ctx.readLengthAttr("markerHeight") ?: Length(3f, LengthUnit.USER)
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    return ctx.parseContainer("marker") { children, common ->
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
 * Parse `<filter>` (issue #70 subset). Definitional node resolved by id
 * via `filter="url(#id)"`; only `feGaussianBlur`, `feDropShadow`, `feFlood`,
 * `feColorMatrix`, `feComponentTransfer`, `feOffset`, `feMorphology`, and
 * `feConvolveMatrix` are modeled; every other `fe*` is dropped with one Info
 * issue (see [parseFilterPrimitives]).
 *
 * Filter-region attributes (`x`, `y`, `width`, `height`, `filterUnits`,
 * `primitiveUnits`) are silently ignored — approximation documented in
 * [RenderEffectSpec].
 */
internal fun parseFilter(ctx: ParseContext): SvgFilter {
    val id = ctx.readIdAttr()
    // Filter region + unit spaces (the F3 region wave: #196/#235/#215).
    val x = ctx.readAttr("x", ::parseSvgLength)
    val y = ctx.readAttr("y", ::parseSvgLength)
    val width = ctx.readAttr("width", ::parseSvgLength)
    val height = ctx.readAttr("height", ::parseSvgLength)
    val filterUnits =
        when (ctx.pull.attribute("filterUnits")?.trim()) {
            "userSpaceOnUse" -> FilterUnits.USER_SPACE_ON_USE
            else -> FilterUnits.OBJECT_BOUNDING_BOX
        }
    val primitiveUnits =
        when (ctx.pull.attribute("primitiveUnits")?.trim()) {
            "objectBoundingBox" -> FilterUnits.OBJECT_BOUNDING_BOX
            else -> FilterUnits.USER_SPACE_ON_USE
        }
    // color-interpolation-filters (issue #196 F5): only an explicit sRGB
    // opts out of the linearRGB SVG default (`auto` = linearRGB).
    val colorInterpolationLinear = ctx.pull.attribute("color-interpolation-filters")?.trim() != "sRGB"
    val primitives = if (ctx.pull.selfClose) emptyList() else parseFilterPrimitives(ctx, "filter")
    return Build.filter(
        id,
        primitives.toPersistentList(),
        x = x,
        y = y,
        width = width,
        height = height,
        filterUnits = filterUnits,
        primitiveUnits = primitiveUnits,
        colorInterpolationLinear = colorInterpolationLinear,
    )
}

/**
 * Parse `<solidColor>` (issue #225, PAI-11). Definitional paint server
 * resolved by id via `fill="url(#id)"` / `stroke="url(#id)"`. Mirrors
 * [parseStop]: `solid-color` / `solid-opacity` are read both as
 * presentation attributes and from a `style=""` declaration block.
 *
 * Reads `solid-color` (via [parseSvgColor]) and `solid-opacity` (via
 * [parseSvgOpacity]) from both the presentation attributes and the
 * `style=""` declaration block using a [SolidColorStyleAccumulator] —
 * mirroring [parseStop]'s [StopStyleAccumulator]. Defaults: opaque black /
 * 1f (SVG Tiny 1.2 §11.14.1 initial values).
 *
 * [name] is the element name the dispatch table matched on, used to skip to
 * the matching end tag without re-spelling the literal here (#275).
 */
internal fun parseSolidColor(
    ctx: ParseContext,
    name: String,
): SvgSolidColor {
    val id = ctx.readIdAttr()
    val acc =
        SolidColorStyleAccumulator(
            color = ctx.readAttr("solid-color", ::parseSvgColor),
            opacity = ctx.readAttr("solid-opacity", ::parseSvgOpacity),
        )
    ctx.pull.attribute("style")?.let { styleRaw ->
        for (decl in parseStyleDeclarations(styleRaw)) {
            acc.applyDeclaration(ctx, decl)
        }
    }
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    return Build.solidColor(
        id = id,
        solidColor = acc.resolvedColor(),
        solidOpacity = acc.resolvedOpacity(),
    )
}

/**
 * Folds a single `<solidColor>`'s style across both surfaces, preserving CSS
 * cascade: seeds from the `solid-color`/`solid-opacity` presentation attributes,
 * then lets `style=""` declarations override on top — but only when they parse,
 * so a malformed `style` value keeps the prior (presentation) value rather than
 * clobbering it. Mirrors [StopStyleAccumulator].
 *
 * Gotcha: unknown style properties on a `<solidColor>` are silently ignored (no
 * warning), following the same asymmetry as [StopStyleAccumulator] vs
 * [StyleAttributeReader]. Do not route through [StyleAttributeReader].
 */
private class SolidColorStyleAccumulator(
    private var color: Color?,
    private var opacity: Float?,
) {
    /** Fold one `style=""` declaration; non-solidColor properties are ignored. */
    fun applyDeclaration(
        ctx: ParseContext,
        decl: StyleDeclaration,
    ) {
        when (decl.property) {
            "solid-color" -> color = ctx.coerceDecl("solid-color", decl.value, ::parseSvgColor) ?: color
            "solid-opacity" -> opacity = ctx.coerceDecl("solid-opacity", decl.value, ::parseSvgOpacity) ?: opacity
            else -> Unit
        }
    }

    /** Resolved solid color, defaulting to opaque black when unset. */
    fun resolvedColor(): Color = color ?: Color.Resolved(0f, 0f, 0f, 1f)

    /** Resolved solid opacity, defaulting to fully opaque when unset. */
    fun resolvedOpacity(): Float = opacity ?: 1f
}

/**
 * Parse `<view>` (issue #224, STR-8). Definitional named viewport indexed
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
 * the matching end tag without re-spelling the literal here (#275).
 */
internal fun parseView(
    ctx: ParseContext,
    name: String,
): SvgView {
    val id = ctx.readIdAttr()
    val viewBox = readViewBoxAttr(ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    return Build.view(id = id, viewBox = viewBox, preserveAspectRatio = preserveAspectRatio)
}

/**
 * One `fe*` filter primitive in the [filterPrimitiveHandlers] dispatch table —
 * the filter-primitive sibling of [ElementHandler] (#275).
 *
 * [name] is the single spelling of the element name: it is both the table key
 * and the tag [parseFilterPrimitives] skips to, so a body never re-spells it.
 *
 * [consumesOwnChildren] centralises the close-tag rule that used to live as
 * prose comments on individual arms. Most primitives are attribute-only and
 * leave the reader parked on their START event, so the dispatcher must skip to
 * their end tag; `feComponentTransfer`, `feMerge`, `feDiffuseLighting` and
 * `feSpecularLighting` instead consume their own children through the matching
 * END (like `parseGradientStops`), so the dispatcher must NOT skip for them —
 * doing so would swallow the filter's next sibling.
 */
internal class FilterPrimitiveHandler(
    val name: String,
    val consumesOwnChildren: Boolean = false,
    val handle: (ctx: ParseContext) -> FilterPrimitive,
)

/**
 * The supported `<filter>` primitives, in declaration order. Any `fe*` element
 * missing from this table produces exactly one [Severity.Info] issue and is
 * skipped by [parseFilterPrimitives].
 */
internal val filterPrimitiveHandlersList: List<FilterPrimitiveHandler> =
    listOf(
        FilterPrimitiveHandler("feGaussianBlur") { ctx -> parseFeGaussianBlur(ctx) },
        FilterPrimitiveHandler("feDropShadow") { ctx -> parseFeDropShadow(ctx) },
        FilterPrimitiveHandler("feFlood") { ctx -> parseFeFlood(ctx) },
        FilterPrimitiveHandler("feColorMatrix") { ctx -> parseFeColorMatrix(ctx) },
        FilterPrimitiveHandler("feComponentTransfer", consumesOwnChildren = true) { ctx ->
            parseFeComponentTransfer(ctx)
        },
        FilterPrimitiveHandler("feOffset") { ctx -> parseFeOffset(ctx) },
        FilterPrimitiveHandler("feMorphology") { ctx -> parseFeMorphology(ctx) },
        FilterPrimitiveHandler("feConvolveMatrix") { ctx -> parseFeConvolveMatrix(ctx) },
        FilterPrimitiveHandler("feBlend") { ctx -> parseFeBlend(ctx) },
        FilterPrimitiveHandler("feComposite") { ctx -> parseFeComposite(ctx) },
        FilterPrimitiveHandler("feMerge", consumesOwnChildren = true) { ctx -> parseFeMerge(ctx) },
        FilterPrimitiveHandler("feDisplacementMap") { ctx -> parseFeDisplacementMap(ctx) },
        FilterPrimitiveHandler("feTile") { ctx -> parseFeTile(ctx) },
        FilterPrimitiveHandler("feDiffuseLighting", consumesOwnChildren = true) { ctx ->
            parseFeLighting(ctx, diffuse = true)
        },
        FilterPrimitiveHandler("feSpecularLighting", consumesOwnChildren = true) { ctx ->
            parseFeLighting(ctx, diffuse = false)
        },
        FilterPrimitiveHandler("feTurbulence") { ctx -> parseFeTurbulence(ctx) },
        FilterPrimitiveHandler("feImage") { ctx -> parseFeImage(ctx) },
    )

/** Element-name index over [filterPrimitiveHandlersList], for [parseFilterPrimitives] lookup. */
internal val filterPrimitiveHandlers: Map<String, FilterPrimitiveHandler> =
    filterPrimitiveHandlersList.associateBy { it.name }

/**
 * Read the supported `<filter>` primitive children until the filter's
 * end tag, modeled on [parseGradientStops] (typed values, NOT the
 * generic container-children dispatch).
 *
 * Each START event is dispatched through [filterPrimitiveHandlers]; the
 * close-tag rule lives once here, keyed off
 * [FilterPrimitiveHandler.consumesOwnChildren]. An `fe*` element with no table
 * entry produces exactly one [Severity.Info] issue and is skipped.
 *
 * The defaults come from the plan §2.2:
 * - `feDropShadow` dx=2, dy=2, stdDeviation=2, flood-color=black, flood-opacity=1.
 */
private fun parseFilterPrimitives(
    ctx: ParseContext,
    parentName: String,
): List<FilterPrimitive> {
    val primitives = mutableListOf<FilterPrimitive>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                appendFilterPrimitive(ctx, parentName, primitives)
            }

            XmlEvent.END -> {
                return primitives
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return primitives
}

/**
 * Dispatch the filter-primitive START event the reader is parked on, appending
 * the parsed primitive to [out]; an element with no [filterPrimitiveHandlers]
 * entry records one [Severity.Info] issue and is skipped instead.
 *
 * Leaves the reader on the primitive's END event, so the caller's loop resumes
 * on the next sibling: an attribute-only primitive is skipped to its end tag
 * here, while a [FilterPrimitiveHandler.consumesOwnChildren] one already
 * consumed it. Note that `selfClose` is still readable after the handler
 * returns, because an attribute-only handler never advances past START.
 */
private fun appendFilterPrimitive(
    ctx: ParseContext,
    parentName: String,
    out: MutableList<FilterPrimitive>,
) {
    val handler = filterPrimitiveHandlers[ctx.pull.name]
    if (handler == null) {
        ctx.recordIssue(
            Severity.Info,
            "skipping unsupported filter primitive <${ctx.pull.name}> inside <$parentName>",
            source = ctx.currentLoc(),
        )
        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(ctx.pull.name)
        return
    }
    out += handler.handle(ctx)
    if (!handler.consumesOwnChildren && !ctx.pull.selfClose) ctx.skipToMatchingEnd(handler.name)
}

/**
 * Read the graph-wiring attributes shared by every filter primitive
 * (issue #196): `in` (the input reference) and `result` (the output name).
 * Blank values normalise to `null` (unset). Name→node resolution happens at
 * projection time; the parser carries the raw strings on the
 * [FilterPrimitive].
 */
private fun filterIoAttrs(ctx: ParseContext): Pair<String?, String?> {
    val input =
        ctx.pull
            .attribute("in")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    val result =
        ctx.pull
            .attribute("result")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    return Pair(input, result)
}

/**
 * Read a primitive's authored subregion (`x`/`y`/`width`/`height`, SVG
 * §15.7.5), or `null` when none of the four attributes are present — the F3
 * region wave (#215/#235).
 */
private fun filterSubregionAttrs(ctx: ParseContext): FilterSubregion? {
    val x = ctx.readAttr("x", ::parseSvgLength)
    val y = ctx.readAttr("y", ::parseSvgLength)
    val width = ctx.readAttr("width", ::parseSvgLength)
    val height = ctx.readAttr("height", ::parseSvgLength)
    if (x == null && y == null && width == null && height == null) return null
    return FilterSubregion(x = x, y = y, width = width, height = height)
}

/**
 * Parse an `<feGaussianBlur>` primitive. Reads `stdDeviation` (first
 * number when two are present; SVG allows "sx sy" — the optional second
 * y-σ is ignored in this subset). Defaults to 0 when absent or
 * unparseable.
 */
private fun parseFeGaussianBlur(ctx: ParseContext): FilterPrimitive.GaussianBlur {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val rawStdDev = ctx.pull.attribute("stdDeviation")
    val stdDeviation =
        rawStdDev
            ?.trim()
            ?.split(Regex("[ ,]+"))
            ?.firstOrNull()
            ?.toFloatOrNull() ?: 0f
    return FilterPrimitive.GaussianBlur(stdDeviation = stdDeviation, subregion = subregion, input = input, result = result)
}

/**
 * Parse an `<feOffset>` primitive (issue #199). Reads `dx` and `dy`,
 * each defaulting to `0` when absent or unparseable (SVG §15.25 lacuna).
 *
 * **Gotcha:** `parseSvgFloat` rejects percentage values (→ null → 0). Content
 * authored with percentage `dx`/`dy` will silently receive a zero offset — a
 * known limitation shared with `primitiveUnits=objectBoundingBox` scaling.
 */
private fun parseFeOffset(ctx: ParseContext): FilterPrimitive.Offset {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val dx = ctx.readAttr("dx", ::parseSvgFloat) ?: 0f
    val dy = ctx.readAttr("dy", ::parseSvgFloat) ?: 0f
    return FilterPrimitive.Offset(dx = dx, dy = dy, subregion = subregion, input = input, result = result)
}

/**
 * Parse an `<feMorphology>` primitive (issue #203).
 *
 * `operator`: `"dilate"` → [MorphologyOperator.Dilate]; any other value
 * (absent, `"erode"`, or unrecognised keyword) → [MorphologyOperator.Erode],
 * the SVG §15.21 lacuna.
 *
 * `radius`: parsed by [parseMorphologyRadius]; defaults to `(0, 0)` when
 * absent or unparseable (SVG §15.21 lacuna). Negative values are preserved
 * raw; the render seam's disable-guard rejects ≤ 0 at draw time per §15.21
 * ("a negative or zero value in either direction disables the effect").
 */
private fun parseFeMorphology(ctx: ParseContext): FilterPrimitive.Morphology {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val operator =
        when (ctx.pull.attribute("operator")?.trim()) {
            "dilate" -> MorphologyOperator.Dilate
            else -> MorphologyOperator.Erode
        }
    val (rx, ry) = parseMorphologyRadius(ctx.pull.attribute("radius"))
    return FilterPrimitive.Morphology(
        operator = operator,
        radiusX = rx,
        radiusY = ry,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Tokenise the `radius` attribute of `<feMorphology>` into a `(radiusX, radiusY)` pair.
 *
 * - Absent, empty, or first-token-unparseable → `(0, 0)` (§15.21 lacuna).
 * - 1 valid token `r` → `(r, r)` (symmetric kernel).
 * - 2 valid tokens `rx ry` → `(rx, ry)` (anisotropic kernel).
 * - 3+ tokens → `(0, 0)` (SVG §15.21 "in-error" rule: disables the effect).
 *
 * **Gotcha:** negative values are preserved raw; the caller's render guard
 * (not this parser) enforces the §15.21 disable rule for ≤ 0 radii.
 */
private fun parseMorphologyRadius(raw: String?): Pair<Float, Float> {
    val tokens =
        raw
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.split(Regex("[ ,]+"))
            ?: return Pair(0f, 0f)
    return when (tokens.size) {
        1 -> {
            val r = tokens[0].toFloatOrNull() ?: return Pair(0f, 0f)
            Pair(r, r)
        }

        2 -> {
            val rx = tokens[0].toFloatOrNull() ?: return Pair(0f, 0f)
            val ry = tokens[1].toFloatOrNull() ?: return Pair(0f, 0f)
            Pair(rx, ry)
        }

        else -> {
            Pair(0f, 0f)
        }
    }
}

/**
 * Parse an `<feConvolveMatrix>` primitive (issue #204) per SVG §15.18.
 *
 * Reads `order`, `kernelMatrix`, `divisor`, `bias`, `targetX`/`targetY`,
 * `edgeMode`, and `preserveAlpha`. Any in-error condition (order ≤ 0,
 * `kernelMatrix` length ≠ `orderX × orderY`, explicit `divisor=0`, or
 * `targetX`/`targetY` out of range) sets `inError=true` on the returned node;
 * parsing continues so all fields are populated with best-effort defaults.
 * The renderer then renders the element as transparent (SVG §15.18 in-error
 * semantics — not a pass-through). See [FilterPrimitive.ConvolveMatrix.inError].
 */
private fun parseFeConvolveMatrix(ctx: ParseContext): FilterPrimitive.ConvolveMatrix {
    var inError = false

    // --- order ---
    // parseConvolveOrder already returns (3, 3, true) on any error path, so
    // orderX/orderY are safe to use as-is in subsequent parsing steps.
    val (orderX, orderY, orderInError) = parseConvolveOrder(ctx.pull.attribute("order"))
    if (orderInError) inError = true

    // --- kernelMatrix ---
    val (kernel, kernelInError) =
        parseConvolveKernel(
            ctx.pull.attribute("kernelMatrix"),
            orderX,
            orderY,
        )
    if (kernelInError) inError = true

    // --- divisor ---
    val divisorAttr = ctx.pull.attribute("divisor")
    val divisor = resolveConvolveDivisor(divisorAttr, kernel) { inError = true }

    // --- bias ---
    val bias = ctx.pull.attribute("bias")?.toFloatOrNull() ?: 0f

    // --- targetX / targetY ---
    val targetX = resolveConvolveTarget(ctx.pull.attribute("targetX"), orderX) { inError = true }
    val targetY = resolveConvolveTarget(ctx.pull.attribute("targetY"), orderY) { inError = true }

    // --- edgeMode ---
    val edgeMode =
        when (ctx.pull.attribute("edgeMode")?.trim()) {
            "wrap" -> ConvolveEdgeMode.Wrap
            "none" -> ConvolveEdgeMode.None
            else -> ConvolveEdgeMode.Duplicate
        }

    // --- preserveAlpha ---
    val preserveAlpha = ctx.pull.attribute("preserveAlpha")?.trim() == "true"

    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.ConvolveMatrix(
        orderX = orderX,
        orderY = orderY,
        kernel = kernel.toPersistentList(),
        divisor = divisor,
        bias = bias,
        targetX = targetX,
        targetY = targetY,
        edgeMode = edgeMode,
        preserveAlpha = preserveAlpha,
        inError = inError,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse the `order` attribute of `<feConvolveMatrix>` into `(orderX, orderY, inError)`.
 *
 * - Absent / empty → `(3, 3, false)` (SVG §15.18 lacuna: default order is 3).
 * - 1 positive-integer token `n` → `(n, n, false)` (square kernel).
 * - 2 positive-integer tokens `nx ny` → `(nx, ny, false)` (anisotropic kernel).
 * - Any unparseable token, or either value ≤ 0 → `(3, 3, true)` (in-error).
 * - 3+ tokens → `(3, 3, true)` (in-error: SVG §15.18 disallows extra values).
 *
 * The `(3, 3, true)` fallback on error ensures subsequent parsing steps
 * (`parseConvolveKernel`, `resolveConvolveTarget`) receive a safe, non-zero order.
 */
private fun parseConvolveOrder(raw: String?): Triple<Int, Int, Boolean> {
    val tokens = tokenizeValues(raw)
    if (tokens.isEmpty()) return Triple(3, 3, false)
    return when (tokens.size) {
        1 -> {
            val n = tokens[0].toIntOrNull()
            if (n == null || n <= 0) Triple(3, 3, true) else Triple(n, n, false)
        }

        2 -> {
            val nx = tokens[0].toIntOrNull()
            val ny = tokens[1].toIntOrNull()
            if (nx == null || ny == null || nx <= 0 || ny <= 0) {
                Triple(3, 3, true)
            } else {
                Triple(nx, ny, false)
            }
        }

        else -> {
            Triple(3, 3, true)
        }
    }
}

/**
 * Parse the `kernelMatrix` attribute into `(kernel, inError)`.
 *
 * - Absent / empty → `(emptyList, true)` (in-error: kernelMatrix is required).
 * - Any non-numeric token → `(floats-so-far, true)` (in-error).
 * - `floats.size != orderX * orderY` → `(floats, true)` (in-error: length mismatch).
 * - Correct count of numeric tokens → `(floats, false)`.
 */
private fun parseConvolveKernel(
    raw: String?,
    orderX: Int,
    orderY: Int,
): Pair<List<Float>, Boolean> {
    val tokens = tokenizeValues(raw)
    if (tokens.isEmpty()) return Pair(emptyList(), true)
    val floats = mutableListOf<Float>()
    for (token in tokens) {
        val f = token.toFloatOrNull()
        if (f == null) return Pair(floats, true)
        floats += f
    }
    val expectedSize = orderX * orderY
    return if (floats.size != expectedSize) Pair(floats, true) else Pair(floats, false)
}

/**
 * Resolve the `divisor` attribute per SVG §15.18.
 *
 * - Attr present, parses to 0: calls [onError] (sets `inError`) and returns 1f.
 * - Attr present, parses to non-zero float: returns it.
 * - Attr present but unparseable: treated as absent (falls through to default).
 * - Attr absent: default = `kernel.sum()` if non-zero, else 1f.
 */
private fun resolveConvolveDivisor(
    raw: String?,
    kernel: List<Float>,
    onError: () -> Unit,
): Float {
    if (raw != null) {
        val parsed = raw.toFloatOrNull()
        if (parsed != null) {
            if (parsed == 0f) {
                onError()
                return 1f
            }
            return parsed
        }
        // Present but unparseable — treat as absent and fall through.
    }
    val sum = kernel.sum()
    return if (sum == 0f) 1f else sum
}

/**
 * Resolve a `targetX` or `targetY` value per SVG §15.18.
 *
 * - Attr absent: `floor(order / 2)` (integer division; the kernel centre).
 * - Attr present, in `[0, order-1]`: that value.
 * - Attr present, out of range or unparseable: calls [onError] (sets `inError`),
 *   returns the default.
 */
private fun resolveConvolveTarget(
    raw: String?,
    order: Int,
    onError: () -> Unit,
): Int {
    val default = order / 2
    if (raw == null) return default
    val parsed = raw.toIntOrNull()
    return if (parsed == null || parsed < 0 || parsed >= order) {
        onError()
        default
    } else {
        parsed
    }
}

/** The 5×4 identity RGBA colour matrix, row-major (20 coefficients). */
private val identity20: ImmutableList<Float> =
    persistentListOf(
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
    )

/**
 * Parse an `<feColorMatrix>` primitive. Reads `type` (case-sensitive SVG
 * keyword: `matrix` | `saturate` | `hueRotate` | `luminanceToAlpha`) and
 * `values` (tokens split on `[ ,]+`), producing the matching
 * [ColorMatrixType] variant.
 *
 * Defaults when `type` is absent or unknown: both fall back to the
 * `matrix` lacuna (SVG spec §15.10), then parse `values` as 20 floats; a
 * non-20-length or non-numeric `values` yields the identity matrix. For
 * `saturate` the missing-`values` default is 1f (identity); for
 * `hueRotate` it is 0°. `luminanceToAlpha` ignores `values` entirely.
 *
 * **Gotcha:** an unrecognised `type` keyword (e.g. a future SVG value) is
 * silently treated as `matrix`, NOT as an error and NOT an issue is
 * emitted — the SVG spec §15.10 lacuna value is `matrix`.
 */
private fun parseFeColorMatrix(ctx: ParseContext): FilterPrimitive.ColorMatrix {
    val typeAttr = ctx.pull.attribute("type")?.trim()
    val tokens = tokenizeValues(ctx.pull.attribute("values"))
    val colorMatrixType =
        when (typeAttr) {
            null, "matrix" -> parseColorMatrixTypeMatrix(tokens)

            "saturate" -> ColorMatrixType.Saturate(tokens.firstOrNull()?.toFloatOrNull() ?: 1f)

            "hueRotate" -> ColorMatrixType.HueRotate(tokens.firstOrNull()?.toFloatOrNull() ?: 0f)

            "luminanceToAlpha" -> ColorMatrixType.LuminanceToAlpha

            // Unknown type attr: SVG spec §15.10 says the lacuna value is "matrix",
            // so fall back to parsing values as a 20-float matrix (identity if absent/malformed).
            else -> parseColorMatrixTypeMatrix(tokens)
        }
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.ColorMatrix(colorMatrixType, subregion = subregion, input = input, result = result)
}

private fun tokenizeValues(raw: String?): List<String> = raw?.trim()?.split(Regex("[ ,]+"))?.filter { it.isNotEmpty() } ?: emptyList()

private fun parseColorMatrixTypeMatrix(tokens: List<String>): ColorMatrixType.Matrix {
    if (tokens.size != 20) return ColorMatrixType.Matrix(identity20)
    val floats = tokens.map { it.toFloatOrNull() }
    if (floats.any { it == null }) return ColorMatrixType.Matrix(identity20)
    return ColorMatrixType.Matrix(floats.filterNotNull().toPersistentList())
}

/**
 * Parse an `<feComponentTransfer>` primitive (issue #198). Consumes its own
 * children to the matching END tag (like [parseGradientStops], NOT the generic
 * container-children dispatch), reading each `feFuncR`/`feFuncG`/`feFuncB`/
 * `feFuncA` child into a per-channel [TransferFunction] via
 * [parseTransferFunction]. When a channel is specified more than once, the last
 * assignment wins.
 *
 * Defaults when a `feFunc*` child is absent, or its `type` is missing/unknown:
 * [TransferFunction.Identity] (channel passes through unchanged). Per-type
 * defaults from [parseTransferFunction]:
 * - `linear`: `slope=1`, `intercept=0`.
 * - `gamma`: `amplitude=1`, `exponent=1`, `offset=0`.
 * - `table` / `discrete`: a non-numeric or empty `tableValues` attribute
 *   produces an empty list, which [lutFor] resolves to identity.
 * - Unknown `type` keyword → [TransferFunction.Identity] (SVG §15.11 lacuna).
 */
private fun parseFeComponentTransfer(ctx: ParseContext): FilterPrimitive.ComponentTransfer {
    // Read the element's own attributes BEFORE consuming children — the pull
    // parser moves past the start tag as soon as next() is called.
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    if (ctx.pull.selfClose) {
        return FilterPrimitive.ComponentTransfer(
            r = TransferFunction.Identity,
            g = TransferFunction.Identity,
            b = TransferFunction.Identity,
            a = TransferFunction.Identity,
            subregion = subregion,
            input = input,
            result = result,
        )
    }
    var r: TransferFunction = TransferFunction.Identity
    var g: TransferFunction = TransferFunction.Identity
    var b: TransferFunction = TransferFunction.Identity
    var a: TransferFunction = TransferFunction.Identity
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                when (childName) {
                    "feFuncR" -> {
                        r = parseTransferFunction(ctx)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                    }

                    "feFuncG" -> {
                        g = parseTransferFunction(ctx)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                    }

                    "feFuncB" -> {
                        b = parseTransferFunction(ctx)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                    }

                    "feFuncA" -> {
                        a = parseTransferFunction(ctx)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping unsupported element <$childName> inside <feComponentTransfer>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                    }
                }
            }

            XmlEvent.END -> {
                return FilterPrimitive.ComponentTransfer(r = r, g = g, b = b, a = a, subregion = subregion, input = input, result = result)
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <feComponentTransfer>",
        source = ctx.currentLoc(),
    )
    return FilterPrimitive.ComponentTransfer(r = r, g = g, b = b, a = a, subregion = subregion, input = input, result = result)
}

/**
 * Parse a `feFunc*` element's `type` attribute and associated parameters into
 * a [TransferFunction]. Returns [TransferFunction.Identity] for absent, null,
 * or unrecognised `type` keywords (SVG §15.11 lacuna).
 */
private fun parseTransferFunction(ctx: ParseContext): TransferFunction {
    val type = ctx.pull.attribute("type")?.trim()
    return when (type) {
        "identity" -> {
            TransferFunction.Identity
        }

        "table" -> {
            TransferFunction.Table(parseFeFuncTableValues(ctx))
        }

        "discrete" -> {
            TransferFunction.Discrete(parseFeFuncTableValues(ctx))
        }

        "linear" -> {
            TransferFunction.Linear(
                slope = ctx.pull.attribute("slope")?.toFloatOrNull() ?: 1f,
                intercept = ctx.pull.attribute("intercept")?.toFloatOrNull() ?: 0f,
            )
        }

        "gamma" -> {
            TransferFunction.Gamma(
                amplitude = ctx.pull.attribute("amplitude")?.toFloatOrNull() ?: 1f,
                exponent = ctx.pull.attribute("exponent")?.toFloatOrNull() ?: 1f,
                offset = ctx.pull.attribute("offset")?.toFloatOrNull() ?: 0f,
            )
        }

        else -> {
            TransferFunction.Identity
        }
    }
}

/**
 * Read the `tableValues` attribute from the current `feFunc*` element and
 * tokenize it into a [kotlinx.collections.immutable.PersistentList] of floats.
 * Tokens that fail [String.toFloatOrNull] are dropped; an absent attribute or
 * a fully-invalid string produces an empty list.
 */
private fun parseFeFuncTableValues(ctx: ParseContext): ImmutableList<Float> {
    val raw = ctx.pull.attribute("tableValues") ?: return persistentListOf()
    return tokenizeValues(raw).mapNotNull { it.toFloatOrNull() }.toPersistentList()
}

/**
 * Parse an `<feDropShadow>` primitive.
 * Defaults: dx=2, dy=2, stdDeviation=2, flood-color=black, flood-opacity=1.
 *
 * If `flood-color` is `currentColor` or unparseable, falls back to black
 * (currentColor is unsupported at filter-primitive scope in this subset).
 */
private fun parseFeDropShadow(ctx: ParseContext): FilterPrimitive.DropShadow {
    val dx = ctx.readAttr("dx", ::parseSvgFloat) ?: 2f
    val dy = ctx.readAttr("dy", ::parseSvgFloat) ?: 2f
    val stdDeviation = ctx.readAttr("stdDeviation", ::parseSvgFloat) ?: 2f
    val floodColor = resolveFloodColor(ctx.readAttr("flood-color", ::parseSvgColor))
    val floodOpacity = ctx.readAttr("flood-opacity", ::parseSvgOpacity) ?: 1f
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.DropShadow(
        dx = dx,
        dy = dy,
        stdDeviation = stdDeviation,
        floodColor = floodColor,
        floodOpacity = floodOpacity,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Resolve a parsed [Color] to a [Color.Resolved] for use in a
 * [FilterPrimitive.DropShadow] or [FilterPrimitive.Flood]. `currentColor`
 * and `null` both fall back to opaque black — `currentColor` is unsupported
 * at the filter-primitive scope in this subset.
 */
private fun resolveFloodColor(color: Color?): Color.Resolved =
    when (color) {
        is Color.Resolved -> color
        Color.CurrentColor, null -> Color.Resolved(0f, 0f, 0f, 1f)
    }

/**
 * Parse an `<feFlood>` primitive (issue #202): reads `flood-color` and
 * `flood-opacity`, producing a [FilterPrimitive.Flood] with the resolved colour
 * and opacity kept SEPARATE (the projection folds them together later).
 *
 * `flood-color`: parsed by [resolveFloodColor]; absent → opaque black
 * (SVG default); `currentColor` or `inherit` → opaque black (known limitation).
 * `flood-opacity`: parsed by [parseSvgOpacity] (accepts decimal or `%`, clamps
 * 0..1); absent → 1 (fully opaque, SVG default).
 *
 * Mirrors [parseFeDropShadow] in structure and defaults.
 */
private fun parseFeFlood(ctx: ParseContext): FilterPrimitive.Flood {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val floodColor = resolveFloodColor(ctx.readAttr("flood-color", ::parseSvgColor))
    val floodOpacity = ctx.readAttr("flood-opacity", ::parseSvgOpacity) ?: 1f
    return FilterPrimitive.Flood(
        floodColor = floodColor,
        floodOpacity = floodOpacity,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse an `<feDiffuseLighting>` or `<feSpecularLighting>` primitive
 * (issue #212): the surface/reflection constants, `lighting-color`
 * (absent/`currentColor` → opaque white per SVG §15.22 initial), and
 * exactly one light-source child (`feDistantLight`/`fePointLight`/
 * `feSpotLight`; the FIRST recognised child wins, later ones are
 * skipped). Consumes children to the matching END tag.
 */
private fun parseFeLighting(
    ctx: ParseContext,
    diffuse: Boolean,
): FilterPrimitive {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val surfaceScale = ctx.readAttr("surfaceScale", ::parseSvgFloat) ?: 1f
    val diffuseConstant = ctx.readAttr("diffuseConstant", ::parseSvgFloat) ?: 1f
    val specularConstant = ctx.readAttr("specularConstant", ::parseSvgFloat) ?: 1f
    val specularExponent = ctx.readAttr("specularExponent", ::parseSvgFloat) ?: 1f
    val lightingColor =
        when (val c = ctx.readAttr("lighting-color", ::parseSvgColor)) {
            is Color.Resolved -> c

            // currentColor resolves to the `color` property, whose initial is
            // black; the cascaded value is not visible at filter scope (known
            // limitation, mirrors flood-color).
            Color.CurrentColor -> Color.Resolved(0f, 0f, 0f, 1f)

            // Absent -> the lighting-color initial, white (SVG 15.22).
            null -> Color.Resolved(1f, 1f, 1f, 1f)
        }
    val selfClose = ctx.pull.selfClose
    val light = if (selfClose) null else parseLightSourceChildren(ctx, if (diffuse) "feDiffuseLighting" else "feSpecularLighting")
    return if (diffuse) {
        FilterPrimitive.DiffuseLighting(
            surfaceScale = surfaceScale,
            diffuseConstant = diffuseConstant,
            lightingColor = lightingColor,
            light = light,
            subregion = subregion,
            input = input,
            result = result,
        )
    } else {
        FilterPrimitive.SpecularLighting(
            surfaceScale = surfaceScale,
            specularConstant = specularConstant,
            specularExponent = specularExponent,
            lightingColor = lightingColor,
            light = light,
            subregion = subregion,
            input = input,
            result = result,
        )
    }
}

/**
 * Consume a lighting primitive's children to its matching END, returning
 * the FIRST recognised light source (SVG §15.8.2 — a lighting primitive
 * holds exactly one; extras are skipped silently like unknown children).
 */
private fun parseLightSourceChildren(
    ctx: ParseContext,
    parentName: String,
): LightSource? {
    var light: LightSource? = null
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                val parsed =
                    when (childName) {
                        "feDistantLight" -> {
                            LightSource.Distant(
                                azimuth = ctx.readAttr("azimuth", ::parseSvgFloat) ?: 0f,
                                elevation = ctx.readAttr("elevation", ::parseSvgFloat) ?: 0f,
                            )
                        }

                        "fePointLight" -> {
                            LightSource.Point(
                                x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f,
                                y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f,
                                z = ctx.readAttr("z", ::parseSvgFloat) ?: 0f,
                            )
                        }

                        "feSpotLight" -> {
                            LightSource.Spot(
                                x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f,
                                y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f,
                                z = ctx.readAttr("z", ::parseSvgFloat) ?: 0f,
                                pointsAtX = ctx.readAttr("pointsAtX", ::parseSvgFloat) ?: 0f,
                                pointsAtY = ctx.readAttr("pointsAtY", ::parseSvgFloat) ?: 0f,
                                pointsAtZ = ctx.readAttr("pointsAtZ", ::parseSvgFloat) ?: 0f,
                                specularExponent = ctx.readAttr("specularExponent", ::parseSvgFloat) ?: 1f,
                                limitingConeAngle = ctx.readAttr("limitingConeAngle", ::parseSvgFloat),
                            )
                        }

                        else -> {
                            null
                        }
                    }
                if (parsed != null && light == null) light = parsed
                if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
            }

            XmlEvent.END -> {
                return light
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return light
}

/**
 * Parse an `<feTurbulence>` primitive (issue #213): `baseFrequency` (one
 * or two numbers; a single value mirrors to both axes; negative values
 * disable via 0), `numOctaves`, `seed`, `stitchTiles`, `type`.
 */
private fun parseFeTurbulence(ctx: ParseContext): FilterPrimitive.Turbulence {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val baseFrequency =
        ctx.pull
            .attribute("baseFrequency")
            ?.let(::parseSvgNumberList)
            .orEmpty()
    val fx = baseFrequency.getOrNull(0) ?: 0f
    val fy = baseFrequency.getOrNull(1) ?: fx
    val numOctaves = ctx.readAttr("numOctaves", ::parseSvgFloat)?.toInt() ?: 1
    val seed = ctx.readAttr("seed", ::parseSvgFloat) ?: 0f
    val stitchTiles = ctx.pull.attribute("stitchTiles")?.trim() == "stitch"
    val fractalNoise = ctx.pull.attribute("type")?.trim() == "fractalNoise"
    return FilterPrimitive.Turbulence(
        baseFrequencyX = maxOf(fx, 0f),
        baseFrequencyY = maxOf(fy, 0f),
        numOctaves = numOctaves,
        seed = seed,
        stitchTiles = stitchTiles,
        fractalNoise = fractalNoise,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse an `<feImage>` primitive (issue #214): `href`/`xlink:href` (kept
 * verbatim — fragment refs resolve at projection, raster refs through the
 * asset pass) and `preserveAspectRatio`. A missing href warns and drops
 * the primitive (nothing to draw).
 */
private fun parseFeImage(ctx: ParseContext): FilterPrimitive.Image {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val par = ctx.readAttr("preserveAspectRatio", ::parseSvgPreserveAspectRatio) ?: PreserveAspectRatio.DEFAULT
    val href = ctx.readHrefAttr()
    if (href == null) {
        ctx.recordIssue(
            Severity.Warning,
            "feImage with no href; the primitive renders nothing",
            source = ctx.currentLoc(),
        )
    }
    // A missing href KEEPS the primitive (empty href never resolves, so the
    // projection disables it): a filter whose only primitive is an empty
    // feImage must yield EMPTY output, not pass the element through unfiltered.
    return FilterPrimitive.Image(
        href = href.orEmpty(),
        preserveAspectRatio = par,
        image = ImageRef.Unresolved(href.orEmpty()),
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse an `<feBlend>` primitive (issue #207). Reads `mode` (the shared
 * `mix-blend-mode` keyword set via [parseSvgMixBlendMode]; absent or
 * unrecognised → `normal`, the §15.12 lacuna) and `in2` (same rules as `in`).
 */
private fun parseFeBlend(ctx: ParseContext): FilterPrimitive.Blend {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    val mode = ctx.pull.attribute("mode")?.let { parseSvgMixBlendMode(it) } ?: BlendMode.Normal
    return FilterPrimitive.Blend(mode = mode, input2 = input2, input = input, result = result)
}

/**
 * Parse an `<feComposite>` primitive (issue #208). Reads `operator` (the five
 * Porter-Duff keywords plus `arithmetic`; absent/unrecognised → `over`, the
 * §15.13 lacuna), the `k1`..`k4` arithmetic coefficients (each defaulting to
 * 0), and `in2`.
 */
private fun parseFeComposite(ctx: ParseContext): FilterPrimitive.Composite {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    val operator =
        when (ctx.pull.attribute("operator")?.trim()) {
            "in" -> CompositeOperator.In
            "out" -> CompositeOperator.Out
            "atop" -> CompositeOperator.Atop
            "xor" -> CompositeOperator.Xor
            "arithmetic" -> CompositeOperator.Arithmetic
            else -> CompositeOperator.Over
        }
    return FilterPrimitive.Composite(
        operator = operator,
        k1 = ctx.readAttr("k1", ::parseSvgFloat) ?: 0f,
        k2 = ctx.readAttr("k2", ::parseSvgFloat) ?: 0f,
        k3 = ctx.readAttr("k3", ::parseSvgFloat) ?: 0f,
        k4 = ctx.readAttr("k4", ::parseSvgFloat) ?: 0f,
        input2 = input2,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse an `<feMerge>` primitive (issue #209). Consumes its own `feMergeNode`
 * children to the matching END tag (like [parseFeComponentTransfer]), reading
 * each child's `in` attribute into [FilterPrimitive.Merge.nodeInputs] in
 * document order (bottom-to-top stacking, SVG §15.20). Non-feMergeNode
 * children are skipped with an Info issue.
 */
private fun parseFeMerge(ctx: ParseContext): FilterPrimitive.Merge {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    if (ctx.pull.selfClose) {
        return FilterPrimitive.Merge(nodeInputs = persistentListOf(), input = input, result = result)
    }
    val nodeInputs = mutableListOf<String?>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                if (childName == "feMergeNode") {
                    nodeInputs +=
                        ctx.pull
                            .attribute("in")
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                } else {
                    ctx.recordIssue(
                        Severity.Info,
                        "skipping unsupported element <$childName> inside <feMerge>",
                        source = ctx.currentLoc(),
                    )
                    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(childName)
                }
            }

            XmlEvent.END -> {
                return FilterPrimitive.Merge(
                    nodeInputs = nodeInputs.toPersistentList(),
                    subregion = subregion,
                    input = input,
                    result = result,
                )
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <feMerge>",
        source = ctx.currentLoc(),
    )
    return FilterPrimitive.Merge(nodeInputs = nodeInputs.toPersistentList(), input = input, result = result)
}

/**
 * Parse an `<feDisplacementMap>` primitive (issue #211). Reads `scale`
 * (default 0 — identity displacement), the `xChannelSelector` /
 * `yChannelSelector` keywords (absent/unrecognised → `A`, the §15.15
 * lacuna), and `in2` (the displacement map).
 */
private fun parseFeDisplacementMap(ctx: ParseContext): FilterPrimitive.DisplacementMap {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    return FilterPrimitive.DisplacementMap(
        scale = ctx.readAttr("scale", ::parseSvgFloat) ?: 0f,
        xChannelSelector = parseDisplacementChannel(ctx.pull.attribute("xChannelSelector")),
        yChannelSelector = parseDisplacementChannel(ctx.pull.attribute("yChannelSelector")),
        input2 = input2,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse an `<feTile>` primitive (issue #215): pure graph wiring — `in`,
 * `result`, and the subregion pair (source = the input node's subregion,
 * destination = this node's own) are everything the op needs.
 */
private fun parseFeTile(ctx: ParseContext): FilterPrimitive.Tile {
    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.Tile(subregion = subregion, input = input, result = result)
}

/** Map a channel-selector keyword to [DisplacementChannel]; absent/unknown → A (§15.15 lacuna). */
private fun parseDisplacementChannel(raw: String?): DisplacementChannel =
    when (raw?.trim()) {
        "R" -> DisplacementChannel.R
        "G" -> DisplacementChannel.G
        "B" -> DisplacementChannel.B
        else -> DisplacementChannel.A
    }

// --- references (<use> / <image>) ------------------------------------------

/**
 * Parse `<use>`. A use without any `href`/`xlink:href` cannot
 * reference anything — it is dropped with a warning. The leading
 * `#` of a local reference is stripped; a non-local href is kept
 * verbatim and will warn as unresolved at expansion time.
 *
 * [name] is the element name the dispatch table matched on, used for the
 * end-tag skip and the match key without re-spelling the literal here (#275).
 */
internal fun parseUse(
    ctx: ParseContext,
    name: String,
): SvgUse? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f
    val y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f
    val width = ctx.readAttr("width", ::parseSvgFloat)
    val height = ctx.readAttr("height", ::parseSvgFloat)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    if (rawHref == null) {
        ctx.clearPendingConditional()
        ctx.recordIssue(
            Severity.Warning,
            "<use> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    val node =
        Build.use(
            href = rawHref.removePrefix("#"),
            x = x,
            y = y,
            width = width,
            height = height,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

/**
 * Parse `<image>`. The href stays an [ImageRef.Unresolved] —
 * resolution is the separate [loadAssets] pass. An image without
 * any `href`/`xlink:href` references nothing and is dropped with a
 * warning. Missing `width`/`height` stay null (SVG2 `auto`: the
 * intrinsic size of the resolved image).
 *
 * [name] is the element name the dispatch table matched on, used for the
 * end-tag skip and the match key without re-spelling the literal here (#275).
 */
internal fun parseImage(
    ctx: ParseContext,
    name: String,
): SvgImage? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readAttr("x", ::parseSvgFloat) ?: 0f
    val y = ctx.readAttr("y", ::parseSvgFloat) ?: 0f
    val width = ctx.readAttr("width", ::parseSvgFloat)
    val height = ctx.readAttr("height", ::parseSvgFloat)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    if (rawHref == null) {
        ctx.clearPendingConditional()
        ctx.recordIssue(
            Severity.Warning,
            "<image> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    val node =
        Build.image(
            href = ImageRef.Unresolved(rawHref),
            x = x,
            y = y,
            width = width,
            height = height,
            preserveAspectRatio = preserveAspectRatio,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

// --- gradients -------------------------------------------------------------

internal fun parseLinearGradient(ctx: ParseContext): SvgLinearGradient {
    val x1 = ctx.readLengthAttr("x1")
    val y1 = ctx.readLengthAttr("y1")
    val x2 = ctx.readLengthAttr("x2")
    val y2 = ctx.readLengthAttr("y2")
    val common = readGradientCommonAttrs(ctx)
    val stops = if (ctx.pull.selfClose) emptyList() else parseGradientStops(ctx, "linearGradient")
    val node =
        Build.linearGradient(
            id = common.id,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            gradientUnits = common.units,
            gradientTransform = common.transform,
            spreadMethod = common.spread,
            href = common.href,
            stops = stops.toPersistentList(),
            color = common.color,
        )
    // Commit the conditional-processing attrs captured in readGradientCommonAttrs
    // (issue #176 / STR-2) — gradients skip recordMatchKeyFor, so record here.
    ctx.recordConditionalFor(node.nodeId, common.conditional)
    return node
}

internal fun parseRadialGradient(ctx: ParseContext): SvgRadialGradient {
    val cx = ctx.readLengthAttr("cx")
    val cy = ctx.readLengthAttr("cy")
    val r = ctx.readLengthAttr("r")
    val fx = ctx.readLengthAttr("fx")
    val fy = ctx.readLengthAttr("fy")
    val fr = ctx.readLengthAttr("fr")
    val common = readGradientCommonAttrs(ctx)
    val stops = if (ctx.pull.selfClose) emptyList() else parseGradientStops(ctx, "radialGradient")
    val node =
        Build.radialGradient(
            id = common.id,
            cx = cx,
            cy = cy,
            r = r,
            fx = fx,
            fy = fy,
            fr = fr,
            gradientUnits = common.units,
            gradientTransform = common.transform,
            spreadMethod = common.spread,
            href = common.href,
            stops = stops.toPersistentList(),
            color = common.color,
        )
    // Commit the conditional-processing attrs captured in readGradientCommonAttrs
    // (issue #176 / STR-2) — gradients skip recordMatchKeyFor, so record here.
    ctx.recordConditionalFor(node.nodeId, common.conditional)
    return node
}

// --- patterns --------------------------------------------------------------

/**
 * Parse `<pattern>`. Reads the tile-box geometry (`x`/`y`/`width`/`height`),
 * the two units attributes, `patternTransform`, `href`, and `id`, then
 * collects the tile template children via [ParseContext.parseContainerChildren]
 * (the children-only collector — a pattern is a bare [SvgPattern] leaf, NOT
 * an [com.parsleyj.vektor.core.model.SvgContainer], so the children land in the
 * [SvgPattern.tile] field rather than on a container surface).
 *
 * RED-phase note: the attrs ARE read now (preferred over deferring), so a
 * red test can assert them off the produced node; only the GREEN resolution
 * stays stubbed. Tile children are retained verbatim — tile `<image>` /
 * `<use>` semantics are deferred (see [SvgPattern]).
 */
internal fun parsePattern(ctx: ParseContext): SvgPattern {
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    val patternUnits = ctx.readAttr("patternUnits", ::parseSvgPatternUnits)
    val patternContentUnits = ctx.readAttr("patternContentUnits", ::parseSvgPatternContentUnits)
    val patternTransform = ctx.readAttr("patternTransform", ::parseSvgTransform)
    val href = ctx.readHrefAttr()?.removePrefix("#")
    val id = ctx.readIdAttr()
    val tile: List<SvgNode> = if (ctx.pull.selfClose) emptyList() else ctx.parseContainerChildren("pattern")
    return Build.pattern(
        id = id,
        tile = tile.toPersistentList(),
        x = x,
        y = y,
        width = width,
        height = height,
        patternUnits = patternUnits,
        patternContentUnits = patternContentUnits,
        patternTransform = patternTransform,
        href = href,
    )
}

private class GradientCommonAttrs(
    val id: String?,
    val units: GradientUnits?,
    val transform: Affine?,
    val spread: SpreadMethod?,
    val href: String?,
    val color: Color?,
    val conditional: ConditionalProcessing?,
)

/**
 * The attributes shared by both gradient elements. Unset stays null.
 *
 * Also captures the conditional-processing attrs into the context's pending
 * slot (issue #176 / STR-2) — gradients bypass [ParseContext.readCommonStylable]
 * but the `on-linearGradient` fixture carries `systemLanguage`, so the read must
 * happen here while the START is current. The gradient handler commits the
 * captured value via [ParseContext.recordConditionalFor] once the node is built.
 */
private fun readGradientCommonAttrs(ctx: ParseContext): GradientCommonAttrs =
    GradientCommonAttrs(
        id = ctx.readIdAttr(),
        units = ctx.readAttr("gradientUnits", ::parseSvgGradientUnits),
        transform = ctx.readAttr("gradientTransform", ::parseSvgTransform),
        spread = ctx.readAttr("spreadMethod", ::parseSvgSpreadMethod),
        href = ctx.readHrefAttr()?.removePrefix("#"),
        // Feeds stop-color="currentColor" resolution at the
        // definition site (the cascade rewrites the sentinel).
        color = ctx.readAttr("color", ::parseSvgColor),
        conditional = ctx.readConditionalAttrs(),
    )

/**
 * Read `<stop>` children until the gradient's end tag. Offsets are
 * clamped to `0..1` and made non-decreasing per the SVG stop-list
 * normalization. Non-stop children are skipped with an Info issue.
 */
private fun parseGradientStops(
    ctx: ParseContext,
    parentName: String,
): List<SvgStop> {
    val stops = mutableListOf<SvgStop>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                when (ctx.pull.name) {
                    "stop" -> {
                        stops += parseStop(ctx, floor = stops.lastOrNull()?.offset ?: 0f)
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("stop")
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping unsupported element <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(ctx.pull.name)
                    }
                }
            }

            XmlEvent.END -> {
                return stops
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return stops
}

/**
 * One `<stop>`: offset (number or %), plus stop-color/stop-opacity read from both
 * the presentation attributes and `style=""` and merged via [StopStyleAccumulator]
 * (style wins, but only when it parses). The offset is clamped to `0..1` then
 * raised to [floor], keeping a gradient's stop offsets non-decreasing.
 */
private fun parseStop(
    ctx: ParseContext,
    floor: Float,
): SvgStop {
    val offset = ctx.readAttr("offset", ::parseSvgOpacity) ?: 0f
    val style =
        StopStyleAccumulator(
            color = ctx.readAttr("stop-color", ::parseSvgColor),
            opacity = ctx.readAttr("stop-opacity", ::parseSvgOpacity),
        )
    ctx.pull.attribute("style")?.let { styleRaw ->
        for (decl in parseStyleDeclarations(styleRaw)) {
            style.applyDeclaration(ctx, decl)
        }
    }
    return SvgStop(
        offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
        stopColor = style.resolvedColor(),
        stopOpacity = style.resolvedOpacity(),
    )
}

/**
 * Folds a single `<stop>`'s style across both surfaces, preserving CSS cascade:
 * seeds from the `stop-color`/`stop-opacity` presentation attributes, then lets
 * `style=""` declarations override on top — but only when they parse, so a
 * malformed `style` value keeps the prior (presentation) value rather than
 * clobbering it.
 *
 * Gotcha: unknown style properties on a `<stop>` are silently ignored (no
 * warning). This deliberately diverges from [StyleAttributeReader], which warns
 * on unknown properties — a `<stop>` must NOT, so the asymmetry is load-bearing.
 * Do not "unify" this by routing stops through [StyleAttributeReader]: that would
 * start emitting unknown-property warnings and change the per-stop issue count.
 *
 * Per the house rule (no closure over mutable `var`s), the two folded fields are
 * private members and the per-declaration mutation is confined to this class.
 */
private class StopStyleAccumulator(
    private var color: Color?,
    private var opacity: Float?,
) {
    /** Fold one `style=""` declaration; non-stop properties are ignored. */
    fun applyDeclaration(
        ctx: ParseContext,
        decl: StyleDeclaration,
    ) {
        when (decl.property) {
            "stop-color" -> color = ctx.coerceDecl("stop-color", decl.value, ::parseSvgColor) ?: color
            "stop-opacity" -> opacity = ctx.coerceDecl("stop-opacity", decl.value, ::parseSvgOpacity) ?: opacity
            else -> Unit
        }
    }

    /** Resolved stop color, defaulting to opaque black when unset. */
    fun resolvedColor(): Color = color ?: Color.Resolved(0f, 0f, 0f, 1f)

    /** Resolved stop opacity, defaulting to fully opaque when unset. */
    fun resolvedOpacity(): Float = opacity ?: 1f
}

// --- shapes ----------------------------------------------------------------

internal fun parsePath(
    ctx: ParseContext,
    name: String,
): SvgPath {
    val d = ctx.readPathDataAttr()
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node = Build.path(d = d, style = common.style, transform = common.transform, id = common.id)
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parseCircle(
    ctx: ParseContext,
    name: String,
): SvgCircle {
    val cx = ctx.readCoordAttr("cx", ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr("cy", ViewportAxis.VERTICAL) ?: 0f
    val r = ctx.readCoordAttr("r", ViewportAxis.DIAGONAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node = Build.circle(cx = cx, cy = cy, r = r, style = common.style, transform = common.transform, id = common.id)
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parseRect(
    ctx: ParseContext,
    name: String,
): SvgRect {
    val x = ctx.readCoordAttr("x", ViewportAxis.HORIZONTAL) ?: 0f
    val y = ctx.readCoordAttr("y", ViewportAxis.VERTICAL) ?: 0f
    val width = ctx.readCoordAttr("width", ViewportAxis.HORIZONTAL) ?: 0f
    val height = ctx.readCoordAttr("height", ViewportAxis.VERTICAL) ?: 0f
    ctx.warnIfNegative("width", width)
    ctx.warnIfNegative("height", height)
    val rx = ctx.readCoordAttr("rx", ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr("ry", ViewportAxis.VERTICAL)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node =
        Build.rect(
            x = x,
            y = y,
            width = width,
            height = height,
            rx = rx,
            ry = ry,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parseEllipse(
    ctx: ParseContext,
    name: String,
): SvgEllipse {
    val cx = ctx.readCoordAttr("cx", ViewportAxis.HORIZONTAL) ?: 0f
    val cy = ctx.readCoordAttr("cy", ViewportAxis.VERTICAL) ?: 0f
    // An absent rx/ry stays null = auto: the radius mirrors the other axis at
    // projection time (SVG2 §10.4). Only an explicitly-present negative radius
    // is an authoring error worth warning about — the auto default is legitimate.
    val rx = ctx.readCoordAttr("rx", ViewportAxis.HORIZONTAL)
    val ry = ctx.readCoordAttr("ry", ViewportAxis.VERTICAL)
    rx?.let { ctx.warnIfNegative("rx", it) }
    ry?.let { ctx.warnIfNegative("ry", it) }
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node =
        Build.ellipse(
            cx = cx,
            cy = cy,
            rx = rx,
            ry = ry,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parseLine(
    ctx: ParseContext,
    name: String,
): SvgLine {
    val x1 = ctx.readCoordAttr("x1", ViewportAxis.HORIZONTAL) ?: 0f
    val y1 = ctx.readCoordAttr("y1", ViewportAxis.VERTICAL) ?: 0f
    val x2 = ctx.readCoordAttr("x2", ViewportAxis.HORIZONTAL) ?: 0f
    val y2 = ctx.readCoordAttr("y2", ViewportAxis.VERTICAL) ?: 0f
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node =
        Build.line(
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parsePolygon(
    ctx: ParseContext,
    name: String,
): SvgPolygon {
    val points = readPointsAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node =
        Build.polygon(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

internal fun parsePolyline(
    ctx: ParseContext,
    name: String,
): SvgPolyline {
    val points = readPointsAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(name)
    val node =
        Build.polyline(
            points = points.toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

private fun readPointsAttr(ctx: ParseContext): List<Point> {
    val raw = ctx.pull.attribute("points") ?: return emptyList()
    val parsed = parseSvgPoints(raw)
    if (!parsed.complete) {
        ctx.recordIssue(
            Severity.Warning,
            "malformed points list; rendering the first ${parsed.points.size} point(s)",
            source = ctx.currentLoc(),
        )
    }
    return parsed.points
}

// --- text ------------------------------------------------------------------

/**
 * Parse `<text>`: character data and `<tspan>` children collect
 * into [SvgTextRun]s. `x`/`y`/`dx`/`dy`/`rotate` accept per-character
 * coordinate LISTS per spec (issue #201): the scalar `x`/`y` fields carry
 * the first value (the pen origin), the full lists ride alongside for the
 * flattener's per-character mode. Leading/trailing whitespace of the
 * whole element is trimmed after the default XML collapse.
 *
 * [name] is the element name the dispatch table matched on, used for the
 * child-run scan and the match key without re-spelling the literal here (#275).
 */
internal fun parseText(
    ctx: ParseContext,
    name: String,
): SvgText {
    val xs = ctx.readAttr("x", ::parseSvgNumberList) ?: emptyList()
    val ys = ctx.readAttr("y", ::parseSvgNumberList) ?: emptyList()
    val dxs = ctx.readAttr("dx", ::parseSvgNumberList) ?: emptyList()
    val dys = ctx.readAttr("dy", ::parseSvgNumberList) ?: emptyList()
    val rotate = ctx.readAttr("rotate", ::parseSvgNumberList) ?: emptyList()
    val textLength = ctx.readAttr("textLength", ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute("lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val common = ctx.readCommonStylable()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, name)
    val node =
        Build.text(
            x = xs.firstOrNull() ?: 0f,
            y = ys.firstOrNull() ?: 0f,
            runs = trimRunEdges(runs).toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
            xList = xs.toPersistentList(),
            yList = ys.toPersistentList(),
            dxList = dxs.toPersistentList(),
            dyList = dys.toPersistentList(),
            rotate = rotate.toPersistentList(),
            textLength = textLength,
            lengthAdjust = lengthAdjust,
        )
    ctx.recordMatchKeyFor(node.nodeId, name)
    return node
}

/**
 * Collect [SvgTextRun]s until the matching end tag. Character
 * data goes through the SVG DEFAULT whitespace collapse
 * (newlines dropped, tabs to spaces, runs of spaces folded);
 * `xml:space="preserve"` is not modeled (documented best-effort).
 * Non-tspan child elements are skipped with an Info issue.
 */
private fun parseTextRuns(
    ctx: ParseContext,
    parentName: String,
): List<SvgTextRun> {
    val runs = mutableListOf<SvgTextRun>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                val collapsed = collapseTextWhitespace(ctx.pull.text)
                if (collapsed.isNotBlank()) runs += SvgTextRun.Text(collapsed)
            }

            XmlEvent.START -> {
                when (ctx.pull.name) {
                    "tspan" -> {
                        runs += parseTspan(ctx)
                    }

                    "a" -> {
                        runs += parseInlineAnchor(ctx)
                    }

                    "tref" -> {
                        runs += parseTref(ctx)
                    }

                    "textPath" -> {
                        runs += parseTextPath(ctx)
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) ctx.skipToMatchingEnd(ctx.pull.name)
                    }
                }
            }

            XmlEvent.END -> {
                return runs
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return runs
}

private fun parseTspan(ctx: ParseContext): SvgTextRun.Tspan {
    val xs = ctx.readAttr("x", ::parseSvgNumberList) ?: emptyList()
    val ys = ctx.readAttr("y", ::parseSvgNumberList) ?: emptyList()
    val dxs = ctx.readAttr("dx", ::parseSvgNumberList) ?: emptyList()
    val dys = ctx.readAttr("dy", ::parseSvgNumberList) ?: emptyList()
    val rotate = ctx.readAttr("rotate", ::parseSvgNumberList) ?: emptyList()
    val textLength = ctx.readAttr("textLength", ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute("lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val style = ctx.readStyleAttrs()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, "tspan")
    return SvgTextRun.Tspan(
        x = xs.firstOrNull(),
        y = ys.firstOrNull(),
        dx = dxs.firstOrNull() ?: 0f,
        dy = dys.firstOrNull() ?: 0f,
        runs = runs.toPersistentList(),
        style = style,
        xList = xs.toPersistentList(),
        yList = ys.toPersistentList(),
        dxList = dxs.toPersistentList(),
        dyList = dys.toPersistentList(),
        rotate = rotate.toPersistentList(),
        textLength = textLength,
        lengthAdjust = lengthAdjust,
    )
}

/**
 * Parse a `<tref xlink:href="#id">` element inside `<text>` or `<tspan>`.
 *
 * Reads the pen controls (`x`, `y`, `dx`, `dy`) and style attributes exactly
 * like [parseTspan] does, then reads the `href`/`xlink:href` attribute
 * (stripping the leading `#`). Any children of the `<tref>` are discarded
 * via [ParseContext.skipToMatchingEnd] — `<tref>` has no recognized children
 * in SVG 1.1 and they must NOT leak into the run list.
 */
private fun parseTref(ctx: ParseContext): SvgTextRun.Tref {
    val x = ctx.readAttr("x", ::parseSvgFirstNumber)
    val y = ctx.readAttr("y", ::parseSvgFirstNumber)
    val dx = ctx.readAttr("dx", ::parseSvgFirstNumber) ?: 0f
    val dy = ctx.readAttr("dy", ::parseSvgFirstNumber) ?: 0f
    val style = ctx.readStyleAttrs()
    val href = ctx.readHrefAttr()?.removePrefix("#") ?: ""
    if (!ctx.pull.selfClose) ctx.skipToMatchingEnd("tref")
    return SvgTextRun.Tref(
        href = href,
        x = x,
        y = y,
        dx = dx,
        dy = dy,
        style = style,
    )
}

/**
 * Parse a `<textPath xlink:href="#id" startOffset="...">` element inside
 * `<text>` or `<tspan>`.
 *
 * Reads the `href`/`xlink:href` attribute (stripping the leading `#`),
 * the `startOffset` length (defaulting to `0` when absent; a `%` value
 * resolves against the referenced path's total length at projection time),
 * and the run's style attributes, then recurses into the child content runs.
 * The referenced `<path>` is NOT resolved here — resolution happens during
 * projection, where the document id-map is available; a missing or non-path
 * href causes those child runs to fall back to the straight baseline.
 *
 * `side`, `method`, and `spacing` attributes are read and silently discarded
 * — they have no corresponding model field and their SVG behaviour is not
 * currently supported (the conformance fixtures still graduate; resvg largely
 * ignores them too).
 */
private fun parseTextPath(ctx: ParseContext): SvgTextRun.TextPath {
    val href = ctx.readHrefAttr()?.removePrefix("#") ?: ""
    val startOffset =
        ctx.readAttr("startOffset", ::parseSvgLength) ?: Length(0f, LengthUnit.USER)
    // Consume and ignore: side/method/spacing are not currently supported.
    ctx.pull.attribute("side")
    ctx.pull.attribute("method")
    ctx.pull.attribute("spacing")
    val style = ctx.readStyleAttrs()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, "textPath")
    return SvgTextRun.TextPath(
        href = href,
        startOffset = startOffset,
        runs = runs.toPersistentList(),
        style = style,
    )
}

/**
 * Handles `<a>` appearing inside `<text>` or `<tspan>` — the inline-anchor
 * context defined by SVG. Produces a [SvgTextRun.Tspan] with no pen controls
 * (`x`/`y` null, `dx`/`dy` zero) so it behaves exactly like a styling-only
 * `<tspan>`: presentation attributes fold onto the Tspan's style and children
 * recurse normally via [parseTextRuns].
 *
 * Gotcha: without this arm, [parseTextRuns]'s unknown-element skip would
 * silently drop all text content nested inside an inline `<a>`.
 */
private fun parseInlineAnchor(ctx: ParseContext): SvgTextRun.Tspan {
    // Silently consume href — fully supported, no issue recorded.
    ctx.readHrefAttr()
    val style = ctx.readStyleAttrs()
    val runs = if (ctx.pull.selfClose) emptyList() else parseTextRuns(ctx, "a")
    return SvgTextRun.Tspan(
        x = null,
        y = null,
        dx = 0f,
        dy = 0f,
        runs = runs.toPersistentList(),
        style = style,
    )
}

/** SVG default whitespace handling: drop newlines, tab→space, fold space runs. */
private fun collapseTextWhitespace(raw: String): String =
    raw
        .replace("\n", "")
        .replace("\r", "")
        .replace('\t', ' ')
        .replace(Regex(" {2,}"), " ")

/** Trim the WHOLE element's leading/trailing space (first/last literal run). */
private fun trimRunEdges(runs: List<SvgTextRun>): List<SvgTextRun> {
    if (runs.isEmpty()) return runs
    val out = runs.toMutableList()
    when (val first = out.first()) {
        is SvgTextRun.Text -> {
            val trimmed = first.content.trimStart()
            if (trimmed.isEmpty()) out.removeAt(0) else out[0] = SvgTextRun.Text(trimmed)
        }

        is SvgTextRun.Tspan -> {
            Unit
        }

        // A tref carries no literal edge whitespace of its own (its content
        // is the referenced target's, pulled at flatten time), so nothing to
        // trim here — same as Tspan.
        is SvgTextRun.Tref -> {
            Unit
        }

        // A textPath has no literal edge whitespace of its own — its character
        // data lives in nested child runs laid along the path, not at the
        // element edge — so nothing to trim here, same as Tspan/Tref.
        is SvgTextRun.TextPath -> {
            Unit
        }
    }
    if (out.isEmpty()) return out
    when (val last = out.last()) {
        is SvgTextRun.Text -> {
            val trimmed = last.content.trimEnd()
            if (trimmed.isEmpty()) {
                out.removeAt(out.lastIndex)
            } else {
                out[out.lastIndex] = SvgTextRun.Text(trimmed)
            }
        }

        is SvgTextRun.Tspan -> {
            Unit
        }

        // A tref carries no literal edge whitespace of its own (its content
        // is the referenced target's, pulled at flatten time), so nothing to
        // trim here — same as Tspan.
        is SvgTextRun.Tref -> {
            Unit
        }

        // A textPath has no literal edge whitespace of its own — its character
        // data lives in nested child runs laid along the path, not at the
        // element edge — so nothing to trim here, same as Tspan/Tref.
        is SvgTextRun.TextPath -> {
            Unit
        }
    }
    return out
}

// --- document metadata (<title> / <desc> / <metadata>) ---------------------

/**
 * `<title>`. Reads `id` BEFORE the text content (the content read advances
 * the cursor past the START), preserving the old arm's ordering literally —
 * which is why it is its own handler rather than an inlined lambda.
 */
internal fun parseTitle(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.title(parseTextContent(ctx, "title"), id = id)
}

/**
 * `<desc>`. Reads `id` BEFORE the text content, mirroring [parseTitle].
 */
internal fun parseDesc(ctx: ParseContext): SvgNode {
    val id = ctx.readIdAttr()
    return Build.desc(parseTextContent(ctx, "desc"), id = id)
}

/**
 * Collect the text content of the current (non-self-closing)
 * element until its matching end tag, skipping any nested markup,
 * and trim surrounding whitespace. Used for `<title>`/`<desc>`.
 */
private fun parseTextContent(
    ctx: ParseContext,
    startName: String,
): String {
    if (ctx.pull.selfClose) return ""
    val sb = StringBuilder()
    var depth = 1
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                sb.append(ctx.pull.text)
            }

            XmlEvent.START -> {
                if (!ctx.pull.selfClose) depth++
            }

            XmlEvent.END -> {
                depth--
                if (depth == 0) return sb.toString().trim()
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$startName>",
        source = ctx.currentLoc(),
    )
    return sb.toString().trim()
}

/**
 * Handle a `<style>` block according to the active [com.parsleyj.vektor.parser.CssPolicy].
 *
 * Deliberately NOT in [elementHandlersList] — [ParseContext.parseStartTag]
 * checks for `"style"` before the table lookup so [com.parsleyj.vektor.parser.CssPolicy.None]
 * emits the standard "skipping unsupported element" Info issue (identical to
 * the pre-CSS behaviour) without the table registering a separate entry.
 *
 * Under [com.parsleyj.vektor.parser.CssPolicy.Inline]: collects the block's
 * text/CDATA content, parses it into [CssRule]s, and appends them to
 * [ParseContext.cssRules] with source-order indices that are globally monotone
 * across all `<style>` blocks in document order.
 *
 * Under [com.parsleyj.vektor.parser.CssPolicy.None]: records an Info issue
 * and drops the block, producing output byte-identical to the pre-CSS parser.
 */
internal fun handleStyle(ctx: ParseContext): List<SvgNode> =
    when (ctx.css) {
        CssPolicy.None -> {
            ctx.handleUnknownStart()
        }

        CssPolicy.Inline -> {
            val typeAttr = ctx.pull.attribute("type")
            val text = parseTextContent(ctx, "style")
            if (!isCssStyleType(typeAttr)) {
                // Non-CSS MIME type — drop without parsing, no issue recorded.
                emptyList()
            } else {
                val startOrder = ctx.peekCssSourceOrder()
                val rules = parseStyleSheet(text, startOrder)
                ctx.advanceCssSourceOrder(rules.size)
                ctx.cssRules.addAll(rules)
                emptyList()
            }
        }
    }

/**
 * Returns `true` when a `<style>` element's `type` attribute designates a CSS
 * stylesheet and so its content should be parsed as author CSS.
 *
 * SVG/HTML treat an absent `type`, an empty/blank `type`, and `text/css`
 * (case-insensitively, ignoring surrounding whitespace) as CSS; any other
 * MIME type (e.g. `text/vnd.example`, `not-a-css`) marks a non-CSS
 * stylesheet that must be dropped without parsing.
 */
private fun isCssStyleType(type: String?): Boolean {
    if (type == null) return true
    val trimmed = type.trim()
    return trimmed.isEmpty() || trimmed.equals("text/css", ignoreCase = true)
}

/**
 * Capture the inner XML of `<metadata>` verbatim: slice the raw
 * source between the end of the start tag and the start of the
 * matching end tag (no re-serialization, no entity decoding).
 *
 * [name] is the element name the dispatch table matched on, used to skip to
 * the matching end tag without re-spelling the literal here (#275).
 */
internal fun parseMetadata(
    ctx: ParseContext,
    name: String,
): SvgMetadata {
    val id = ctx.readIdAttr()
    if (ctx.pull.selfClose) return Build.metadata("", id = id)
    val contentStart = ctx.pull.scanOffset
    ctx.skipToMatchingEnd(name)
    // On EOF, eventOffset sits at end-of-input — the capture
    // degrades to "everything that was there".
    return Build.metadata(ctx.xml.substring(contentStart, ctx.pull.eventOffset), id = id)
}

// --- shared viewport attribute readers -------------------------------------

/**
 * Read the optional `viewBox` of the current viewport element
 * (`<svg>`/`<symbol>`). Routes through [ParseContext.readAttr]: a
 * malformed value warns (canonical "treating as unset" phrasing) and
 * `inherit` unsets without warning, so the element falls back to no
 * explicit view box.
 */
private fun readViewBoxAttr(ctx: ParseContext): Rect? = ctx.readAttr("viewBox", ::parseSvgViewBox)

/**
 * Read the `preserveAspectRatio` of the current viewport element
 * (`<svg>`/`<symbol>`/`<image>`). Routes through [ParseContext.readAttr]:
 * a malformed value warns (canonical "treating as unset" phrasing) and
 * `inherit` unsets without warning. Absent or unset values fall back to
 * [PreserveAspectRatio.DEFAULT].
 */
private fun readPreserveAspectRatioAttr(ctx: ParseContext): PreserveAspectRatio =
    ctx.readAttr("preserveAspectRatio", ::parseSvgPreserveAspectRatio) ?: PreserveAspectRatio.DEFAULT
