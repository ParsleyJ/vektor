package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SCALE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.SVG_ELEMENT
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf

private const val NESTED_VIEWPORT_CLIP_ID_PREFIX = "__vektor-nested-svg-viewport-"

/** The most groups [buildNestedSvgWrapper] puts between a nested `<svg>` and its children. */
private const val NESTED_SVG_INNER_LEVELS = 2

// Container handlers (split from ElementHandlers.kt): the grouping and
// viewport-establishing elements — root/nested `<svg>`, `<g>`, `<a>`,
// `<switch>`, `<defs>`, `<symbol>` — plus the nested-`<svg>` lowering helpers.

/**
 * Nested (non-root) `<svg>`: establishes a new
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
    val xAttr = ctx.readLengthAttr("x", parent?.width)
    val yAttr = ctx.readLengthAttr("y", parent?.height)
    val widthAttr = ctx.readLengthAttr("width", parent?.width)
    val heightAttr = ctx.readLengthAttr("height", parent?.height)
    val viewBox = readViewBoxAttr(ctx)
    val par = readPreserveAspectRatioAttr(ctx)
    val originX = resolveViewportLength(xAttr, parent?.width) ?: 0f
    val originY = resolveViewportLength(yAttr, parent?.height) ?: 0f
    val width = resolveViewportLength(widthAttr, parent?.width) ?: parent?.width
    val height = resolveViewportLength(heightAttr, parent?.height) ?: parent?.height
    val sizeAuthored = widthAttr != null || heightAttr != null
    val disabled = sizeAuthored && (width == null || height == null || width <= 0f || height <= 0f)
    val viewport =
        if (width != null && height != null && width > 0f && height > 0f) {
            Size(width, height)
        } else {
            null
        }
    // Children resolve their own percentages against THIS viewport: the
    // viewBox when present, else the resolved size, else the parent's.
    val childViewport = viewBox?.let { Size(it.width, it.height) } ?: viewport
    childViewport?.let(ctx::pushViewport)
    val wrapper =
        ctx.descend(NESTED_SVG_INNER_LEVELS) {
            ctx.parseContainer(SVG_ELEMENT) { children, common ->
                buildNestedSvgWrapper(
                    children = children,
                    common = common,
                    originX = originX,
                    originY = originY,
                    fit =
                        if (viewBox != null && viewport != null) {
                            viewBoxFit(viewBox, viewport, par)
                        } else {
                            Affine.identity()
                        },
                    viewport = viewport?.let { NestedSvgViewport(it, viewBox, par, sizeAuthored) },
                )
            }
        }
    childViewport?.let { ctx.popViewport() }
    return if (disabled) {
        emptyList()
    } else {
        listOf(wrapper)
    }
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
 * The clip is suppressed when the size was not authored (no authored size,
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
    viewport: NestedSvgViewport?,
): SvgG {
    val inner = Build.g(children, transform = fit)
    val outerTransform = common.transform * Affine.translate(originX, originY)
    // overflow:auto behaves as VISIBLE on SVG viewport elements (SVG 2
    // §14.3.3; resvg structure/svg/nested-svg-with-overflow-auto agrees) —
    // only the unset default / hidden / scroll clip.
    val overflowClips = common.style.overflow != Overflow.VISIBLE && common.style.overflow != Overflow.AUTO
    if (viewport == null || !viewport.sizeAuthored || !overflowClips) {
        return Build.viewportG(
            persistentListOf(inner),
            style = common.style,
            transform = outerTransform,
            id = common.id,
            viewport = viewport,
        )
    }
    val clipRect = Build.rect(x = 0f, y = 0f, width = viewport.size.width, height = viewport.size.height)
    val clipId = "$NESTED_VIEWPORT_CLIP_ID_PREFIX${clipRect.nodeId}"
    val clipNode = Build.clipPath(children = persistentListOf(clipRect), id = clipId)
    val viewportG =
        Build.g(
            persistentListOf(clipNode, inner),
            style = Style(clipPath = ClipPathValue.Ref(clipId)),
        )
    return Build.viewportG(
        persistentListOf(viewportG),
        style = common.style,
        transform = outerTransform,
        id = common.id,
        viewport = viewport,
    )
}

/**
 * Resolve a nested-`<svg>` geometry [length] against one axis of the
 * parent viewport: `%` scales [parentRef] (`null` ref → unresolvable →
 * `null`); user units and `px` pass through; physical units resolve at
 * 96 dpi; font-relative units use the 16px parse-time default (the same
 * trade as the other parse-time resolution sites).
 */
private fun resolveViewportLength(
    length: Length?,
    parentRef: Float?,
): Float? {
    if (length == null) {
        return null
    }
    if (length.unit == LengthUnit.PERCENT) {
        val ref = parentRef ?: return null
        return length.value / PERCENT_SCALE * ref
    }
    return length.resolve(LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE))
}

/**
 * The document-root `<svg>`. Called directly from `SvgParser.parse()`, NOT
 * via the dispatch table (the `"svg"` table key is [parseNestedSvg]).
 *
 * Seeds the parse-time viewport stack for percentage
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
        ctx.parseContainer(SVG_ELEMENT) { children, common ->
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
 * (no viewport established — percentages inside stay unresolvable).
 */
private fun rootViewportSize(
    viewBox: Rect?,
    width: Length?,
    height: Length?,
): Size? {
    if (viewBox != null) {
        return Size(viewBox.width, viewBox.height)
    }
    val w =
        width
            ?.let {
                if (it.unit != LengthUnit.PERCENT) {
                    it
                } else {
                    null
                }
            }?.resolve(LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE))
    val h =
        height
            ?.let {
                if (it.unit != LengthUnit.PERCENT) {
                    it
                } else {
                    null
                }
            }?.resolve(LengthContext(viewportRefLength = 0f, fontSize = DEFAULT_FONT_SIZE))
    if (w == null || h == null || w <= 0f || h <= 0f) {
        return null
    }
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
 * `href`/`xlink:href` is read and retained on the produced [SvgG.href]
 * so downstream projection/activation can surface it. Unlike
 * [parseUse] and [parseImage], a missing href is NOT an error and no issue is
 * recorded; the element is always well-formed.
 */
internal fun parseAnchor(ctx: ParseContext): SvgG {
    // <a> is a supported element; no issue is recorded for a present or
    // absent href (contrast with <use>/<image> which warn on a MISSING href).
    val href = ctx.readHrefAttr()
    return ctx.parseContainer(ANCHOR_ELEMENT) { children, common ->
        Build.g(children, common.style, common.transform, common.id, href)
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
