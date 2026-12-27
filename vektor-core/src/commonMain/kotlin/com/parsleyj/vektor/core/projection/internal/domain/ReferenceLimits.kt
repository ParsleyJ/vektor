package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.withChildren
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.mapPainters
import com.parsleyj.vektor.core.style.internal.domain.paintsOnly
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList

/**
 * Leaves out of the expanded and cascaded [doc] the references that [expansion]
 * has no room for. [ProjectGeometry] builds a mask, a clip path, a pattern, a
 * marker, a filter and the text of a `<tref>` again for every element that
 * refers to it, so these multiply like `<use>` does and share its limits.
 *
 * An element whose reference does not fit is drawn as if the definition were
 * missing: without the mask, clip path, filter or marker, with the fallback of
 * its paint or none, without the text. A definition is never built in part.
 *
 * Every projection of a document counts again and in document order, so it
 * leaves out the same and reports the same. What fits is returned unchanged.
 */
internal fun limitReferences(
    doc: SvgDocument,
    expansion: Expansion,
): SvgDocument {
    val root = ReferenceLimiter(doc, expansion).limited(doc.root)
    return if (root === doc.root) {
        doc
    } else {
        SvgDocument.fromRoot(root)
    }
}

/** The level of the root `<svg>`. */
private const val ROOT_LEVEL: Int = 1

/**
 * How many elements and parts may be counted for references that are refused
 * after all. Until then their definitions stay free for the next one; after it
 * they count as built, or a file could have the same content counted for each
 * of thousands of references.
 */
private const val MAX_COUNTED_IN_VAIN: Long = 100_000

private val MARKERS = setOf(ReferenceKind.MARKER_START, ReferenceKind.MARKER_MID, ReferenceKind.MARKER_END)

private val PAINTS = setOf(ReferenceKind.FILL, ReferenceKind.STROKE)

private class ReferenceLimiter(
    private val doc: SvgDocument,
    private val expansion: Expansion,
) {
    /** The definitions that an admitted reference builds. */
    private val built = mutableSetOf<String>()

    private val paints = PaintChains(doc)

    private var countedInVain = 0L

    /** What the references that were counted once add every further time. */
    private val repeated = mutableMapOf<Reference, Extent>()

    /** The level from which on a reference is known not to fit, so that it is not counted for every element. */
    private val refusedFrom = mutableMapOf<Reference, Int>()

    public fun limited(root: SvgSvg): SvgSvg {
        val style = limited(root.style, root.style.references(vertices = 0), ROOT_LEVEL)
        val children = root.children.mapSharing { limited(it, ROOT_LEVEL + 1) }
        return if (style === root.style && children === root.children) {
            root
        } else {
            root.copy(style = style, children = children)
        }
    }

    private fun limited(
        node: SvgNode,
        level: Int,
    ): SvgNode =
        when (node) {
            is SvgSvg -> {
                limitedContainer(node, level)
            }

            is SvgG -> {
                limitedContainer(node, level)
            }

            is SvgText -> {
                limitedText(node, level)
            }

            is SvgGraphic -> {
                limitedGraphic(node, level)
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
                node
            }
        }

    private fun limitedContainer(
        node: SvgContainer,
        level: Int,
    ): SvgNode {
        if (isSkipped(node)) {
            return node
        }
        val style = limited(node.style, node.style.references(vertices = 0), level)
        val children = node.children.mapSharing { limited(it, level + 1) }
        return if (style === node.style && children === node.children) {
            node
        } else {
            node.withChildren(children).withStyle(style)
        }
    }

    private fun limitedGraphic(
        node: SvgGraphic,
        level: Int,
    ): SvgNode {
        if (isSkipped(node)) {
            return node
        }
        val style = limited(node.style, node.style.references(verticesOf(node)), level)
        return if (style === node.style) {
            node
        } else {
            node.withStyle(style)
        }
    }

    private fun limitedText(
        node: SvgText,
        level: Int,
    ): SvgNode {
        if (isSkipped(node)) {
            return node
        }
        val painted = limited(node.style, node.style.references(vertices = 0) + node.style.paintReferences(), level)
        val style = painted.changeLines { limited(it, it.paintReferences(), level) }
        val runs = limited(node.runs, style, level)
        return if (style === node.style && runs === node.runs) {
            node
        } else {
            node.copy(style = style, runs = runs)
        }
    }

    private fun limited(
        style: Style,
        references: List<Reference>,
        level: Int,
    ): Style =
        references.fold(style) { kept, reference ->
            if (admits(reference, kept, level)) {
                kept
            } else {
                kept.without(reference.kind)
            }
        }

    private fun limited(
        runs: ImmutableList<SvgTextRun>,
        style: Style,
        level: Int,
    ): ImmutableList<SvgTextRun> =
        runs.mapSharing { run ->
            when (run) {
                is SvgTextRun.Text -> {
                    run
                }

                is SvgTextRun.Tspan -> {
                    val own = limitedPart(run.style, style, level)
                    val inner = limited(run.runs, style.paintsOfPart(own) ?: style, level + 1)
                    if (own === run.style && inner === run.runs) {
                        run
                    } else {
                        run.copy(style = own, runs = inner)
                    }
                }

                is SvgTextRun.Tref -> {
                    if (admits(Reference(ReferenceKind.TREF, run.href), style, level)) {
                        val own = limitedPart(run.style, style, level)
                        if (own === run.style) {
                            run
                        } else {
                            run.copy(style = own)
                        }
                    } else {
                        null
                    }
                }

                is SvgTextRun.TextPath -> {
                    val own = limitedPart(run.style, style, level)
                    val inner = limited(run.runs, style.paintsOfPart(own) ?: style, level + 1)
                    if (own === run.style && inner === run.runs) {
                        run
                    } else {
                        run.copy(style = own, runs = inner)
                    }
                }
            }
        }

    /** The [own] style of a part of a text inside one with the style [around], without the paints there is no room for. */
    private fun limitedPart(
        own: Style,
        around: Style,
        level: Int,
    ): Style {
        val painted = around.paintsOfPart(own) ?: return own
        val kept = limited(painted, painted.paintReferences(), level)
        return if (kept === painted) {
            own
        } else {
            own.copy(fill = kept.fill, stroke = kept.stroke)
        }
    }

    private fun admits(
        reference: Reference,
        style: Style,
        level: Int,
    ): Boolean {
        if (reference.dependsOn(style)) {
            return admitsNew(reference, style, level)
        }
        val refusedLevel = refusedFrom[reference]
        if (refusedLevel != null && level >= refusedLevel) {
            return false
        }
        val known = repeated[reference]
        val isAdmitted =
            if (known == null) {
                admitsNew(reference, style, level)
            } else {
                expansion.admits(known, level + LEVELS_TO_DEFINED_CONTENT)
            }
        if (!isAdmitted) {
            refusedFrom[reference] =
                if (expansion.isExhausted) {
                    ROOT_LEVEL
                } else {
                    level
                }
        }
        return isAdmitted
    }

    private fun admitsNew(
        reference: Reference,
        style: Style,
        level: Int,
    ): Boolean {
        val count = ReferenceCount(doc, expansion, level, built, paints)
        val isAdmitted = expansion.admits(count.measure(reference, style), level + LEVELS_TO_DEFINED_CONTENT)
        if (!isAdmitted) {
            countedInVain += count.free.elements + count.free.parts
        }
        if (isAdmitted || countedInVain > MAX_COUNTED_IN_VAIN) {
            built += count.firstBuilt
        }
        if (isAdmitted && !reference.dependsOn(style)) {
            repeated[reference] = count.repeated
        }
        return isAdmitted
    }
}

/** This style with [change] made to the paints of the lines that elements around the text declare, once for each paint. */
private fun Style.changeLines(change: (Style) -> Style): Style {
    val own = paintsOnly()
    val known = mutableMapOf(own to own)
    val lines = textDecoration?.mapPainters { known.getOrPut(it) { change(it) } }
    return if (lines === textDecoration) {
        this
    } else {
        copy(textDecoration = lines)
    }
}

/** Whether what this builds depends on the [host] style: a marker can show the patterns and gradients of the shape it is on. */
private fun Reference.dependsOn(host: Style): Boolean = kind in MARKERS && host.references(vertices = 1).any { it.kind in PAINTS }

/** Maps each element or leaves it out where [transform] is `null`; this list itself when that changes nothing. */
private inline fun <T : Any> ImmutableList<T>.mapSharing(transform: (T) -> T?): ImmutableList<T> {
    var changed: MutableList<T>? = null
    for (index in indices) {
        val mapped = transform(this[index])
        if (changed == null && mapped !== this[index]) {
            changed = subList(0, index).toMutableList()
        }
        if (mapped != null) {
            changed?.add(mapped)
        }
    }
    return changed?.toPersistentList() ?: this
}
