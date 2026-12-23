package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.ConditionalProcessing
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FRAGMENT_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgGradientUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPatternContentUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPatternUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgSpreadMethod
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleDeclaration
import com.parsleyj.vektor.parser.internal.inbound.svg.css.parseStyleDeclarations
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

private const val STOP_ELEMENT = "stop"
private const val STOP_COLOR_PROPERTY = "stop-color"
private const val STOP_OPACITY_PROPERTY = "stop-opacity"
private const val SOLID_COLOR_PROPERTY = "solid-color"
private const val SOLID_OPACITY_PROPERTY = "solid-opacity"

// Paint-server handlers (split from ElementHandlers.kt): the definitional
// elements resolved through `url(#id)` — `<linearGradient>`, `<radialGradient>`
// and their `<stop>` children, `<pattern>`, and `<solidColor>`.

internal fun parseLinearGradient(ctx: ParseContext): SvgLinearGradient {
    val x1 = ctx.readLengthAttr("x1")
    val y1 = ctx.readLengthAttr("y1")
    val x2 = ctx.readLengthAttr("x2")
    val y2 = ctx.readLengthAttr("y2")
    val common = readGradientCommonAttrs(ctx)
    val stops =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseGradientStops(ctx, "linearGradient")
        }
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
    // — gradients skip ParseContext.record, so record here.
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
    val stops =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseGradientStops(ctx, "radialGradient")
        }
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
    // — gradients skip ParseContext.record, so record here.
    ctx.recordConditionalFor(node.nodeId, common.conditional)
    return node
}

/**
 * Parse `<pattern>`. Reads the tile-box geometry (`x`/`y`/`width`/`height`),
 * the two units attributes, `patternTransform`, `href`, and `id`, then
 * collects the tile template children via [ParseContext.parseContainerChildren]
 * (the children-only collector — a pattern is a bare [SvgPattern] leaf, NOT
 * an [com.parsleyj.vektor.core.model.SvgContainer], so the children land in the
 * [SvgPattern.tile] field rather than on a container surface).
 *
 * Every attribute is read onto the node even where resolution does not yet
 * consume it, so the parsed model is complete and assertable. Tile children
 * are retained verbatim — tile `<image>` / `<use>` semantics are deferred
 * (see [SvgPattern]).
 */
internal fun parsePattern(ctx: ParseContext): SvgPattern {
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    val patternUnits = ctx.readAttr("patternUnits", ::parseSvgPatternUnits)
    val patternContentUnits = ctx.readAttr("patternContentUnits", ::parseSvgPatternContentUnits)
    val patternTransform = ctx.readAttr("patternTransform", ::parseSvgTransform)
    val href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX)
    val id = ctx.readIdAttr()
    val tile: List<SvgNode> =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            ctx.parseContainerChildren("pattern")
        }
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
 * Also captures the conditional-processing attrs into the returned value
 * — gradients bypass [ParseContext.readCommonStylable]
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
        href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX),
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
                    STOP_ELEMENT -> {
                        stops += parseStop(ctx, floor = stops.lastOrNull()?.offset ?: 0f)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(STOP_ELEMENT)
                        }
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping unsupported element <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(ctx.pull.name)
                        }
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
            color = ctx.readAttr(STOP_COLOR_PROPERTY, ::parseSvgColor),
            opacity = ctx.readAttr(STOP_OPACITY_PROPERTY, ::parseSvgOpacity),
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
            STOP_COLOR_PROPERTY -> color = ctx.coerceDecl(STOP_COLOR_PROPERTY, decl.value, ::parseSvgColor) ?: color
            STOP_OPACITY_PROPERTY -> opacity = ctx.coerceDecl(STOP_OPACITY_PROPERTY, decl.value, ::parseSvgOpacity) ?: opacity
            else -> Unit
        }
    }

    /** Resolved stop color, defaulting to opaque black when unset. */
    fun resolvedColor(): Color = color ?: Color.Resolved(0f, 0f, 0f, 1f)

    /** Resolved stop opacity, defaulting to fully opaque when unset. */
    fun resolvedOpacity(): Float = opacity ?: 1f
}

/**
 * Parse `<solidColor>`. Definitional paint server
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
 * the matching end tag without re-spelling the literal here.
 */
internal fun parseSolidColor(
    ctx: ParseContext,
    name: String,
): SvgSolidColor {
    val id = ctx.readIdAttr()
    val acc =
        SolidColorStyleAccumulator(
            color = ctx.readAttr(SOLID_COLOR_PROPERTY, ::parseSvgColor),
            opacity = ctx.readAttr(SOLID_OPACITY_PROPERTY, ::parseSvgOpacity),
        )
    ctx.pull.attribute("style")?.let { styleRaw ->
        for (decl in parseStyleDeclarations(styleRaw)) {
            acc.applyDeclaration(ctx, decl)
        }
    }
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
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
            SOLID_COLOR_PROPERTY -> color = ctx.coerceDecl(SOLID_COLOR_PROPERTY, decl.value, ::parseSvgColor) ?: color
            SOLID_OPACITY_PROPERTY -> opacity = ctx.coerceDecl(SOLID_OPACITY_PROPERTY, decl.value, ::parseSvgOpacity) ?: opacity
            else -> Unit
        }
    }

    /** Resolved solid color, defaulting to opaque black when unset. */
    fun resolvedColor(): Color = color ?: Color.Resolved(0f, 0f, 0f, 1f)

    /** Resolved solid opacity, defaulting to fully opaque when unset. */
    fun resolvedOpacity(): Float = opacity ?: 1f
}
