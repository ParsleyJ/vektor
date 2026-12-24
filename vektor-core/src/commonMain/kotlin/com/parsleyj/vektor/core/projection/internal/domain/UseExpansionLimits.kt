package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.Overflow

/** The part of [createdElementsLimit] that every document has. */
private const val BASE_CREATED_ELEMENTS: Int = 75_000

/** The part of [createdElementsLimit] for each written `<use>`. */
private const val CREATED_ELEMENTS_PER_REFERENCE: Int = 4

/** The part of [createdElementsLimit] for each element of the source, `<use>` included. */
private const val CREATED_ELEMENTS_PER_ELEMENT: Int = 2

/**
 * How many levels deep the tree may become through `<use>`, the root `<svg>`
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
 * create. They are charged in document order, so references inside definitions,
 * even unused ones, can spend the limit before the drawn ones.
 */
internal class Expansion(
    public val doc: SvgDocument,
    public val onIssue: IssueSink,
) {
    /** Counts the whole document, so it is read only after [BASE_CREATED_ELEMENTS] are used up. */
    private val elementLimit: Int by lazy(LazyThreadSafetyMode.NONE) { createdElementsLimit(doc) }
    private var createdElements = 0
    private var isDepthReported = false

    /** `true` once a reference did not fit into the element limit; none is expanded after it. */
    public var isExhausted: Boolean = false
        private set

    /**
     * Charge [replacement] for a reference at [level], before it is created;
     * `false` when it does not fit. A replacement that is too deep is charged
     * as well, which bounds the time spent on measuring targets.
     */
    public fun admits(
        replacement: Extent,
        level: Int,
    ): Boolean {
        createdElements += replacement.elements
        if (createdElements > BASE_CREATED_ELEMENTS && createdElements > elementLimit) {
            isExhausted = true
            onIssue.report(
                SvgIssue(
                    Severity.Error,
                    "<use> references create more than $elementLimit elements; " +
                        "the remaining references are not drawn",
                    source = null,
                ),
            )
            return false
        }
        val isTooDeep = replacement.levelsBelow > 0 && level + replacement.levelsBelow > MAX_EXPANDED_LEVELS
        if (isTooDeep && !isDepthReported) {
            isDepthReported = true
            onIssue.report(
                SvgIssue(
                    Severity.Error,
                    "<use> references nest more than $MAX_EXPANDED_LEVELS levels deep; " +
                        "those that reach deeper are not drawn",
                    source = null,
                ),
            )
        }
        return !isTooDeep
    }
}

/**
 * The size of a subtree: its [elements] without the `<use>` ones, how many of
 * those there are ([references]), and how many levels lie below its top element.
 */
internal class Extent(
    public val elements: Int,
    public val levelsBelow: Int,
    public val references: Int,
)

private val LEAF = Extent(elements = 1, levelsBelow = 0, references = 0)

/** No element of its own: a reference is charged for when it is expanded itself. */
private val REFERENCE = Extent(elements = 0, levelsBelow = 0, references = 1)

/**
 * How many elements the `<use>` references of [doc] may create together.
 *
 * Ten references to a group of ten references multiply with every level, so a
 * file of a kilobyte can ask for millions of elements. The base is what such a
 * file gets: expanding, projecting and drawing 75,000 plain shapes needs a heap
 * of 128 MB on the JVM, with a clip path, a mask or a pattern on each up to
 * 256 MB, and with all three 384 MB. A large file needs more without
 * multiplying anything: a plot, a map or a page of text writes one `<use>` per
 * data point or glyph, and a large group is drawn two or three times, for the
 * casing and the fill of its lines. Padding raises the limit of a hostile file
 * as well: with 300 KB of it the heap needed is 256 MB to 512 MB for plain
 * shapes, and 1 GB with all three effects.
 */
private fun createdElementsLimit(doc: SvgDocument): Int {
    val source = extentOf(doc.root)
    return BASE_CREATED_ELEMENTS +
        CREATED_ELEMENTS_PER_REFERENCE * source.references +
        CREATED_ELEMENTS_PER_ELEMENT * (source.elements + source.references)
}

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
 * What takes the place of a `<use>` of [target], without the references inside
 * [target]; [box] is the viewport a symbol is shown in. A reference that is
 * dropped counts as one element, `null` being one without a usable target: each
 * is reported, and reports multiply as well.
 */
internal fun replacementExtent(
    target: SvgNode?,
    box: Size?,
): Extent =
    when (target) {
        null -> LEAF

        is SvgGraphic -> extentOf(target)

        is SvgG,
        is SvgUse,
        -> wrapped(target, WRAPPER_ELEMENTS)

        is SvgSymbol -> wrapped(target, symbolWrapperElements(target, box))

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
        -> LEAF
    }

private fun symbolWrapperElements(
    symbol: SvgSymbol,
    box: Size?,
): Int =
    if (viewportClip(symbol, box) == null) {
        WRAPPER_ELEMENTS
    } else {
        CLIPPED_SYMBOL_WRAPPER_ELEMENTS
    }

private fun wrapped(
    target: SvgNode,
    wrapperElements: Int,
): Extent {
    val content = extentOf(target)
    return Extent(content.elements + wrapperElements, content.levelsBelow + 1, content.references)
}

private fun extentOf(node: SvgNode): Extent =
    when (node) {
        is SvgContainer -> around(node.children.map(::extentOf))

        is SvgPattern -> around(node.tile.map(::extentOf))

        is SvgText -> around(node.runs.mapNotNull(::runExtent))

        is SvgUse -> REFERENCE

        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        -> LEAF
    }

/** The extent of an element inside `<text>`; `null` for character data, which is none. */
private fun runExtent(run: SvgTextRun): Extent? =
    when (run) {
        is SvgTextRun.Text -> null
        is SvgTextRun.Tspan -> around(run.runs.mapNotNull(::runExtent))
        is SvgTextRun.Tref -> LEAF
        is SvgTextRun.TextPath -> around(run.runs.mapNotNull(::runExtent))
    }

/** One element holding [parts]. */
private fun around(parts: List<Extent>): Extent =
    Extent(
        elements = 1 + parts.sumOf { it.elements },
        levelsBelow = parts.maxOfOrNull { it.levelsBelow + 1 } ?: 0,
        references = parts.sumOf { it.references },
    )
