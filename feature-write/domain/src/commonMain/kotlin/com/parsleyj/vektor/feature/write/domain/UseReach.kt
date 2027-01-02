package com.parsleyj.vektor.feature.write.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style

/**
 * The elements that `<use>` and markers draw again at another place, and what they can take from there.
 *
 * @property targets the elements a `<use>` names.
 * @property donors the styles of the elements whose colour can meet another opacity than their own: every
 *   `<use>`, and every element around a `<use>`, a target or a context paint. A target inherits from no
 *   other element, wherever it is drawn. A context paint takes the colour of the `<use>`, or the inherited
 *   one when the `<use>` has none. In a marker, which can also inherit it, it takes the colour of the
 *   marked shape, so with markers and a context paint every graphic is a donor. Empty in a document with neither.
 */
@InternalVektorApi
public data class UseReach(
    val targets: Set<NodeId>,
    val donors: Map<NodeId, Style>,
)

/** Finds the elements that `<use>` and markers draw again, and the styles they can take colour from. */
@InternalVektorApi
public fun useReach(doc: SvgDocument): UseReach {
    val scan = UseScan()
    scan.visit(node = doc.root, parent = null)
    return scan.reach(doc = doc)
}

/** Collects from the elements the writer writes; the content of a dropped element counts for nothing. */
private class UseScan {
    private val parents: MutableMap<NodeId, NodeId?> = mutableMapOf()
    private val styles: MutableMap<NodeId, Style> = mutableMapOf()
    private val uses: MutableList<SvgUse> = mutableListOf()
    private val graphics: MutableList<NodeId> = mutableListOf()
    private val aroundContextPaints: MutableList<NodeId?> = mutableListOf()
    private var hasMarkerElement: Boolean = false

    internal fun visit(
        node: SvgNode,
        parent: NodeId?,
    ) {
        when (node) {
            is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
            is SvgTitle, is SvgDesc, is SvgMetadata,
            -> {
                Unit
            }

            is SvgPattern -> {
                add(node = node, parent = parent)
                for (child in node.tile) {
                    visit(node = child, parent = node.nodeId)
                }
            }

            is SvgMarker -> {
                visitContainer(node = node, parent = parent)
                hasMarkerElement = true
            }

            is SvgContainer -> {
                visitContainer(node = node, parent = parent)
            }

            is SvgUse -> {
                add(node = node, parent = parent)
                uses += node
            }

            is SvgText -> {
                add(node = node, parent = parent)
                if (node.runs.any { anyStyle(run = it, test = ::hasContextPaint) }) {
                    aroundContextPaints += node.nodeId
                }
            }

            is SvgGraphic -> {
                add(node = node, parent = parent)
                graphics += node.nodeId
            }
        }
    }

    internal fun reach(doc: SvgDocument): UseReach {
        val targets = uses.mapNotNull { doc.nodeById(svgId = it.href)?.nodeId }.filter { it in parents }.toSet()
        val donors = mutableMapOf<NodeId, Style>()
        for (start in startsOfUses(targets = targets) + startsOfMarkers()) {
            var id = start
            while (id != null && id !in donors) {
                donors[id] = styles.getValue(key = id)
                id = parents[id]
            }
        }
        return UseReach(targets = targets, donors = donors)
    }

    private fun visitContainer(
        node: SvgContainer,
        parent: NodeId?,
    ) {
        add(node = node, parent = parent)
        for (child in node.children) {
            visit(node = child, parent = node.nodeId)
        }
    }

    private fun startsOfUses(targets: Set<NodeId>): List<NodeId?> =
        if (uses.isEmpty()) {
            emptyList()
        } else {
            uses.map { it.nodeId } + targets.map { parents[it] } + aroundContextPaints
        }

    private fun startsOfMarkers(): List<NodeId?> =
        if (hasMarkerElement && aroundContextPaints.isNotEmpty() && styles.values.any(predicate = ::hasMarker)) {
            graphics + aroundContextPaints
        } else {
            emptyList()
        }

    private fun add(
        node: SvgStylable,
        parent: NodeId?,
    ) {
        parents[node.nodeId] = parent
        styles[node.nodeId] = node.style
        if (hasContextPaint(style = node.style)) {
            aroundContextPaints += parent
        }
    }
}

private val CONTEXT_PAINTS: Set<Paint> = setOf(Paint.ContextFill, Paint.ContextStroke)

private fun hasContextPaint(style: Style): Boolean = style.fill in CONTEXT_PAINTS || style.stroke in CONTEXT_PAINTS

private fun hasMarker(style: Style): Boolean =
    listOf(style.markerStart, style.markerMid, style.markerEnd).any {
        !it.isNullOrEmpty()
    }

/** True when [test] holds for the style of [run] or of a run in it. */
internal fun anyStyle(
    run: SvgTextRun,
    test: (Style) -> Boolean,
): Boolean =
    when (run) {
        is SvgTextRun.Text -> false
        is SvgTextRun.Tspan -> test(run.style) || run.runs.any { anyStyle(run = it, test = test) }
        is SvgTextRun.Tref -> test(run.style)
        is SvgTextRun.TextPath -> test(run.style) || run.runs.any { anyStyle(run = it, test = test) }
    }
