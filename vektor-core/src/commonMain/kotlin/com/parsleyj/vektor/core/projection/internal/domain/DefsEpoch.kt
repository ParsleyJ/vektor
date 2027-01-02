package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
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
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.document.model.internal.domain.pathFromRoot
import com.parsleyj.vektor.document.model.internal.domain.withData
import com.parsleyj.vektor.document.model.sizeInBytes
import com.parsleyj.vektor.document.projection.internal.domain.nestedViewportOf
import com.parsleyj.vektor.document.projection.internal.domain.rootViewportOf
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Overflow
import kotlinx.collections.immutable.persistentMapOf
import kotlin.concurrent.Volatile

// The defs-epoch axis of the projection memo (split from
// ProjectGeometry.kt): the one place that decides which document nodes the
// projection of ANOTHER node may read, so that their mutation invalidates the
// reading subtree's cache entry. Owns no projection state — a pure function of
// the document.

/**
 * A [node] that the projection of some other node may read, and the [viewport] around it when its
 * percentages measure that ([viewportAround]), which belongs to an ancestor of the node.
 */
internal data class ReadNode(
    val node: SvgNode,
    val viewport: Size? = null,
    val frames: List<ReadFrame> = emptyList(),
)

/** A nested viewport around a node read by another projection. */
internal data class ReadFrame(
    val viewport: NestedSvgViewport,
    val overflow: Overflow?,
)

/**
 * The nodes that the projection of some other node may read by SVG id, as one
 * immutable value: equal epochs mean that every such id resolves to an equal
 * node in an equal viewport, except for the node's own `data-*` map, which is
 * left out. Used as the [ProjectionKey.defsEpoch] axis.
 *
 * Holds on to those nodes. They belong to the projected (post-cascade)
 * document, which the key of the root's own cache entry holds whole; a node
 * with data of its own is held as a copy without it. After a comparison an
 * epoch may also hold one older list of definitions (see [equals]), but never
 * another epoch, so no chain of versions builds up.
 *
 * The hash is computed once. A re-projection compares its epoch with the
 * epoch of every entry it hits, and the cascade rebuilds the nodes, so equal
 * epochs of two renders start without a common instance; [equals] therefore
 * makes the two share one list after the first full comparison, and the next
 * one is an identity check. Unequal epochs with the same hash are remembered
 * for the same reason.
 */
internal class DefsEpoch(
    nodes: List<ReadNode>,
) {
    private val hash: Int = nodes.hashCode()

    /** Replaced only by an equal list (see [equals]), so the value never changes. */
    @Volatile
    private var nodes: List<ReadNode> = nodes

    /** The last list that had the same hash and was not equal. */
    @Volatile
    private var unequal: List<ReadNode>? = null

    /** About how many bytes the nodes take, as [sizeInBytes] counts them, without pictures. */
    internal val size: Long by lazy { this.nodes.sumOf { read -> read.node.sizeInBytes(pictureBytes = { 0L }) } }

    /** How many entries of a [ProjectionCache] hold this epoch; guarded by the lock of the cache. */
    internal var entries: Int = 0

    override fun equals(other: Any?): Boolean {
        if (other !is DefsEpoch) {
            return false
        }
        val own = nodes
        val theirs = other.nodes
        if (own === theirs) {
            return true
        }
        if (hash != other.hash || theirs === unequal) {
            return false
        }
        val isEqual = own == theirs
        if (isEqual) {
            other.nodes = own
        } else {
            unequal = theirs
        }
        return isEqual
    }

    override fun hashCode(): Int = hash

    /** Whether one of the nodes has its id in [ids]. */
    internal fun containsAny(ids: Set<NodeId>): Boolean = nodes.any { read -> read.node.nodeId in ids }
}

/**
 * Collect the [DefsEpoch] of [doc], in one walk:
 * - every definition an id resolves to: `<clipPath>`, `<mask>`, `<marker>`,
 *   `<linearGradient>`, `<radialGradient>`, `<pattern>`, `<solidColor>` and
 *   `<filter>`;
 * - the target of every `<textPath>`, `<tref>` and `<feImage href="#id">`,
 *   whatever kind of node it is.
 *
 * [doc] is the document the projection reads: uses expanded, styles cascaded.
 * A target therefore carries its inherited style. Of a target's ancestors a
 * reader looks at the viewport only, and only where a definition has percentages:
 * the walk carries it down.
 *
 * Over-invalidation is safe: a change of an unrelated definition, or of a part
 * of a target that its reader ignores, causes unnecessary recomputation, never
 * stale results. When the target of a `<textPath>` or `<tref>` is in a group
 * that a `<use>` copies earlier in the document, its id resolves to the copy,
 * whose node ids are new in every render: the cache then never hits, and the
 * drawing is right.
 *
 * Called once per [com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry.invoke], not per node.
 */
internal fun computeDefsEpochForDoc(doc: SvgDocument): DefsEpoch {
    val acc = DefsEpochAccumulator(doc = doc)
    acc.visitTree(node = doc.root, viewport = rootViewportOf(root = doc.root))
    return acc.result()
}

/**
 * Collects the nodes of a [DefsEpoch] from the tree of [doc].
 *
 * Feed the tree via [visitTree]; call [result] once when the walk is done.
 * Not reusable across walks.
 */
private class DefsEpochAccumulator(
    private val doc: SvgDocument,
) {
    private val nodes: MutableList<ReadNode> = mutableListOf()
    private val targetIds: MutableSet<String> = mutableSetOf()

    /** Collect from [node] and every node beneath it, in document order. [viewport] is the one around [node]. */
    fun visitTree(
        node: SvgNode,
        viewport: Size?,
    ) {
        visit(node = node, viewport = viewport)
        val container = node.asContainerOrNull() ?: return
        val inner = nestedViewportOf(node = node) ?: viewport
        for (child in container.children) {
            visitTree(node = child, viewport = inner)
        }
    }

    /** The epoch of all visited nodes. */
    fun result(): DefsEpoch = DefsEpoch(nodes = nodes)

    /**
     * Collect [node] if it is a definition, and the targets it refers to if it
     * is an element whose projection reads them. The exhaustive `when` forces a
     * compile-time decision for a new node type.
     */
    private fun visit(
        node: SvgNode,
        viewport: Size?,
    ) {
        when (node) {
            is SvgSolidColor -> {
                addDefinition(node = node)
            }

            // These also resolve percentages against the viewport around them:
            // their own, or those of a `transform-origin` in their content.
            is SvgClipPath,
            is SvgMask,
            is SvgMarker,
            is SvgPattern,
            is SvgLinearGradient,
            is SvgRadialGradient,
            -> {
                addDefinition(node = node, viewport = viewport)
            }

            is SvgFilter -> {
                addDefinition(node = node)
                addFragmentTargets(primitives = node.primitives)
            }

            is SvgText -> {
                addRunTargets(runs = node.runs)
            }

            // <use> is expanded before projection. <view> is definitional, but it
            // only affects rendering when the document is entered by view id (a
            // separate path).
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgUse,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> {
                Unit
            }
        }
        // SvgStylable is a capability interface, not a sealed subtype narrowing.
        if (node is SvgStylable) {
            when (val filter = node.style.filter) {
                is FilterValue.Inline -> addFragmentTargets(primitives = filter.primitives)

                is FilterValue.Ref,
                null,
                -> Unit
            }
        }
    }

    /**
     * Collect the definition [node] if its id resolves to it: a definition
     * without an id, or behind an earlier node with the same id, has no reader.
     */
    private fun addDefinition(
        node: SvgNode,
        viewport: Size? = null,
    ) {
        val svgId = node.id
        if (svgId != null && doc.elementsById[svgId] == node.nodeId) {
            add(node = node, viewport = viewport)
        }
    }

    /** Collect the paths and texts that [runs] refer to, at any depth. */
    private fun addRunTargets(runs: List<SvgTextRun>) {
        for (run in runs) {
            when (run) {
                is SvgTextRun.Text -> {
                    Unit
                }

                is SvgTextRun.Tspan -> {
                    addRunTargets(runs = run.runs)
                }

                is SvgTextRun.Tref -> {
                    addTarget(svgId = run.href)
                }

                is SvgTextRun.TextPath -> {
                    addTarget(svgId = run.href)
                    addRunTargets(runs = run.runs)
                }
            }
        }
    }

    /** Collect the document fragments that `<feImage>` [primitives] draw. */
    private fun addFragmentTargets(primitives: List<FilterPrimitive>) {
        for (primitive in primitives) {
            when (primitive) {
                is FilterPrimitive.Image -> {
                    if (primitive.href.startsWith(prefix = FRAGMENT_PREFIX)) {
                        addTarget(svgId = primitive.href.removePrefix(prefix = FRAGMENT_PREFIX))
                    }
                }

                is FilterPrimitive.GaussianBlur,
                is FilterPrimitive.DropShadow,
                is FilterPrimitive.Flood,
                is FilterPrimitive.ColorMatrix,
                is FilterPrimitive.ComponentTransfer,
                is FilterPrimitive.Offset,
                is FilterPrimitive.Morphology,
                is FilterPrimitive.ConvolveMatrix,
                is FilterPrimitive.Blend,
                is FilterPrimitive.Composite,
                is FilterPrimitive.Merge,
                is FilterPrimitive.DisplacementMap,
                is FilterPrimitive.Tile,
                is FilterPrimitive.DiffuseLighting,
                is FilterPrimitive.SpecularLighting,
                is FilterPrimitive.Turbulence,
                -> {
                    Unit
                }
            }
        }
    }

    /** Collect the node that [svgId] resolves to, once however many elements refer to it. */
    private fun addTarget(svgId: String) {
        if (targetIds.add(element = svgId)) {
            doc.nodeById(svgId = svgId)?.let { target ->
                add(node = target, viewport = doc.viewportAround(nodeId = target.nodeId))
            }
        }
    }

    /**
     * Collect [node] without its own `data-*` map, which never reaches
     * projection output (ADR-0025 §3), so that editing it does not invalidate
     * every cache entry. Data on the descendants still counts.
     */
    private fun add(
        node: SvgNode,
        viewport: Size?,
    ) {
        val read =
            if (node.data.isEmpty()) {
                node
            } else {
                node.withData(data = persistentMapOf())
            }
        val chain = doc.pathFromRoot(targetId = node.nodeId).orEmpty()
        val frames = mutableListOf<ReadFrame>()
        var ancestor: SvgNode = doc.root
        for (i in chain.lastIndex downTo 1) {
            val group = ancestor.asGroupOrNull()
            group?.viewport?.let { frame ->
                frames.add(element = ReadFrame(viewport = frame, overflow = group.style.overflow))
            }
            if (i > 1) {
                val container = ancestor.asContainerOrNull() ?: break
                val index = doc.childIndexOf[chain[i - 1]] ?: break
                ancestor = container.children.getOrNull(index = index) ?: break
            }
        }
        nodes += ReadNode(node = read, viewport = viewport, frames = frames.asReversed())
    }
}
