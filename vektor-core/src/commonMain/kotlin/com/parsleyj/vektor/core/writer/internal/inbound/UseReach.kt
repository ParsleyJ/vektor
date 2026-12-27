package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style

/**
 * The elements that `<use>` draws again under another parent, and what they can inherit there.
 *
 * @property targets the elements a `<use>` names.
 * @property donors the styles of the elements whose colour can meet another opacity than their own: every
 *   `<use>`, and every element around a `<use>`, a target or a context paint. A target inherits from no
 *   other element, wherever it is drawn. A context paint takes the colour of the `<use>`, or the inherited
 *   one when the `<use>` has none. Empty in a document without `<use>`.
 */
internal data class UseReach(
    val targets: Set<NodeId>,
    val donors: Map<NodeId, Style>,
)

internal fun useReach(doc: SvgDocument): UseReach {
    val scan = UseScan()
    scan.visit(doc.root, parent = null)
    return scan.reach(doc)
}

/** Collects from the elements the writer writes; the content of a dropped element counts for nothing. */
private class UseScan {
    private val parents: MutableMap<NodeId, NodeId?> = mutableMapOf()
    private val styles: MutableMap<NodeId, Style> = mutableMapOf()
    private val uses: MutableList<SvgUse> = mutableListOf()
    private val aroundContextPaints: MutableList<NodeId?> = mutableListOf()

    internal fun visit(
        node: SvgNode,
        parent: NodeId?,
    ) {
        when (node) {
            is SvgMarker, is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
            is SvgTitle, is SvgDesc, is SvgMetadata,
            -> {
                Unit
            }

            // A tile inherits from the elements around the pattern, which has no style of its own.
            is SvgPattern -> {
                for (child in node.tile) {
                    visit(child, parent)
                }
            }

            is SvgContainer -> {
                add(node, parent)
                for (child in node.children) {
                    visit(child, node.nodeId)
                }
            }

            is SvgUse -> {
                add(node, parent)
                uses += node
            }

            is SvgText -> {
                add(node, parent)
                if (node.runs.any { anyStyle(it, ::hasContextPaint) }) {
                    aroundContextPaints += node.nodeId
                }
            }

            is SvgGraphic -> {
                add(node, parent)
            }
        }
    }

    internal fun reach(doc: SvgDocument): UseReach {
        if (uses.isEmpty()) {
            return UseReach(emptySet(), emptyMap())
        }
        val targets = uses.mapNotNull { doc.nodeById(it.href)?.nodeId }.filter { it in parents }.toSet()
        val donors = mutableMapOf<NodeId, Style>()
        for (start in uses.map { it.nodeId } + targets.map { parents[it] } + aroundContextPaints) {
            var id = start
            while (id != null && id !in donors) {
                donors[id] = styles.getValue(id)
                id = parents[id]
            }
        }
        return UseReach(targets, donors)
    }

    private fun add(
        node: SvgStylable,
        parent: NodeId?,
    ) {
        parents[node.nodeId] = parent
        styles[node.nodeId] = node.style
        if (hasContextPaint(node.style)) {
            aroundContextPaints += parent
        }
    }
}

private val CONTEXT_PAINTS: Set<Paint> = setOf(Paint.ContextFill, Paint.ContextStroke)

private fun hasContextPaint(style: Style): Boolean = style.fill in CONTEXT_PAINTS || style.stroke in CONTEXT_PAINTS

/** True when [test] holds for the style of [run] or of a run in it. */
internal fun anyStyle(
    run: SvgTextRun,
    test: (Style) -> Boolean,
): Boolean =
    when (run) {
        is SvgTextRun.Text -> false
        is SvgTextRun.Tspan -> test(run.style) || run.runs.any { anyStyle(it, test) }
        is SvgTextRun.Tref -> test(run.style)
        is SvgTextRun.TextPath -> test(run.style) || run.runs.any { anyStyle(it, test) }
    }
