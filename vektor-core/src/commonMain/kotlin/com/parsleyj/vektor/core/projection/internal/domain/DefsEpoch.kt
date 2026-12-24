package com.parsleyj.vektor.core.projection.internal.domain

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
import com.parsleyj.vektor.core.model.internal.domain.withData
import kotlinx.collections.immutable.persistentMapOf

// The defs-epoch axis of the projection memo (split from
// ProjectGeometry.kt): the one place that decides which document nodes are
// "definitions" whose mutation must invalidate a referencing subtree's cache
// entry. Owns no projection state — a pure function of the document.

/**
 * Derive a document-wide definition epoch — a coarse integer that changes
 * whenever any `<clipPath>`, `<mask>`, `<linearGradient>`, `<radialGradient>`,
 * `<pattern>`, `<solidColor>`, `<filter>` or `<marker>` definition in [doc]
 * changes. Used as the [ProjectionKey.defsEpoch] axis.
 *
 * Walks the document once, hashing every definition node encountered via
 * [combineDefHashes]. A mutated definition produces a new node value with
 * a different hash → different epoch → cache miss on any referencing subtree,
 * even when that subtree's own value is stable.
 *
 * Over-invalidation (epoch bumps when an unrelated definition changes) is
 * safe: it produces unnecessary recomputation, never stale results.
 *
 * Called once per [com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry.invoke], not per node.
 */
internal fun computeDefsEpochForDoc(doc: SvgDocument): Int {
    val acc = DefsEpochAccumulator()
    doc.walk { node -> acc.visit(node) }
    return acc.result()
}

/**
 * Accumulates a polynomial hash of definition nodes encountered during a
 * [SvgDocument.walk], producing a combined epoch integer via [result].
 *
 * Feed every node via [visit]; call [result] once when the walk is done.
 * Not reusable across walks.
 */
private class DefsEpochAccumulator {
    private var combined: Int = 0

    /**
     * Fold [node] into the epoch if it is a definition node; silently ignore
     * all others.
     * The exhaustive `when` ensures a new definition type forces a compile-time
     * decision about whether it should affect the epoch.
     */
    fun visit(node: SvgNode) {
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
            is SvgMask,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgFilter,
            is SvgSolidColor,
            is SvgMarker,
            -> combined = combineDefHashes(combined, defHash(node))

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
            -> Unit
        }
    }

    /** Return the combined epoch for all visited definition nodes. */
    fun result(): Int = combined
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

/** Multiplier for [combineDefHashes]' polynomial rolling hash. */
private const val DEFS_HASH_PRIME: Int = 31

/**
 * Fold [hash] into the running epoch [acc] via a polynomial rolling step.
 * Sensitive to both the set and the document-order of definition nodes,
 * so distinct definition sets do not accidentally produce the same epoch.
 */
private fun combineDefHashes(
    acc: Int,
    hash: Int,
): Int = DEFS_HASH_PRIME * acc + hash
