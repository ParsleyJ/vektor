package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.style.Overflow

/**
 * How many levels deep the tree may become through references, the root `<svg>`
 * being the first. The same number as the parser's limit for one file: every
 * later stage recurses, and with all effects on every level drawing takes more
 * than half of a 1 MB stack at this depth.
 */
internal const val MAX_EXPANDED_LEVELS: Int = 256

/** The group that stands in for a reference to anything but a shape. */
private const val WRAPPER_ELEMENTS: Int = 1

/** The wrapper group of a symbol that is clipped to its viewport, the clip path and the rectangle in that. */
private const val CLIPPED_SYMBOL_WRAPPER_ELEMENTS: Int = 3

/**
 * One run over [doc]: where it reports to and how much its references may still
 * create, `<use>` first and then all others ([limitReferences]). They are
 * charged to [budget] in document order, so a `<use>` inside a definition, even
 * an unused one, can spend it before the drawn ones.
 */
internal class Expansion(
    public val doc: SvgDocument,
    public val onIssue: IssueSink,
    private val budget: CreationBudget = CreationBudget(),
) {
    private var isDepthReported = false

    /** `true` once a reference did not fit into the budget; none that creates anything is followed after it. */
    public val isExhausted: Boolean
        get() = budget.isExhausted

    /** Whether [elements] more, and [parts] more inside them, are over the limit. */
    public fun isExceededBy(
        elements: Long,
        parts: Long,
    ): Boolean = budget.isExceededBy(elements = elements, parts = parts)

    /**
     * Charge [replacement] for a reference at [level], before it is created;
     * `false` when it does not fit. A replacement that is too deep is charged
     * as well, which bounds the time spent on measuring targets.
     */
    public fun admits(
        replacement: Extent,
        level: Int,
    ): Boolean {
        if (replacement.elements + replacement.parts > 0 &&
            !budget.admits(elements = replacement.elements, parts = replacement.parts, issues = onIssue)
        ) {
            return false
        }
        val isTooDeep = replacement.levelsBelow > 0 && level + replacement.levelsBelow > MAX_EXPANDED_LEVELS
        if (isTooDeep) {
            reportTooDeep()
        }
        return !isTooDeep
    }

    private fun reportTooDeep() {
        budget.hasLeftOut = true
        if (!isDepthReported) {
            isDepthReported = true
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Error,
                        message = "references nest more than $MAX_EXPANDED_LEVELS levels deep; those that reach deeper are not drawn",
                        source = null,
                    ),
            )
        }
    }
}

/**
 * The size of a subtree: its [elements] without the `<use>` ones, how many
 * levels lie below its top element, and how many [parts] its elements hold
 * ([CreationBudget]).
 */
internal class Extent(
    public val elements: Long,
    public val levelsBelow: Int,
    public val parts: Long = 0,
)

/** One element without parts. */
internal val ELEMENT: Extent = Extent(elements = 1, levelsBelow = 0)

internal val NO_ELEMENT: Extent = Extent(elements = 0, levelsBelow = 0)

/** What [parts] add to an element. */
internal fun partsExtent(parts: Int): Extent = Extent(elements = 0, levelsBelow = 0, parts = parts.toLong())

/** [box], when a [symbol] shown in it is clipped to it; `null` when nothing is clipped. */
internal fun viewportClip(
    symbol: SvgSymbol,
    box: Size?,
): Size? =
    if (symbol.style.overflow == Overflow.VISIBLE) {
        null
    } else {
        box
    }

/**
 * Whether the clip of a [symbol] shown by [use] gets a group of its own inside those
 * with their styles: a filter or shader takes what is clipped already.
 */
internal fun isClippedInside(
    use: SvgUse,
    symbol: SvgSymbol,
): Boolean = use.style.filter != null || symbol.style.filter != null || use.effect != null || symbol.effect != null

/**
 * What takes the place of [use], a `<use>` of [target], without the references inside
 * [target]; [box] is the viewport a symbol is shown in. A reference that is
 * dropped counts as one element, `null` being one without a usable target: each
 * is reported, and reports multiply as well.
 */
internal fun replacementExtent(
    use: SvgUse,
    target: SvgNode?,
    box: Size?,
): Extent =
    when (target) {
        null -> {
            ELEMENT
        }

        is SvgGraphic -> {
            if (needsShapeEffectWrapper(use = use, target = target)) {
                wrapped(target = target, wrapperElements = WRAPPER_ELEMENTS)
            } else {
                extentOf(node = target)
            }
        }

        is SvgG,
        is SvgUse,
        -> {
            wrapped(target = target, wrapperElements = WRAPPER_ELEMENTS)
        }

        is SvgSymbol -> {
            symbolExtent(use = use, symbol = target, box = box)
        }

        is SvgSvg,
        is SvgDefs,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        -> {
            ELEMENT
        }
    }

private fun symbolExtent(
    use: SvgUse,
    symbol: SvgSymbol,
    box: Size?,
): Extent =
    when {
        viewportClip(symbol = symbol, box = box) == null -> wrapped(target = symbol, wrapperElements = WRAPPER_ELEMENTS)

        isClippedInside(use = use, symbol = symbol) ->
            wrapped(
                target = symbol,
                wrapperElements =
                    CLIPPED_SYMBOL_WRAPPER_ELEMENTS + 1,
                levels = 2,
            )

        else -> wrapped(target = symbol, wrapperElements = CLIPPED_SYMBOL_WRAPPER_ELEMENTS)
    }

private fun wrapped(
    target: SvgNode,
    wrapperElements: Int,
    levels: Int = 1,
): Extent {
    val content = extentOf(node = target)
    return Extent(
        elements = content.elements + wrapperElements,
        levelsBelow = content.levelsBelow + levels,
        parts = content.parts,
    )
}

internal fun extentOf(node: SvgNode): Extent =
    when (node) {
        is SvgContainer ->
            around(
                content = node.children.map(transform = ::extentOf),
                parts = partsOf(style = node.style),
            )

        is SvgPattern -> around(content = node.tile.map(transform = ::extentOf))

        is SvgText -> around(content = node.runs.map(transform = ::runExtent), parts = partsOf(style = node.style))

        // the rest is charged when it is expanded itself
        is SvgUse -> partsExtent(parts = partsOf(style = node.style))

        is SvgPolygon -> leaf(parts = node.points.size + partsOf(style = node.style))

        is SvgPolyline -> leaf(parts = node.points.size + partsOf(style = node.style))

        is SvgLinearGradient -> leaf(parts = node.stops.size)

        is SvgRadialGradient -> leaf(parts = node.stops.size)

        is SvgFilter -> leaf(parts = node.primitives.size)

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPath,
        is SvgImage,
        -> leaf(parts = partsOf(style = node.style))

        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> ELEMENT
    }

/** The extent of an element inside `<text>`. Character data is no element and no level, only parts. */
private fun runExtent(run: SvgTextRun): Extent =
    when (run) {
        is SvgTextRun.Text -> Extent(elements = 0, levelsBelow = -1, parts = run.content.length.toLong())
        is SvgTextRun.Tspan -> around(content = run.runs.map(transform = ::runExtent))
        is SvgTextRun.Tref -> ELEMENT
        is SvgTextRun.TextPath -> around(content = run.runs.map(transform = ::runExtent))
    }

/** One element with [parts] and nothing in it. */
internal fun leaf(parts: Int): Extent = Extent(elements = 1, levelsBelow = 0, parts = parts.toLong())

/** One element with [parts], holding [content]. */
private fun around(
    content: List<Extent>,
    parts: Int = 0,
): Extent =
    Extent(
        elements = 1 + content.sumOf { it.elements },
        levelsBelow = content.maxOfOrNull { it.levelsBelow + 1 } ?: 0,
        parts = parts + content.sumOf { it.parts },
    )
