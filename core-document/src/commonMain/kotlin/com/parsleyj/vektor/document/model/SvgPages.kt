package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrError
import com.parsleyj.vektor.document.model.internal.domain.removeInternal
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import kotlinx.collections.immutable.persistentListOf

/** The data-map key that marks a nested `<svg>` as a page (`data-page`, ADR-0028). */
private const val PAGE_KEY: String = "page"

/**
 * One page of a multi-page template (ADR-0028): a nested `<svg>` carrying
 * `data-page`, lowered to [node] (an [SvgG] with a non-null
 * [SvgG.viewport]).
 *
 * [index] is the zero-based document order among pages, [name] the raw
 * `data-page` value and [id] the element's `id`.
 */
@ConsistentCopyVisibility
public data class SvgPage internal constructor(
    val index: Int,
    val name: String,
    val id: String?,
    val node: SvgG,
)

/**
 * Every page of this document in document order (ADR-0028 §2); empty for a
 * single-page SVG. Pages inside non-rendered subtrees (`<defs>`, `<symbol>`,
 * `<clipPath>`, …) are not pages: only `<svg>`/`<g>`/`<a>` are descended.
 */
public val SvgDocument.pages: List<SvgPage>
    get() = mutableListOf<SvgPage>().also { collectPages(node = root, out = it) }

/**
 * The page at [index] as a standalone document (ADR-0028 §4).
 *
 * @throws IllegalArgumentException when there is no page at [index].
 */
public fun SvgDocument.page(index: Int): SvgDocument {
    val all = pages
    val page =
        all.getOrNull(index = index) ?: throw IllegalArgumentException(unknownPage(what = "index $index", all = all))
    return pageDocument(page = page)
}

/**
 * The page whose `data-page` value is [key], else whose `id` is [key], as a
 * standalone document (ADR-0028 §2, §4).
 *
 * @throws IllegalArgumentException when no page matches [key].
 */
public fun SvgDocument.page(key: String): SvgDocument {
    val all = pages
    val page =
        all.firstOrNull { it.name == key }
            ?: all.firstOrNull { it.id == key }
            ?: throw IllegalArgumentException(unknownPage(what = "\"${key.issueValue()}\"", all = all))
    return pageDocument(page = page)
}

private fun unknownPage(
    what: String,
    all: List<SvgPage>,
): String =
    "no page $what; pages: ${
        all.joinToString { page ->
            "${page.index}=\"${page.name.issueValue()}\"" + (page.id?.let { id -> " #${id.issueValue()}" } ?: "")
        }
    }"

/** Append the pages under [node] to [out] in document order, descending only rendered groups. */
private fun collectPages(
    node: SvgNode,
    out: MutableList<SvgPage>,
) {
    when (node) {
        is SvgG -> {
            val name = node.data[PAGE_KEY]
            if (name != null && node.viewport != null) {
                out += SvgPage(index = out.size, name = name, id = node.id, node = node)
            }
            node.children.forEach { collectPages(node = it, out = out) }
        }

        is SvgSvg -> {
            node.children.forEach { collectPages(node = it, out = out) }
        }

        is SvgDefs, is SvgSymbol, is SvgClipPath, is SvgMask, is SvgUse, is SvgText,
        is SvgLinearGradient, is SvgRadialGradient, is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine,
        is SvgPolygon, is SvgPolyline, is SvgPath, is SvgImage, is SvgTitle, is SvgDesc, is SvgMetadata,
        is SvgMarker, is SvgFilter, is SvgPattern, is SvgSolidColor, is SvgView,
        -> {
            Unit
        }
    }
}

/**
 * Re-root this document on [page] (ADR-0028 §4): a new root sized to the
 * page viewport holds the page (transform reset) wrapped in one group per
 * ancestor carrying only its inherited properties, then a `<defs>` with the
 * rest of the document, so ids outside the page stay reachable.
 */
private fun SvgDocument.pageDocument(page: SvgPage): SvgDocument {
    val size = checkNotNull(value = page.node.viewport) { "page ${page.index} has no viewport" }.size
    var wrapped: SvgNode = page.node.copy(transform = Affine.identity())
    for (ancestor in ancestorsOf(id = page.node.nodeId)) {
        val inherited = inheritedOnly(style = ancestor.style)
        if (inherited != Style()) {
            wrapped = SvgG(nodeId = NodeId.mint(), children = persistentListOf(wrapped), style = inherited)
        }
    }
    val rest = removeInternal(nodeId = page.node.nodeId).root
    val defs = SvgDefs(nodeId = NodeId.mint(), children = rest.children)
    val newRoot =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = Rect(x = 0f, y = 0f, width = size.width, height = size.height),
            children = persistentListOf(wrapped, defs),
            style = inheritedOnly(style = root.style),
            width = Length(value = size.width, unit = LengthUnit.USER),
            height = Length(value = size.height, unit = LengthUnit.USER),
        )
    return SvgDocument.fromRoot(root = newRoot)
}

/** The containers between the root (excluded) and [id] (excluded), nearest first. */
private fun SvgDocument.ancestorsOf(id: NodeId): List<SvgContainer> =
    generateSequence(seed = parentOf[id]) { parentOf[it] }
        .filter { it != root.nodeId }
        .map {
            checkNotNull(value = findById(id = it)) {
                "ancestor $it not in the document"
            }.asContainerOrError(where = "ancestor $it is not a container")
        }.toList()

/** [style] with every non-inherited property (opacity, clip-path, mask, filter, …) cleared. */
private fun inheritedOnly(style: Style): Style {
    val acc = StyleAccumulator()
    presentationProps.filter { it.inherited }.forEach { copyProp(prop = it, from = style, into = acc) }
    return acc.toStyle()
}

private fun <T> copyProp(
    prop: StyleProp<T, *>,
    from: Style,
    into: StyleAccumulator,
) = prop.writeInto(into, prop.get(from))
