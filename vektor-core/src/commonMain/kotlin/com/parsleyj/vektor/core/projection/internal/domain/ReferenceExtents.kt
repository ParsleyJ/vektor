package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.internal.domain.mergeChain
import com.parsleyj.vektor.core.paint.internal.domain.mergePatternChain
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style

/** A definition's content lies under the element that refers to it and the definition. */
internal const val LEVELS_TO_DEFINED_CONTENT: Int = 2

/**
 * Where the count of a reference is: the [level] in the tree, the ids of the
 * definitions around it ([visited]), whether the innermost of them is built for
 * the first time ([isFirst]), and what context paints stand for inside a marker.
 */
private class Place(
    public val level: Int,
    public val visited: Set<String> = emptySet(),
    public val isFirst: Boolean = true,
    public val contextFill: Paint? = null,
    public val contextStroke: Paint? = null,
) {
    public fun below(): Place = Place(level + 1, visited, isFirst, contextFill, contextStroke)

    /** [style] with the paints that its context paints stand for here. */
    public fun resolve(style: Style): Style {
        val fill = paintFor(style.fill)
        val stroke = paintFor(style.stroke)
        return if (fill === style.fill && stroke === style.stroke) {
            style
        } else {
            style.copy(fill = fill, stroke = stroke)
        }
    }

    private fun paintFor(paint: Paint?): Paint? =
        when (paint) {
            Paint.ContextFill -> contextFill

            Paint.ContextStroke -> contextStroke

            is Paint.Solid,
            is Paint.Ref,
            Paint.None,
            Paint.CurrentColor,
            null,
            -> paint
        }
}

/**
 * The elements counted for one reference and how deep they reach, starting at
 * [contentLevel]. The count stops once it is more than [expansion] still allows
 * or reaches below [MAX_EXPANDED_LEVELS].
 */
private class Tally(
    private val expansion: Expansion,
    private val contentLevel: Int,
) {
    public var elements: Long = 0
        private set
    public var parts: Long = 0
        private set

    /** What was not counted because it is built for the first time. */
    public var free: Extent = NO_ELEMENT
        private set
    public var deepest: Int = contentLevel
        private set
    public var isStopped: Boolean = false
        private set

    public fun charge(
        extent: Extent,
        place: Place,
    ) {
        deepest = maxOf(deepest, place.level + extent.levelsBelow)
        if (deepest > contentLevel && deepest > MAX_EXPANDED_LEVELS) {
            isStopped = true
        }
        if (place.isFirst) {
            free = Extent(free.elements + extent.elements, levelsBelow = 0, parts = free.parts + extent.parts)
        } else {
            add(extent.elements, extent.parts)
        }
    }

    public fun add(
        moreElements: Long,
        moreParts: Long,
    ) {
        elements += moreElements
        parts += moreParts
        if (moreElements + moreParts > 0 && expansion.isExceededBy(elements, parts)) {
            isStopped = true
        }
    }
}

/**
 * Counts what projection builds for one reference of an element at [hostLevel],
 * without building it. It follows the references that projection follows, and
 * ends at the same cycles.
 *
 * The first time a definition is built costs nothing, because the file wrote
 * that much itself: thousands of clip paths used once each multiply nothing.
 * [built] holds the definitions counted so far, and gets those of this reference.
 *
 * The count is never less than what is built. It can be more: it does not know
 * what a viewport culls, which shapes are degenerate, and that a pattern tile
 * ignores the masks and clip paths of its content.
 */
internal class ReferenceCount(
    private val doc: SvgDocument,
    expansion: Expansion,
    private val hostLevel: Int,
    private val built: MutableSet<String>,
) {
    private val contentLevel = hostLevel + LEVELS_TO_DEFINED_CONTENT
    private val tally = Tally(expansion, contentLevel)

    /** What the measured reference adds every further time. */
    public val repeated: Extent
        get() = Extent(tally.elements + tally.free.elements, tally.deepest - contentLevel, parts = tally.parts + tally.free.parts)

    /** What [reference] adds to the drawing of an element with this [style]. */
    public fun measure(
        reference: Reference,
        style: Style,
    ): Extent {
        follow(reference, style, Place(hostLevel))
        return Extent(tally.elements, tally.deepest - contentLevel, parts = tally.parts)
    }

    private fun follow(
        reference: Reference,
        style: Style,
        host: Place,
    ) {
        val id = reference.id
        if (tally.isStopped || id in host.visited) {
            return
        }
        when (reference.kind) {
            ReferenceKind.CLIP_PATH -> {
                doc.clipPathById(id)?.let { countClipPath(it, inside(id, host)) }
            }

            ReferenceKind.MASK -> {
                doc.maskById(id)?.let { count(it.children, inside(id, host)) }
            }

            ReferenceKind.FILTER -> {
                doc.filterById(id)?.let { countFilter(it, id, host) }
            }

            ReferenceKind.FILL,
            ReferenceKind.STROKE,
            ReferenceKind.VIEWPORT_FILL,
            -> {
                countPaint(id, host)
            }

            ReferenceKind.MARKER_START,
            ReferenceKind.MARKER_MID,
            ReferenceKind.MARKER_END,
            -> {
                doc.markerById(id)?.let { countMarkers(it, reference, style, host) }
            }

            ReferenceKind.TREF -> {
                doc.textById(id)?.let { countText(it, inside(id, host)) }
            }
        }
    }

    /**
     * Inside the definition [id]. With [isOwnContent] `false` that is content
     * written elsewhere, which the file has not paid for here: the element a
     * `feImage` shows, or what a pattern or gradient takes over from another.
     */
    private fun inside(
        id: String,
        host: Place,
        isOwnContent: Boolean = true,
        context: Style? = null,
    ): Place =
        Place(
            level = host.level + LEVELS_TO_DEFINED_CONTENT,
            visited = host.visited + id,
            isFirst = isOwnContent && built.add(id),
            contextFill = context?.fill,
            contextStroke = context?.stroke,
        )

    /** The children become one path each, without their masks, filters and markers. */
    private fun countClipPath(
        clipPath: SvgClipPath,
        place: Place,
    ) {
        count(clipPath.children, place, isSilhouette = true)
        clipPath.style.references(vertices = 0).forEach { reference ->
            if (reference.kind == ReferenceKind.CLIP_PATH) {
                follow(reference, clipPath.style, place)
            }
        }
    }

    private fun countFilter(
        filter: SvgFilter,
        id: String,
        host: Place,
    ) {
        tally.charge(partsExtent(filter.primitives.size), inside(id, host))
        for (primitive in filter.primitives.filterIsInstance<FilterPrimitive.Image>()) {
            val fragment = primitive.href.removePrefix(FRAGMENT_PREFIX)
            if (primitive.href.startsWith(FRAGMENT_PREFIX) && fragment !in host.visited) {
                doc.nodeById(fragment)?.let { count(listOf(it), inside(fragment, host, isOwnContent = false)) }
            }
        }
    }

    private fun countPaint(
        id: String,
        host: Place,
    ) {
        doc.patternById(id)?.let { pattern ->
            val place = inside(id, host, isOwnContent = pattern.tile.isNotEmpty())
            count(mergePatternChain(doc, pattern).tile, place)
        }
        doc.gradientById(id)?.let { gradient ->
            val place = inside(id, host, isOwnContent = gradient.stops.isNotEmpty())
            tally.charge(partsExtent(mergeChain(doc, gradient).stops.size), place)
        }
    }

    /**
     * One group around the content for every vertex. Only the first can hold
     * something that is built for the first time, so the second stands for all
     * others.
     */
    private fun countMarkers(
        marker: SvgMarker,
        reference: Reference,
        style: Style,
        host: Place,
    ) {
        for (instances in listOf(1, reference.times - 1)) {
            if (instances > 0) {
                val elementsBefore = tally.elements
                val partsBefore = tally.parts
                val place = inside(reference.id, host, context = style)
                tally.charge(ELEMENT, place)
                count(marker.children, place)
                tally.add(
                    (tally.elements - elementsBefore) * (instances - 1),
                    (tally.parts - partsBefore) * (instances - 1),
                )
            }
        }
    }

    /** The characters of [text], with those of the texts it refers to. */
    private fun countText(
        text: SvgText,
        place: Place,
    ) {
        tally.charge(extentOf(text), place)
        for (id in textReferences(text.runs)) {
            follow(Reference(ReferenceKind.TREF, id), text.style, place)
        }
    }

    private fun count(
        nodes: List<SvgNode>,
        place: Place,
        isSilhouette: Boolean = false,
    ) {
        for (node in nodes) {
            if (tally.isStopped) {
                return
            }
            when (node) {
                is SvgSvg -> {
                    countDrawn(node, ELEMENT, node.children, place, isSilhouette)
                }

                is SvgG -> {
                    countDrawn(node, ELEMENT, node.children, place, isSilhouette)
                }

                is SvgText -> {
                    countText(node, place)
                    countDrawn(node, NO_ELEMENT, emptyList(), place, isSilhouette)
                }

                is SvgGraphic -> {
                    countDrawn(node, extentOf(node), emptyList(), place, isSilhouette)
                }

                is SvgClipPath,
                is SvgMask,
                is SvgMarker,
                is SvgDefs,
                is SvgSymbol,
                is SvgUse,
                is SvgFilter,
                is SvgLinearGradient,
                is SvgRadialGradient,
                is SvgPattern,
                is SvgSolidColor,
                is SvgView,
                is SvgTitle,
                is SvgDesc,
                is SvgMetadata,
                -> {
                    tally.charge(ELEMENT, place)
                }
            }
        }
    }

    private fun countDrawn(
        node: SvgStylable,
        extent: Extent,
        children: List<SvgNode>,
        place: Place,
        isSilhouette: Boolean,
    ) {
        tally.charge(extent, place)
        if (node.style.display == Display.None) {
            return
        }
        val style = place.resolve(node.style)
        for (reference in style.references(verticesOf(node))) {
            if (!isSilhouette || reference.kind.isPartOfSilhouette) {
                follow(reference, style, place)
            }
        }
        count(children, place.below())
    }
}

/** The ids of the texts that [runs] draw the characters of. */
private fun textReferences(runs: List<SvgTextRun>): List<String> =
    runs.flatMap { run ->
        when (run) {
            is SvgTextRun.Text -> emptyList()
            is SvgTextRun.Tspan -> textReferences(run.runs)
            is SvgTextRun.Tref -> listOf(run.href)
            is SvgTextRun.TextPath -> textReferences(run.runs)
        }
    }
