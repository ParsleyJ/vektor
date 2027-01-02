package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.indexInto
import com.parsleyj.vektor.document.model.internal.domain.pathFromRoot
import com.parsleyj.vektor.document.model.internal.domain.svgIdIndexOf
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * The parsed, in-memory model of an SVG document — the value type that
 * flows from the parser into the projection pipeline.
 *
 * Holds the immutable [root] plus two internal indices keyed on
 * [NodeId]: [parentOf] maps every non-root node to its parent's id;
 * [childIndexOf] maps every non-root node to its zero-based position
 * within its parent's `children` list. Together they give an O(depth)
 * find-and-rebuild for the mutation API ([set], [append], [remove],
 * [replace]) without having to walk the tree from the root.
 *
 * Instances live behind an `internal` constructor — consumers obtain
 * an [SvgDocument] through `Build.document(...)` or by parsing.
 *
 * Ownership/threading: an instance is immutable — edits return a new
 * document rather than mutating this one — so one instance may be shared
 * and read from multiple threads (the lazily built id index is
 * synchronized on first use); keep no mutable per-document state outside it.
 */
public class SvgDocument internal constructor(
    /** The single `<svg>` root of the document. */
    public val root: SvgSvg,
    @InternalVektorApi
    public val parentOf: PersistentMap<NodeId, NodeId>,
    @InternalVektorApi
    public val childIndexOf: PersistentMap<NodeId, Int>,
    @InternalVektorApi
    public val svgIdLazy: Lazy<Map<String, NodeId>>,
    /**
     * Whether a [NodeId] may stand in more than one place, as between the two steps of
     * a swap by [replace]. The index then has the last of its places only.
     */
    @InternalVektorApi
    public val holdsNodeTwice: Boolean,
) {
    /**
     * Every SVG string `id` in the document, mapped to the [NodeId] of the node
     * carrying it; the FIRST occurrence of a duplicated id wins (SVG ids are
     * unique by contract — duplicates are author error). Built lazily on first
     * reference resolution and cached for the document's lifetime. Documents are
     * immutable: an edit mints a new document whose index is carried over when
     * the edit cannot change which NodeId an id maps to, and rebuilt otherwise.
     * Resolve to a node through [nodeById]; this is the single resolution surface
     * for every `url(#id)` / `href="#id"` reference form.
     */
    @InternalVektorApi
    public val elementsById: Map<String, NodeId>
        get() = svgIdLazy.value

    /** The node carrying SVG id [svgId] under the same first-occurrence-wins rule as [elementsById]. */
    @InternalVektorApi
    public fun nodeById(svgId: String): SvgNode? = elementsById[svgId]?.let { findById(id = it) }

    /**
     * Look up a node by its [NodeId]. O(depth-of-node) when present.
     * Returns `null` when [id] is not in this document.
     */
    public fun findById(id: NodeId): SvgNode? {
        if (id == root.nodeId) {
            return root
        }
        val chain = pathFromRoot(targetId = id) ?: return null
        // Walk root→target using childIndexOf at each step.
        var node: SvgNode = root
        for (i in chain.size - 2 downTo 0) {
            val container = node.asContainerOrNull() ?: return null
            val idx = childIndexOf[chain[i]] ?: return null
            if (idx !in 0 until container.children.size) {
                return null
            }
            node = container.children[idx]
        }
        return node
    }

    /**
     * Find a node by its SVG `id="..."` string attribute, or `null`
     * when no node carries [svgId]. Duplicated ids resolve to the
     * first occurrence in document order. A `<tspan>` is a run of its
     * `<text>`, not a node, so its id ([SvgTextRun.Tspan.id]) is never
     * found here and hides no node. Cost: an O(1) index lookup
     * plus O(depth) node resolution; the lazy index is built on the
     * first call and cached per document instance.
     */
    public fun getElementById(svgId: String): SvgNode? = nodeById(svgId = svgId)

    /**
     * The `<clipPath>` carrying [svgId], or `null` when no node has that id
     * OR the id maps to a non-clipPath node. The single typed resolution
     * surface for `clip-path: url(#id)` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index).
     */
    @InternalVektorApi
    public fun clipPathById(svgId: String): SvgClipPath? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgClipPath -> target

            // Every non-clipPath node (and a missing id) resolves to null.
            // Folded onto SvgGraphic / SvgGradient so the dead arms list
            // intermediate sealed types, not every leaf; the five sibling
            // non-clipPath nodes (SvgSvg, SvgG, SvgDefs, SvgSymbol, SvgFilter)
            // stay explicit so a new SvgContainer subtype — which could itself
            // be clip-like — still breaks this branch at compile time.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgMask,
            is SvgMarker,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * Return the [SvgMask] identified by [svgId], or `null` when no node
     * carries that SVG string id OR the id resolves to a non-mask node.
     *
     * The single typed resolution surface for `mask="url(#id)"` —
     * [MaskProjection.project] calls this; callers branch on `null`
     * (missing or wrong-type id) without inspecting the node's runtime
     * type. Cost: an O(1) index lookup plus O(depth) node resolution
     * (shares the lazy [elementsById] index; the index caches for the
     * document's lifetime).
     * Mirrors [clipPathById].
     */
    @InternalVektorApi
    public fun maskById(svgId: String): SvgMask? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgMask -> target

            // Every non-mask node (and a missing id) resolves to null.
            // The sibling containers stay explicit so a new SvgContainer
            // subtype — which could itself be mask-like — still breaks this
            // branch at compile time; the rest folds onto the sealed
            // sub-interfaces.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMarker,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * Return the [SvgMarker] identified by [svgId], or `null` when no node
     * carries that SVG string id OR the id resolves to a non-marker node.
     *
     * The single typed resolution surface for `marker-start`/`marker-mid`/
     * `marker-end: url(#id)` — the marker-placement stage calls
     * this; callers branch on `null` (missing or wrong-type id) without
     * inspecting the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the lazy [elementsById] index; the
     * index caches for the document's lifetime). Mirrors [maskById] / [clipPathById].
     */
    @InternalVektorApi
    public fun markerById(svgId: String): SvgMarker? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgMarker -> target

            // Every non-marker node (and a missing id) resolves to null.
            // The sibling containers stay explicit so a new SvgContainer
            // subtype — which could itself be marker-like — still breaks this
            // branch at compile time; the rest folds onto the sealed
            // sub-interfaces.
            null,
            is SvgGraphic,
            is SvgGradient,
            is SvgPattern,
            is SvgUse,
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMask,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<filter>` carrying [svgId], or `null` when no node has that id
     * OR the id maps to a non-filter node. The single typed resolution
     * surface for `filter: url(#id)` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index). Mirrors
     * [clipPathById] / [gradientById].
     */
    @InternalVektorApi
    public fun filterById(svgId: String): SvgFilter? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgFilter -> target

            // Every non-filter node (and a missing id) resolves to null.
            // SvgFilter is not SvgStylable, so the whole stylable world
            // (shapes, containers incl. clipPath, <use>) folds onto one
            // arm; the non-stylable gradient and a11y nodes stay explicit
            // so a new non-stylable SvgNode subtype still breaks this branch at
            // compile time.
            null,
            is SvgStylable,
            is SvgGradient,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The gradient paint server (`<linearGradient>` / `<radialGradient>`)
     * carrying [svgId], or `null` for a missing id or a non-gradient node.
     * The single typed resolution surface for `fill: url(#id)` /
     * `stroke: url(#id)` — callers branch on the `null`, never on the node's
     * runtime type. Cost: an O(1) index lookup plus O(depth) node
     * resolution (shares the cached [getElementById] index).
     *
     * Gotcha: a `null` return CONFLATES "no such id" with "id present but not
     * a gradient". A caller that must tell the two apart (e.g. to emit
     * distinct diagnostics) does so itself via a presence check against
     * [getElementById] — this accessor deliberately does not surface the
     * distinction.
     */
    @InternalVektorApi
    public fun gradientById(svgId: String): SvgGradient? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgLinearGradient,
            is SvgRadialGradient,
            -> target

            // Every non-gradient node (and a missing id) resolves to null.
            // No gradient is an SvgStylable, so the whole stylable world
            // (shapes, containers, <use>) folds onto one arm; the non-stylable
            // a11y nodes and the
            // definitional <filter> stay explicit.
            null,
            is SvgStylable,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<pattern>` paint server carrying [svgId], or `null` for a missing
     * id or a non-pattern node. The typed resolution surface for
     * `fill: url(#id)` / `stroke: url(#id)` when the target is a pattern —
     * mirrors [gradientById]. Cost: an O(1) index lookup plus O(depth)
     * node resolution.
     */
    @InternalVektorApi
    public fun patternById(svgId: String): SvgPattern? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgPattern -> target

            // Every non-pattern node (and a missing id) resolves to null.
            null,
            is SvgStylable,
            is SvgGradient,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<text>` element carrying [svgId], or `null` when no node has that
     * id OR the id maps to a non-text node. The single typed resolution
     * surface for `<tref xlink:href="#id">` — callers branch on the `null`,
     * never on the node's runtime type. Cost: an O(1) index lookup plus
     * O(depth) node resolution (shares the cached [getElementById] index). Mirrors
     * [clipPathById] / [gradientById].
     */
    @InternalVektorApi
    public fun textById(svgId: String): SvgText? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgText -> target

            // Every non-text node (and a missing id) resolves to null.
            // SvgText is a graphics leaf (SvgGraphic); the remaining SvgGraphic
            // leaves plus all containers, definitional nodes, and a11y nodes
            // fold onto their sealed sub-interfaces so a new graphics leaf still
            // breaks compilation here, while a new non-graphic SvgNode leaf
            // (uncovered) forces a compile-time decision in exactly one place.
            null,
            is SvgContainer,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /**
     * The `<path>` element carrying [svgId], or `null` when no node has that
     * id OR the id maps to a non-path node. The single typed resolution
     * surface for `<textPath xlink:href="#id">` — the text-flattening stage
     * calls this during projection (where the document id-map is available)
     * to bake the referenced geometry into the projected text model; callers
     * branch on the `null`, never on the node's runtime type. Cost: an O(1)
     * index lookup plus O(depth) node resolution (shares the cached
     * [getElementById] index).
     * Mirrors [textById] (both targets are [SvgGraphic] leaves).
     *
     * Currently only `<path>` is a valid `<textPath>` reference target.
     * SVG also permits basic shapes (`<rect>`, `<circle>`, …) as textPath
     * references; resolving those to path geometry is not currently supported and a
     * non-path id resolves to `null` here.
     */
    @InternalVektorApi
    public fun pathById(svgId: String): SvgPath? =
        when (val target = nodeById(svgId = svgId)) {
            is SvgPath -> target

            // Every non-path node (and a missing id) resolves to null. SvgPath
            // is a graphics leaf (SvgGraphic); the remaining SvgGraphic leaves
            // plus all containers, definitional nodes, and a11y nodes fold onto
            // their sealed sub-interfaces so a new graphics leaf still breaks
            // compilation here, while a new non-graphic SvgNode leaf (uncovered)
            // forces a compile-time decision in exactly one place. Mirrors
            // textById.
            null,
            is SvgContainer,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgText,
            is SvgImage,
            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> null
        }

    /** Visit every node in document order (root, then children, depth-first). */
    public fun walk(visit: (SvgNode) -> Unit) {
        walkNode(node = root, visit = visit)
    }

    private fun walkNode(
        node: SvgNode,
        visit: (SvgNode) -> Unit,
    ) {
        visit(node)
        if (node is SvgContainer) {
            for (child in node.children) {
                walkNode(node = child, visit = visit)
            }
        }
    }

    /** Factories for documents built from an SVG root or used as placeholders. */
    public companion object {
        /**
         * An empty document — a root `<svg>` with no `viewBox` and
         * no children. Kept as the existing test-harness stand-in
         * (`SuiteHarness`, `HeadlessJvmRasterizeTest`) until those
         * grow real fixtures.
         */
        public fun placeholder(): SvgDocument {
            val root =
                SvgSvg(
                    nodeId = NodeId.mint(),
                    viewBox = null,
                    children = persistentListOf(),
                )
            return fromRoot(root = root)
        }

        /**
         * Wrap [root] in an [SvgDocument], building the parent and
         * child-index maps by walking the tree once.
         */
        @InternalVektorApi
        public fun fromRoot(
            root: SvgSvg,
            svgIds: Lazy<Map<String, NodeId>>? = null,
        ): SvgDocument {
            val parents = persistentMapOf<NodeId, NodeId>().builder()
            val indices = persistentMapOf<NodeId, Int>().builder()
            val holdsPlacedNode = indexInto(node = root, parents = parents, indices = indices)
            return SvgDocument(
                root = root,
                parentOf = parents.build(),
                childIndexOf = indices.build(),
                svgIdLazy = svgIds ?: lazy { svgIdIndexOf(root = root) },
                holdsNodeTwice = holdsPlacedNode || root.nodeId in parents,
            )
        }
    }
}
