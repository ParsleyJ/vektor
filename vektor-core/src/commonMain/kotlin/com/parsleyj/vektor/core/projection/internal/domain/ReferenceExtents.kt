package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style

/** A definition's content lies under the element that refers to it and the definition. */
internal const val LEVELS_TO_DEFINED_CONTENT: Int = 2
private const val GLYPH_CLIP_WRAPPERS: Long = 3
private const val INTERSECTING_CLIP_WRAPPERS: Long = 2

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
    public fun below(): Place =
        Place(
            level = level + 1,
            visited = visited,
            isFirst = isFirst,
            contextFill = contextFill,
            contextStroke = contextStroke,
        )

    /** Inside the definition [id] that an element here refers to; [context] is the shape a marker is on. */
    public fun inside(
        id: String,
        isFirst: Boolean,
        context: Style? = null,
    ): Place =
        Place(
            level = level + LEVELS_TO_DEFINED_CONTENT,
            visited = visited + id,
            isFirst = isFirst,
            contextFill = context?.fill,
            contextStroke = context?.stroke,
        )

    /** [style] with the paints that its context paints stand for here. */
    public fun resolve(style: Style): Style {
        val fill = paintFor(paint = style.fill)
        val stroke = paintFor(paint = style.stroke)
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
        deepest = maxOf(a = deepest, b = place.level + extent.levelsBelow)
        if (deepest > contentLevel && deepest > MAX_EXPANDED_LEVELS) {
            isStopped = true
        }
        if (place.isFirst) {
            free =
                Extent(elements = free.elements + extent.elements, levelsBelow = 0, parts = free.parts + extent.parts)
        } else {
            add(moreElements = extent.elements, moreParts = extent.parts)
        }
    }

    public fun add(
        moreElements: Long,
        moreParts: Long,
    ) {
        elements += moreElements
        parts += moreParts
        if (moreElements + moreParts > 0 && expansion.isExceededBy(elements = elements, parts = parts)) {
            isStopped = true
        }
    }
}

/** Tells which definitions are built for the first time, those [built] not among them. */
private class FirstBuilds(
    private val built: Set<String>,
) {
    private val added = mutableSetOf<String>()
    public val ids: Set<String>
        get() = added

    /** Whether nothing has built [id] yet. */
    public fun add(id: String): Boolean = id !in built && added.add(element = id)
}

/**
 * Counts what projection builds for one reference of an element at [hostLevel],
 * without building it. It follows the references that projection follows, and
 * ends at the same cycles.
 *
 * The first time a definition is built costs nothing, because the file wrote
 * that much itself: thousands of clip paths used once each multiply nothing.
 * [built] holds the definitions that are built already.
 *
 * The count is never less than what is built. It can be more: it does not know
 * what a viewport culls, and that a pattern tile ignores the masks and clip
 * paths of its content.
 */
internal class ReferenceCount(
    private val doc: SvgDocument,
    expansion: Expansion,
    private val hostLevel: Int,
    built: Set<String>,
    private val paints: PaintChains,
) {
    private val contentLevel = hostLevel + LEVELS_TO_DEFINED_CONTENT
    private val tally = Tally(expansion = expansion, contentLevel = contentLevel)
    private val firsts = FirstBuilds(built = built)

    /** The definitions that are built for the first time for the measured reference. */
    public val firstBuilt: Set<String>
        get() = firsts.ids

    /** What the measured reference builds for the first time. */
    public val free: Extent
        get() = tally.free

    /** What the measured reference adds every further time. */
    public val repeated: Extent
        get() =
            Extent(
                elements = tally.elements + tally.free.elements,
                levelsBelow = tally.deepest - contentLevel,
                parts =
                    tally.parts + tally.free.parts,
            )

    /** What [reference] adds to the drawing of an element with this [style]. */
    public fun measure(
        reference: Reference,
        style: Style,
    ): Extent {
        follow(reference = reference, style = style, host = Place(level = hostLevel))
        return Extent(elements = tally.elements, levelsBelow = tally.deepest - contentLevel, parts = tally.parts)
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
                doc.clipPathById(svgId = id)?.let {
                    countClipPath(clipPath = it, place = host.inside(id = id, isFirst = firsts.add(id = id)))
                }
            }

            ReferenceKind.MASK -> {
                doc.maskById(svgId = id)?.let {
                    count(nodes = it.children, place = host.inside(id = id, isFirst = firsts.add(id = id)))
                }
            }

            ReferenceKind.FILTER -> {
                doc.filterById(svgId = id)?.let { countFilter(filter = it, id = id, host = host) }
            }

            ReferenceKind.FILL,
            ReferenceKind.STROKE,
            ReferenceKind.VIEWPORT_FILL,
            -> {
                countPaint(id = id, host = host)
            }

            ReferenceKind.MARKER_START,
            ReferenceKind.MARKER_MID,
            ReferenceKind.MARKER_END,
            -> {
                doc
                    .markerById(
                        svgId = id,
                    )?.let { countMarkers(marker = it, reference = reference, style = style, host = host) }
            }

            ReferenceKind.TREF -> {
                doc
                    .textById(
                        svgId = id,
                    )?.let { countText(text = it, place = host.inside(id = id, isFirst = firsts.add(id = id))) }
            }
        }
    }

    /** The children become one path each, without their masks, filters and markers. */
    private fun countClipPath(
        clipPath: SvgClipPath,
        place: Place,
    ) {
        tally.charge(extent = partsExtent(parts = partsOf(style = clipPath.style)), place = place)
        count(nodes = clipPath.children, place = place, isSilhouette = true)
        clipPath.style.references(vertices = 0).forEach { reference ->
            if (reference.kind == ReferenceKind.CLIP_PATH) {
                // A chained glyph clip can wrap the intersected content.
                tally.add(moreElements = INTERSECTING_CLIP_WRAPPERS, moreParts = 0)
                follow(reference = reference, style = clipPath.style, host = place)
            }
        }
    }

    private fun countFilter(
        filter: SvgFilter,
        id: String,
        host: Place,
    ) {
        tally.charge(
            extent = partsExtent(parts = filter.primitives.size),
            place = host.inside(id = id, isFirst = firsts.add(id = id)),
        )
        for (primitive in filter.primitives.filterIsInstance<FilterPrimitive.Image>()) {
            val fragment = primitive.href.removePrefix(prefix = FRAGMENT_PREFIX)
            if (primitive.href.startsWith(prefix = FRAGMENT_PREFIX) && fragment !in host.visited) {
                // written elsewhere, so the file has not paid for it here
                doc.nodeById(svgId = fragment)?.let {
                    count(nodes = listOf(element = it), place = host.inside(id = fragment, isFirst = false))
                }
            }
        }
    }

    /** What a pattern or gradient takes over from another is never free: the file wrote it for that one. */
    private fun countPaint(
        id: String,
        host: Place,
    ) {
        doc.patternById(svgId = id)?.let { pattern ->
            val chain = paints.tiles.from(id = id)
            tally.add(moreElements = 0, moreParts = chain.countedLinks)
            count(
                nodes = chain.content,
                place =
                    host.inside(
                        id = id,
                        isFirst =
                            pattern.tile.isNotEmpty() && firsts.add(id = id),
                    ),
            )
        }
        doc.gradientById(svgId = id)?.let { gradient ->
            val chain = paints.stops.from(id = id)
            tally.add(moreElements = 0, moreParts = chain.countedLinks)
            tally.charge(
                extent = partsExtent(parts = chain.content.size),
                place =
                    host.inside(
                        id = id,
                        isFirst =
                            gradient.stops.isNotEmpty() && firsts.add(id = id),
                    ),
            )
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
                val place = host.inside(id = reference.id, isFirst = firsts.add(id = reference.id), context = style)
                tally.charge(extent = ELEMENT, place = place)
                count(nodes = marker.children, place = place)
                tally.add(
                    moreElements = (tally.elements - elementsBefore) * (instances - 1),
                    moreParts = (tally.parts - partsBefore) * (instances - 1),
                )
            }
        }
    }

    /** The characters of [text], with those of the texts it refers to. */
    private fun countText(
        text: SvgText,
        place: Place,
    ) {
        tally.charge(extent = extentOf(node = text), place = place)
        countTexts(runs = text.runs, style = text.style, place = place)
    }

    private fun countTexts(
        runs: List<SvgTextRun>,
        style: Style,
        place: Place,
    ) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> Unit

                is SvgTextRun.Tspan -> countTexts(runs = run.runs, style = style, place = place.below())

                is SvgTextRun.Tref ->
                    follow(
                        reference = Reference(kind = ReferenceKind.TREF, id = run.href),
                        style = style,
                        host = place,
                    )

                is SvgTextRun.TextPath -> countTexts(runs = run.runs, style = style, place = place.below())
            }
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
                    countDrawn(
                        node = node,
                        extent = leaf(parts = partsOf(style = node.style)),
                        children = node.children,
                        place = place,
                        isSilhouette = isSilhouette,
                    )
                }

                is SvgG -> {
                    countDrawn(
                        node = node,
                        extent = leaf(parts = partsOf(style = node.style)),
                        children = node.children,
                        place = place,
                        isSilhouette = isSilhouette,
                    )
                }

                is SvgText -> {
                    if (isSilhouette) {
                        // The subject, glyph clip and authored mask can each need a wrapper.
                        tally.add(moreElements = GLYPH_CLIP_WRAPPERS, moreParts = 0)
                    }
                    countText(text = node, place = place)
                    countDrawn(
                        node = node,
                        extent = NO_ELEMENT,
                        children = emptyList(),
                        place = place,
                        isSilhouette = isSilhouette,
                    )
                    forEachPaintReference(
                        text = node,
                        resolve = place::resolve,
                    ) { reference, style -> follow(reference = reference, style = style, host = place) }
                }

                is SvgGraphic -> {
                    countDrawn(
                        node = node,
                        extent = extentOf(node = node),
                        children = emptyList(),
                        place = place,
                        isSilhouette = isSilhouette,
                    )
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
                    tally.charge(extent = ELEMENT, place = place)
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
        tally.charge(extent = extent, place = place)
        if (isSkipped(node = node)) {
            return
        }
        val style = place.resolve(style = node.style)
        for (reference in style.references(vertices = verticesOf(node = node))) {
            if (!isSilhouette || reference.kind.isPartOfSilhouette) {
                if (isSilhouette && reference.kind == ReferenceKind.CLIP_PATH) {
                    tally.add(moreElements = INTERSECTING_CLIP_WRAPPERS, moreParts = 0)
                }
                follow(reference = reference, style = style, host = place)
            }
        }
        count(nodes = children, place = place.below())
    }
}
