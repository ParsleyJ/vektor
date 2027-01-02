package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.SVG_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.toUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.css.withSizeOf
import com.parsleyj.vektor.document.viewportG
import kotlinx.collections.immutable.PersistentList

/** Reserve the drawing levels used by the viewport fit and clip. */
private const val NESTED_SVG_DRAW_LEVELS = 2

// Container handlers (split from ElementHandlers.kt): the grouping and
// viewport-establishing elements — root/nested `<svg>`, `<g>`, `<a>`,
// `<switch>`, `<defs>`, `<symbol>` — plus the nested-`<svg>` lowering helpers.

/**
 * Nested (non-root) `<svg>`: establishes a new
 * viewport — a coordinate system at (`x`,`y`) of size (`width`,`height`),
 * its `viewBox` mapped in via `preserveAspectRatio`, contents clipped to
 * the viewport unless `overflow:visible`.
 *
 * The [SvgG] carries `transform · translate(x,y)`, the frame and the
 * authored children. Projection applies the fit and clip.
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
    val originX = ctx.readCoordAttr(name = "x", axis = ViewportAxis.HORIZONTAL) ?: 0f
    val originY = ctx.readCoordAttr(name = "y", axis = ViewportAxis.VERTICAL) ?: 0f
    val authoredWidth = ctx.readCoordAttr(name = "width", axis = ViewportAxis.HORIZONTAL)
    val authoredHeight = ctx.readCoordAttr(name = "height", axis = ViewportAxis.VERTICAL)
    val viewBox = readViewBoxAttr(ctx = ctx)
    val par = readPreserveAspectRatioAttr(ctx = ctx)
    val width = authoredWidth ?: parent?.width
    val height = authoredHeight ?: parent?.height
    val sizeAuthored = authoredWidth != null || authoredHeight != null
    val disabled = sizeAuthored && listOfNotNull(width, height).any { it <= 0f }
    val viewport =
        if (width != null && height != null && width > 0f && height > 0f) {
            Size(width = width, height = height)
        } else {
            null
        }
    // Children resolve their own percentages against THIS viewport: the
    // viewBox when present, else the resolved size, else the parent's.
    val childViewport = viewBox?.let { Size(width = it.width, height = it.height) } ?: viewport
    childViewport?.let(block = ctx::pushViewport)
    val wrapper =
        ctx.descend(levels = NESTED_SVG_DRAW_LEVELS) {
            ctx.parseContainer(name = SVG_ELEMENT) { children, common ->
                buildNestedSvgWrapper(
                    children = children,
                    common = common,
                    originX = originX,
                    originY = originY,
                    viewport =
                        viewport?.let {
                            NestedSvgViewport(
                                size = it,
                                viewBox = viewBox,
                                preserveAspectRatio = par,
                                sizeAuthored = sizeAuthored,
                            )
                        },
                )
            }
        }
    childViewport?.let { ctx.popViewport() }
    return if (disabled) {
        emptyList()
    } else {
        listOf(element = wrapper)
    }
}

/**
 * Assemble one group carrying the nested `<svg>` frame and its children.
 */
private fun buildNestedSvgWrapper(
    children: PersistentList<SvgNode>,
    common: StylableAttrs,
    originX: Float,
    originY: Float,
    viewport: NestedSvgViewport?,
): SvgG =
    Build.viewportG(
        children = children,
        style = common.style,
        transform = common.transform * Affine.translate(tx = originX, ty = originY),
        id = common.id,
        viewport = viewport,
    )

/**
 * The [length], already measured with the font size, in user units; `null` for a percentage, which has no
 * viewport to measure around the root.
 */
private fun inUserUnits(length: Length?): Float? =
    if (length == null || length.unit == LengthUnit.PERCENT) {
        null
    } else {
        length.toUserUnits { DEFAULT_FONT_SIZE }
    }

/**
 * The document-root `<svg>`. Called directly from `SvgParser.parse()`, NOT
 * via the dispatch table (the `"svg"` table key is [parseNestedSvg]).
 *
 * Seeds the parse-time viewport stack for percentage
 * resolution inside the document: the `viewBox` size when present, else
 * the root's absolute `width`/`height` (percentages on the root itself
 * have no parent viewport and yield no seed). The size of the root goes to
 * [ParseContext.media] too, for media conditions.
 */
internal fun parseSvg(ctx: ParseContext): SvgSvg {
    // pull.event = START, pull.name = "svg".
    // Element-specific reads run BEFORE the common triple (parseContainer)
    // to keep warning ordering unchanged.
    val viewBox = readViewBoxAttr(ctx = ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx = ctx)
    // `em` stays in the model, as it was written; only its viewport is measured here.
    val width = ctx.readAttr(name = "width", parse = ::parseSvgLength)
    val height = ctx.readAttr(name = "height", parse = ::parseSvgLength)
    val ownWidth = inUserUnits(length = width?.let(block = ctx::measuredWithFont))
    val ownHeight = inUserUnits(length = height?.let(block = ctx::measuredWithFont))
    val rootViewport = rootViewportSize(viewBox = viewBox, width = ownWidth, height = ownHeight)
    rootViewport?.let(block = ctx::pushViewport)
    ctx.media = ctx.media?.withSizeOf(viewBox = viewBox, width = ownWidth, height = ownHeight)
    val svg =
        ctx.parseContainer(name = SVG_ELEMENT) { children, common ->
            Build.svg(
                viewBox = viewBox,
                children = children,
                preserveAspectRatio = preserveAspectRatio,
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
 * when present, else its non-percent [width]/[height] pair, else `null`
 * (no viewport established — percentages inside stay unresolvable).
 */
private fun rootViewportSize(
    viewBox: Rect?,
    width: Float?,
    height: Float?,
): Size? {
    if (viewBox != null) {
        return Size(width = viewBox.width, height = viewBox.height)
    }
    if (width == null || height == null || width <= 0f || height <= 0f) {
        return null
    }
    return Size(width = width, height = height)
}

internal fun parseG(ctx: ParseContext): SvgG =
    ctx.parseContainer(name = "g") { children, common ->
        Build.g(children = children, style = common.style, transform = common.transform, id = common.id)
    }

/**
 * Parses `<a>` identically to `<g>`: the element is a transparent hyperlink
 * wrapper with no visual distinction from a grouping container. Produces a plain
 * [SvgG] so presentation attributes cascade to children and `transform` applies,
 * but no clip is established and no new node type is introduced.
 *
 * `href`/`xlink:href` is read and retained on the produced [SvgG.href]
 * so downstream projection/activation can surface it. Unlike
 * [parseUse] and [parseImage], a missing href is NOT an error and no issue is
 * recorded; the element is always well-formed.
 */
internal fun parseAnchor(ctx: ParseContext): SvgG {
    // <a> is a supported element; no issue is recorded for a present or
    // absent href (contrast with <use>/<image> which warn on a MISSING href).
    val href = ctx.readHrefAttr()
    return ctx.parseContainer(name = ANCHOR_ELEMENT) { children, common ->
        Build.g(children = children, style = common.style, transform = common.transform, id = common.id, href = href)
    }
}

/**
 * Parse `<switch>` (ADR-0012). Produces a transparent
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
        ctx.parseContainer(name = "switch") { children, common ->
            Build.g(children = children, style = common.style, transform = common.transform, id = common.id)
        }
    ctx.markSwitchGroup(nodeId = group.nodeId)
    return group
}

internal fun parseDefs(ctx: ParseContext): SvgDefs =
    ctx.parseContainer(name = "defs") { children, common ->
        Build.defs(children = children, style = common.style, transform = common.transform, id = common.id)
    }

internal fun parseSymbol(ctx: ParseContext): SvgSymbol {
    val viewBox = readViewBoxAttr(ctx = ctx)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx = ctx)
    // `overflow` is a normal presentation attribute: parseContainer's common
    // style reader picks it up into common.style.overflow via the styleProp
    // registration, and ExpandUses reads style.overflow at viewport synthesis.
    // Only explicit `overflow:visible` suppresses the clip; auto/scroll/unset clip.
    //
    // Percentages in the content measure the viewBox. Without one they would measure
    // the size that each `<use>` gives, which is not known here: they measure the viewport
    // around the `<symbol>`.
    viewBox?.let { ctx.pushViewport(size = Size(width = it.width, height = it.height)) }
    val symbol =
        ctx.parseContainer(name = "symbol") { children, common ->
            Build.symbol(
                children = children,
                viewBox = viewBox,
                preserveAspectRatio = preserveAspectRatio,
                style = common.style,
                transform = common.transform,
                id = common.id,
            )
        }
    viewBox?.let { ctx.popViewport() }
    return symbol
}
