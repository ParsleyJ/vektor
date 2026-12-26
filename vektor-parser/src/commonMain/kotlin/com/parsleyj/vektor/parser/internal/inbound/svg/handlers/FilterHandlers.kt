package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.LIST_SEPARATORS
import com.parsleyj.vektor.parser.internal.inbound.svg.issueName
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

// Filter handlers (split from ElementHandlers.kt): the `<filter>`
// element itself, the `fe*` primitive dispatch table, and the attribute
// readers every primitive shares. The primitive bodies live in the
// Filter*Handlers.kt siblings (spatial, compositing, color, convolve,
// lighting, source).

/**
 * Parse `<filter>`: a definition that `filter="url(#id)"` names, with its region, its
 * units and its primitives (see [parseFilterPrimitives]).
 */
internal fun parseFilter(ctx: ParseContext): SvgFilter {
    val id = ctx.readIdAttr()
    // Filter region + unit spaces.
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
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
    // color-interpolation-filters: only an explicit sRGB
    // opts out of the linearRGB SVG default (`auto` = linearRGB).
    val colorInterpolationLinear = ctx.pull.attribute("color-interpolation-filters")?.trim() != SRGB_KEYWORD
    val color = ctx.readColor(COLOR_PROPERTY, ctx.readDeclarations())
    val primitives =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseFilterPrimitives(ctx, FILTER_ELEMENT, color)
        }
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
 * One `fe*` filter primitive in the [filterPrimitiveHandlers] dispatch table —
 * the filter-primitive sibling of [ElementHandler].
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
 *
 * [handle] also takes the `color` of the `<filter>`, for a `currentColor` in the
 * primitive (see [readColorOrOwn]).
 */
internal class FilterPrimitiveHandler(
    internal val name: String,
    internal val consumesOwnChildren: Boolean = false,
    internal val handle: (ctx: ParseContext, filterColor: Color?) -> FilterPrimitive,
)

/**
 * The supported `<filter>` primitives, in declaration order. Any `fe*` element
 * missing from this table produces exactly one [Severity.Info] issue and is
 * skipped by [parseFilterPrimitives].
 */
internal val filterPrimitiveHandlersList: List<FilterPrimitiveHandler> =
    listOf(
        FilterPrimitiveHandler("feGaussianBlur") { ctx, _ -> parseFeGaussianBlur(ctx) },
        FilterPrimitiveHandler("feDropShadow") { ctx, filterColor -> parseFeDropShadow(ctx, filterColor) },
        FilterPrimitiveHandler("feFlood") { ctx, filterColor -> parseFeFlood(ctx, filterColor) },
        FilterPrimitiveHandler("feColorMatrix") { ctx, _ -> parseFeColorMatrix(ctx) },
        FilterPrimitiveHandler("feComponentTransfer", consumesOwnChildren = true) { ctx, _ ->
            parseFeComponentTransfer(ctx)
        },
        FilterPrimitiveHandler("feOffset") { ctx, _ -> parseFeOffset(ctx) },
        FilterPrimitiveHandler("feMorphology") { ctx, _ -> parseFeMorphology(ctx) },
        FilterPrimitiveHandler("feConvolveMatrix") { ctx, _ -> parseFeConvolveMatrix(ctx) },
        FilterPrimitiveHandler("feBlend") { ctx, _ -> parseFeBlend(ctx) },
        FilterPrimitiveHandler("feComposite") { ctx, _ -> parseFeComposite(ctx) },
        FilterPrimitiveHandler("feMerge", consumesOwnChildren = true) { ctx, _ -> parseFeMerge(ctx) },
        FilterPrimitiveHandler("feDisplacementMap") { ctx, _ -> parseFeDisplacementMap(ctx) },
        FilterPrimitiveHandler("feTile") { ctx, _ -> parseFeTile(ctx) },
        FilterPrimitiveHandler(DIFFUSE_LIGHTING_ELEMENT, consumesOwnChildren = true) { ctx, filterColor ->
            parseFeLighting(ctx, filterColor, diffuse = true)
        },
        FilterPrimitiveHandler(SPECULAR_LIGHTING_ELEMENT, consumesOwnChildren = true) { ctx, filterColor ->
            parseFeLighting(ctx, filterColor, diffuse = false)
        },
        FilterPrimitiveHandler("feTurbulence") { ctx, _ -> parseFeTurbulence(ctx) },
        FilterPrimitiveHandler("feImage") { ctx, _ -> parseFeImage(ctx) },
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
 * [filterColor] is the `color` of the filter itself, for the primitives that say `currentColor`.
 *
 * Unspecified-attribute defaults:
 * - `feDropShadow` dx=2, dy=2, stdDeviation=2, flood-color=black, flood-opacity=1.
 */
private fun parseFilterPrimitives(
    ctx: ParseContext,
    parentName: String,
    filterColor: Color?,
): List<FilterPrimitive> {
    val primitives = mutableListOf<FilterPrimitive>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                ctx.readElement { appendFilterPrimitive(ctx, parentName, filterColor, primitives) }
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
    filterColor: Color?,
    out: MutableList<FilterPrimitive>,
) {
    val handler = filterPrimitiveHandlers[ctx.pull.name]
    if (handler == null) {
        ctx.recordIssue(
            Severity.Info,
            "skipping unsupported filter primitive <${ctx.pull.name.issueName()}> inside <$parentName>",
            source = ctx.currentLoc(),
        )
        if (!ctx.pull.selfClose) {
            ctx.skipToMatchingEnd(ctx.pull.name)
        }
        return
    }
    out += handler.handle(ctx, filterColor)
    if (!handler.consumesOwnChildren && !ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(handler.name)
    }
}

/**
 * Read the graph-wiring attributes shared by every filter primitive:
 * `in` (the input reference) and `result` (the output name).
 * Blank values normalise to `null` (unset). Name→node resolution happens at
 * projection time; the parser carries the raw strings on the
 * [FilterPrimitive].
 */
internal fun filterIoAttrs(ctx: ParseContext): FilterIoAttrs =
    FilterIoAttrs(
        input = nonBlankAttribute(ctx, "in"),
        result = nonBlankAttribute(ctx, "result"),
    )

/** Graph-wiring attributes of a filter primitive; `null` when unset or blank. */
internal class FilterIoAttrs(
    internal val input: String?,
    internal val result: String?,
)

private fun nonBlankAttribute(
    ctx: ParseContext,
    name: String,
): String? =
    ctx.pull
        .attribute(name)
        ?.trim()
        ?.ifEmpty { null }

/**
 * Read a primitive's authored subregion (`x`/`y`/`width`/`height`, SVG
 * §15.7.5), or `null` when none of the four attributes are present.
 */
internal fun filterSubregionAttrs(ctx: ParseContext): FilterSubregion? {
    val x = ctx.readLengthAttr("x")
    val y = ctx.readLengthAttr("y")
    val width = ctx.readLengthAttr("width")
    val height = ctx.readLengthAttr("height")
    if (x == null && y == null && width == null && height == null) {
        return null
    }
    return FilterSubregion(x = x, y = y, width = width, height = height)
}

private const val SRGB_KEYWORD = "sRGB"
private const val FILTER_ELEMENT = "filter"

/**
 * Split a whitespace/comma-separated filter attribute value into its tokens,
 * dropping empties; an absent value yields an empty list.
 */
internal fun tokenizeValues(raw: String?): List<String> = raw?.trim()?.split(LIST_SEPARATORS)?.filter { it.isNotEmpty() } ?: emptyList()

/**
 * Read the number list [name] with [parse], which leaves out what it cannot read;
 * warn when it left something out. An absent attribute yields an empty list.
 */
internal fun readNumberList(
    ctx: ParseContext,
    name: String,
    parse: (String) -> List<Float>,
): List<Float> {
    val raw = ctx.pull.attribute(name) ?: return emptyList()
    val numbers = parse(raw)
    val tokenCount = tokenizeValues(raw).size
    if (numbers.size < tokenCount) {
        ctx.recordIssue(
            Severity.Warning,
            "could not parse every number of $name; using ${numbers.size} of $tokenCount",
            source = ctx.currentLoc(),
        )
    }
    return numbers
}
