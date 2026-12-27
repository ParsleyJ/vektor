package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Size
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.model.internal.domain.withData
import kotlinx.collections.immutable.persistentMapOf

// The defs-epoch axis of the projection memo (split from
// ProjectGeometry.kt): the one place that decides which document nodes are
// "definitions" whose mutation must invalidate a referencing subtree's cache
// entry. Owns no projection state — a pure function of the document.

/**
 * Derive a document-wide definition epoch — a coarse integer that changes
 * whenever any `<clipPath>`, `<linearGradient>`, or `<radialGradient>`
 * definition in [doc] changes. Used as the [ProjectionKey.defsEpoch] axis.
 *
 * Walks the document once, hashing every definition node encountered via
 * [combineDefHashes]. A mutated definition produces a new node value with
 * a different hash → different epoch → cache miss on any referencing subtree,
 * even when that subtree's own value is stable. So does a change of the viewport
 * that the percentages of a definition measure ([viewportAround]), which belongs to
 * an ancestor of the definition: the walk carries it down.
 *
 * Over-invalidation (epoch bumps when an unrelated definition changes) is
 * safe: it produces unnecessary recomputation, never stale results.
 *
 * Called once per [com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry.invoke], not per node.
 */
internal fun computeDefsEpochForDoc(doc: SvgDocument): Int {
    val acc = DefsEpochAccumulator()
    acc.visitTree(doc.root, MeasuredViewport(rootViewportOf(doc.root)))
    return acc.result()
}

/**
 * The viewport around the nodes of a walk. Its hash is worked out once, when the
 * first definition that measures it asks, and not at all without one.
 *
 * It hashes the size as text. The bits of round floats are mostly zero, so that
 * different round sizes would often have the same hash.
 */
private class MeasuredViewport(
    size: Size?,
) {
    val hash: Int by lazy(LazyThreadSafetyMode.NONE) { size.toString().hashCode() }
}

/**
 * Accumulates a rolling hash of the definition nodes in a tree, and one of
 * the viewports they measure, producing a combined epoch integer via [result].
 *
 * Feed the tree via [visitTree]; call [result] once when the walk is done.
 * Not reusable across walks.
 */
private class DefsEpochAccumulator {
    private var definitions: Int = 0
    private var viewports: Int = 0

    /** Fold [node] and every node beneath it into the epoch, in document order. [viewport] is the one around [node]. */
    fun visitTree(
        node: SvgNode,
        viewport: MeasuredViewport,
    ) {
        visit(node, viewport)
        val container = node.asContainerOrNull() ?: return
        val inner = nestedViewportOf(node)?.let(::MeasuredViewport) ?: viewport
        for (child in container.children) {
            visitTree(child, inner)
        }
    }

    /** Return the combined epoch for all visited definition nodes. */
    fun result(): Int = combineDefHashes(definitions, viewports)

    /**
     * Fold [node] into the epoch if it is a definition node (`<clipPath>`,
     * `<linearGradient>`, `<radialGradient>`); silently ignore all others.
     * The exhaustive `when` ensures a new definition type forces a compile-time
     * decision about whether it should affect the epoch.
     */
    private fun visit(
        node: SvgNode,
        viewport: MeasuredViewport,
    ) {
        when (node) {
            // Definition nodes: a mutation to any of these must bump the epoch so
            // referencing subtrees re-project with the updated definition.
            // - clip-path / mask: coverage geometry changed.
            // - gradient / pattern / solidColor: paint-server values changed.
            // - filter: primitive parameters changed (stdDeviation, flood colour, …).
            // - marker: children, viewport, or orient changed.
            // When a new definition type is added, it belongs here so the epoch
            // stays consistent with the cache correctness contract.
            is SvgClipPath,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgFilter,
            is SvgSolidColor,
            is SvgMarker,
            -> {
                definitions = combineDefHashes(definitions, defHash(node))
            }

            // These two also resolve percentages against the viewport around them.
            is SvgMask,
            is SvgPattern,
            -> {
                definitions = combineDefHashes(definitions, defHash(node))
                viewports = VIEWPORTS_HASH_PRIME * viewports + viewport.hash
            }

            // Non-definition nodes: their identity does not affect the epoch.
            // <view> is definitional but NOT a paint/clip/filter definition:
            // it only affects rendering when the document is entered by view-id (a
            // separate path), so it does not participate in this paint-cache epoch.
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgGraphic,
            is SvgUse,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> {
                Unit
            }
        }
    }
}

/**
 * The hash a definition contributes to the epoch. A definition's own `data-*`
 * map is excluded: it never reaches projection output (ADR-0025 §3), so editing
 * it must not invalidate every cache entry. Data on the definition's
 * descendants still counts, because those nodes are projected.
 */
private fun defHash(node: SvgNode): Int {
    val ownDataStripped =
        if (node.data.isEmpty()) {
            node
        } else {
            node.withData(persistentMapOf())
        }
    return ownDataStripped.hashCode()
}

/** Multiplier for [combineDefHashes]' rolling hash. */
private const val DEFS_HASH_PRIME: Int = 31

/** Moves high bits from float-heavy definition hashes into lower positions before folding the next hash. */
private const val DEFS_HASH_ROTATION: Int = 11

/**
 * Multiplier for the rolling hash of the viewports. Not the 31 that the hash of a
 * text uses, with which a digit in one viewport could make up for one in another.
 */
private const val VIEWPORTS_HASH_PRIME: Int = 1_000_003

/**
 * Fold [hash] into the running epoch [acc] in document order. Rotating the
 * accumulator helps keep simultaneous edits to float-heavy definitions from
 * cancelling when their hash differences occupy the same high bits.
 */
private fun combineDefHashes(
    acc: Int,
    hash: Int,
): Int = DEFS_HASH_PRIME * acc.rotateLeft(DEFS_HASH_ROTATION) + hash
