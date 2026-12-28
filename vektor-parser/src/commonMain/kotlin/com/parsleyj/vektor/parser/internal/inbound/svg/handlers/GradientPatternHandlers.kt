package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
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
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FRAGMENT_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.INHERIT_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgGradientUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPatternContentUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPatternUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPreserveAspectRatio
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgSpreadMethod
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleDeclaration
import com.parsleyj.vektor.parser.internal.inbound.svg.css.clearsProperty
import com.parsleyj.vektor.parser.internal.inbound.svg.finishTile
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

private const val STOP_ELEMENT = "stop"
private const val PATTERN_ELEMENT = "pattern"
private const val STOP_COLOR_PROPERTY = "stop-color"
private const val STOP_OPACITY_PROPERTY = "stop-opacity"
private const val SOLID_COLOR_PROPERTY = "solid-color"
private const val SOLID_OPACITY_PROPERTY = "solid-opacity"

/** The initial `stop-color`, `solid-color` and `flood-color`. */
internal val OPAQUE_BLACK: Color.Resolved = Color.Resolved(0f, 0f, 0f, 1f)
private val INITIAL_STOP = SvgStop(offset = 0f, stopColor = OPAQUE_BLACK)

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
            parseGradientStops(ctx, "linearGradient", common.inheritedStop)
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
            colorInterpolation = common.colorInterpolation,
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
            parseGradientStops(ctx, "radialGradient", common.inheritedStop)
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
            colorInterpolation = common.colorInterpolation,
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
 * [SvgPattern.tile] field rather than on a container surface). [finishTile]
 * then applies style sheet rules, `data-*` and conditional attributes to them.
 *
 * The processed children form the tile template. Image assets are resolved
 * during loading and `<use>` references during projection (see [SvgPattern]).
 */
internal fun parsePattern(ctx: ParseContext): SvgPattern {
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    val patternUnits = ctx.readAttr("patternUnits", ::parseSvgPatternUnits)
    val patternContentUnits = ctx.readAttr("patternContentUnits", ::parseSvgPatternContentUnits)
    val patternTransform = ctx.readAttr("patternTransform", ::parseSvgTransform)
    val viewBox = readPatternViewBox(ctx)
    val preserveAspectRatio = ctx.readAttr("preserveAspectRatio", ::parseSvgPreserveAspectRatio)
    val href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX)
    val common = ctx.readCommonStylable()
    val tile: List<SvgNode> =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            ctx.parseContainerChildren { children, hasChildElements ->
                finishTile(ctx, children, hasChildElements)
            }
        }
    val pattern =
        Build.pattern(
            id = common.id,
            tile = tile.toPersistentList(),
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
            href = href,
            transform = common.transform,
            style = common.style,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
        )
    ctx.record(pattern.nodeId, PATTERN_ELEMENT, common)
    return pattern
}

private class GradientCommonAttrs(
    val id: String?,
    val units: GradientUnits?,
    val transform: Affine?,
    val spread: SpreadMethod?,
    val href: String?,
    val color: Color?,
    /** Its colour and opacity are the gradient's own, which a stop takes by `inherit`. */
    val inheritedStop: SvgStop,
    val colorInterpolation: ColorInterpolation?,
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
private fun readGradientCommonAttrs(ctx: ParseContext): GradientCommonAttrs {
    val declarations = ctx.readDeclarations()
    return GradientCommonAttrs(
        id = ctx.readIdAttr(),
        units = ctx.readAttr("gradientUnits", ::parseSvgGradientUnits),
        transform = ctx.readAttr("gradientTransform", ::parseSvgTransform),
        spread = ctx.readAttr("spreadMethod", ::parseSvgSpreadMethod),
        href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX),
        // Feeds stop-color="currentColor" resolution at the
        // definition site (the cascade rewrites the sentinel).
        color = ctx.readColor(COLOR_PROPERTY, declarations),
        inheritedStop =
            SvgStop(
                offset = 0f,
                stopColor = readColorOrOwn(ctx, STOP_COLOR_PROPERTY, declarations) ?: OPAQUE_BLACK,
                stopOpacity = ctx.readOpacity(STOP_OPACITY_PROPERTY, declarations) ?: 1f,
            ),
        colorInterpolation = ctx.readColorInterpolation(declarations),
        conditional = ctx.readConditionalAttrs(),
    )
}

/**
 * Read `<stop>` children until the gradient's end tag. Offsets are
 * clamped to `0..1` and made non-decreasing per the SVG stop-list
 * normalization. Non-stop children are skipped with an Info issue.
 */
private fun parseGradientStops(
    ctx: ParseContext,
    parentName: String,
    inherited: SvgStop,
): List<SvgStop> {
    val stops = mutableListOf<SvgStop>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                ctx.readElement {
                    if (ctx.pull.name == STOP_ELEMENT) {
                        stops += parseStop(ctx, floor = stops.lastOrNull()?.offset ?: 0f, inherited)
                    } else {
                        ctx.recordUnsupportedChild(parentName)
                    }
                    if (!ctx.pull.selfClose) {
                        ctx.skipToMatchingEnd(ctx.pull.name)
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
    return stops
}

/**
 * One `<stop>`: offset (number or %), plus stop-color and stop-opacity. The
 * offset is clamped to `0..1` then raised to [floor], keeping a gradient's stop
 * offsets non-decreasing. A `currentColor` is the stop's own `color` when it has
 * one, else that of the gradient. Neither property is inherited, so only a stop
 * that says `inherit` takes it from [inherited].
 *
 * Gotcha: unknown properties in the `style=""` of a `<stop>`, or in a rule for
 * it, are silently ignored, while a [StyleAttributeReader] warns about them.
 */
private fun parseStop(
    ctx: ParseContext,
    floor: Float,
    inherited: SvgStop,
): SvgStop {
    val offset = ctx.readAttr("offset", ::parseSvgOpacity) ?: 0f
    val declarations = ctx.readDeclarations()
    return SvgStop(
        offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
        stopColor =
            readColorOrOwn(ctx, STOP_COLOR_PROPERTY, declarations)
                ?: unsetStop(ctx, STOP_COLOR_PROPERTY, declarations, inherited).stopColor,
        stopOpacity =
            ctx.readOpacity(STOP_OPACITY_PROPERTY, declarations)
                ?: unsetStop(ctx, STOP_OPACITY_PROPERTY, declarations, inherited).stopOpacity,
    )
}

/** The stop that gives [name] its value when a stop has none of its own. */
private fun unsetStop(
    ctx: ParseContext,
    name: String,
    declarations: List<StyleDeclaration>,
    inherited: SvgStop,
): SvgStop =
    if (inherits(ctx, name, declarations)) {
        inherited
    } else {
        INITIAL_STOP
    }

/**
 * Parse `<solidColor>`. Definitional paint server
 * resolved by id via `fill="url(#id)"` / `stroke="url(#id)"`. `solid-color` and
 * `solid-opacity` are read like the properties of a `<stop>`: see [parseStop].
 * Defaults: opaque black / 1f (SVG Tiny 1.2 §11.14.1 initial values).
 *
 * [name] is the element name the dispatch table matched on, used to skip to
 * the matching end tag without re-spelling the literal here.
 */
internal fun parseSolidColor(
    ctx: ParseContext,
    name: String,
): SvgSolidColor {
    val id = ctx.readIdAttr()
    val declarations = ctx.readDeclarations()
    val color = ctx.readColor(SOLID_COLOR_PROPERTY, declarations)
    val opacity = ctx.readOpacity(SOLID_OPACITY_PROPERTY, declarations)
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    return Build.solidColor(
        id = id,
        solidColor = color ?: OPAQUE_BLACK,
        solidOpacity = opacity ?: 1f,
    )
}

/** Whether the property [name], for which [ctx] read no value, is set to `inherit`. */
private fun inherits(
    ctx: ParseContext,
    name: String,
    declarations: List<StyleDeclaration>,
): Boolean {
    val keyword = declarations.lastOrNull { it.property == name && clearsProperty(it.value) }?.value ?: ctx.pull.attribute(name)
    return keyword?.trim().equals(INHERIT_KEYWORD, ignoreCase = true)
}
