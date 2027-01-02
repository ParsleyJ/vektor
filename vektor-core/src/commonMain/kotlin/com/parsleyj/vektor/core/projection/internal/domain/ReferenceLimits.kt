package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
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
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withChildrenOf
import com.parsleyj.vektor.document.model.internal.domain.withRuns
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.mapPainters
import com.parsleyj.vektor.document.style.internal.domain.paintsOnly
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
    val root = ReferenceLimiter(doc = doc, expansion = expansion).limited(root = doc.root)
    return if (root === doc.root) {
        doc
    } else {
        SvgDocument.fromRoot(root = root)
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

    private val paints = PaintChains(doc = doc)

    private var countedInVain = 0L

    /** What the references that were counted once add every further time. */
    private val repeated = mutableMapOf<Reference, Extent>()

    /** The level from which on a reference is known not to fit, so that it is not counted for every element. */
    private val refusedFrom = mutableMapOf<Reference, Int>()

    public fun limited(root: SvgSvg): SvgSvg {
        val style = limited(style = root.style, references = root.style.references(vertices = 0), level = ROOT_LEVEL)
        val children = root.children.mapSharing { limited(node = it, level = ROOT_LEVEL + 1) }
        return if (style === root.style && children === root.children) {
            root
        } else {
            root.withStyleOf(style = style).withChildrenOf(newChildren = children)
        }
    }

    private fun limited(
        node: SvgNode,
        level: Int,
    ): SvgNode =
        when (node) {
            is SvgSvg -> {
                limitedContainer(node = node, level = level)
            }

            is SvgG -> {
                limitedContainer(node = node, level = level)
            }

            is SvgText -> {
                limitedText(node = node, level = level)
            }

            is SvgGraphic -> {
                limitedGraphic(node = node, level = level)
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
        if (isSkipped(node = node)) {
            return node
        }
        val style = limited(style = node.style, references = node.style.references(vertices = 0), level = level)
        val children = node.children.mapSharing { limited(node = it, level = level + 1) }
        return if (style === node.style && children === node.children) {
            node
        } else {
            node.withChildren(newChildren = children).withStyle(style = style)
        }
    }

    private fun limitedGraphic(
        node: SvgGraphic,
        level: Int,
    ): SvgNode {
        if (isSkipped(node = node)) {
            return node
        }
        val style =
            limited(
                style = node.style,
                references = node.style.references(vertices = verticesOf(node = node)),
                level = level,
            )
        return if (style === node.style) {
            node
        } else {
            node.withStyle(style = style)
        }
    }

    private fun limitedText(
        node: SvgText,
        level: Int,
    ): SvgNode {
        if (isSkipped(node = node)) {
            return node
        }
        val painted =
            limited(
                style = node.style,
                references =
                    node.style.references(vertices = 0) + node.style.paintReferences(),
                level = level,
            )
        val style = painted.changeLines { limited(style = it, references = it.paintReferences(), level = level) }
        val runs = limited(runs = node.runs, style = style, level = level)
        return if (style === node.style && runs === node.runs) {
            node
        } else {
            node.withRuns(runs = runs).withStyleOf(style = style)
        }
    }

    private fun limited(
        style: Style,
        references: List<Reference>,
        level: Int,
    ): Style =
        references.fold(initial = style) { kept, reference ->
            if (admits(reference = reference, style = kept, level = level)) {
                kept
            } else {
                kept.without(kind = reference.kind)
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
                    val own = limitedPart(own = run.style, around = style, level = level)
                    val inner =
                        limited(
                            runs = run.runs,
                            style = style.paintsOfPart(own = own) ?: style,
                            level =
                                level + 1,
                        )
                    if (own === run.style && inner === run.runs) {
                        run
                    } else {
                        run.copy(style = own, runs = inner)
                    }
                }

                is SvgTextRun.Tref -> {
                    if (admits(
                            reference = Reference(kind = ReferenceKind.TREF, id = run.href),
                            style = style,
                            level = level,
                        )
                    ) {
                        val own = limitedPart(own = run.style, around = style, level = level)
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
                    val own = limitedPart(own = run.style, around = style, level = level)
                    val inner =
                        limited(
                            runs = run.runs,
                            style = style.paintsOfPart(own = own) ?: style,
                            level =
                                level + 1,
                        )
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
        val painted = around.paintsOfPart(own = own) ?: return own
        val kept = limited(style = painted, references = painted.paintReferences(), level = level)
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
        if (reference.dependsOn(host = style)) {
            return admitsNew(reference = reference, style = style, level = level)
        }
        val refusedLevel = refusedFrom[reference]
        if (refusedLevel != null && level >= refusedLevel) {
            return false
        }
        val known = repeated[reference]
        val isAdmitted =
            if (known == null) {
                admitsNew(reference = reference, style = style, level = level)
            } else {
                expansion.admits(replacement = known, level = level + LEVELS_TO_DEFINED_CONTENT)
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
        val count = ReferenceCount(doc = doc, expansion = expansion, hostLevel = level, built = built, paints = paints)
        val isAdmitted =
            expansion.admits(
                replacement = count.measure(reference = reference, style = style),
                level =
                    level + LEVELS_TO_DEFINED_CONTENT,
            )
        if (!isAdmitted) {
            countedInVain += count.free.elements + count.free.parts
        }
        if (isAdmitted || countedInVain > MAX_COUNTED_IN_VAIN) {
            built += count.firstBuilt
        }
        if (isAdmitted && !reference.dependsOn(host = style)) {
            repeated[reference] = count.repeated
        }
        return isAdmitted
    }
}

/** This style with [change] made to the paints of the lines that elements around the text declare, once for each paint. */
private fun Style.changeLines(change: (Style) -> Style): Style {
    val own = paintsOnly()
    val known = mutableMapOf(own to own)
    val lines = textDecoration?.mapPainters { known.getOrPut(key = it) { change(it) } }
    return if (lines === textDecoration) {
        this
    } else {
        copy(textDecoration = lines)
    }
}

/** Whether what this builds depends on the [host] style: a marker can show the patterns and gradients of the shape it is on. */
private fun Reference.dependsOn(host: Style): Boolean =
    kind in MARKERS && host.references(vertices = 1).any { it.kind in PAINTS }

/** Maps each element or leaves it out where [transform] is `null`; this list itself when that changes nothing. */
private inline fun <T : Any> ImmutableList<T>.mapSharing(transform: (T) -> T?): ImmutableList<T> {
    var changed: MutableList<T>? = null
    for (index in indices) {
        val mapped = transform(this[index])
        if (changed == null && mapped !== this[index]) {
            changed = subList(fromIndex = 0, toIndex = index).toMutableList()
        }
        if (mapped != null) {
            changed?.add(element = mapped)
        }
    }
    return changed?.toPersistentList() ?: this
}
