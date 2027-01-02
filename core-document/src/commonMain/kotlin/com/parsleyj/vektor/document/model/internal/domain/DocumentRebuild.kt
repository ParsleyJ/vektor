package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.NodeId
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
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/**
 * Build the root→[targetId] ancestor chain, bottom-up, via [parentOf].
 *
 * Returns `chain[0] == targetId` … `chain.last() == root.nodeId`, or
 * `null` when the chain is broken (i.e. [targetId] is unreachable from
 * the root). The single source of the chain walk shared by [findById]
 * (which honours the `null`) and [rebuildRoot] (where a broken chain is
 * a programming error).
 */
@InternalVektorApi
public fun SvgDocument.pathFromRoot(targetId: NodeId): List<NodeId>? {
    if (targetId == root.nodeId) {
        return listOf(element = targetId)
    }
    val chain = mutableListOf(targetId)
    while (chain.last() != root.nodeId) {
        val next = parentOf[chain.last()] ?: return null
        chain.add(element = next)
    }
    return chain
}

/**
 * Replace one subtree at [targetId] with [replacement] (which must
 * carry the same [NodeId] for the doc.set/replace path or a fresh
 * one for the append/remove paths). Rebuilds every container on the
 * path from [targetId] to the root; nodes off the path are reused
 * by reference.
 *
 * Returns the new root as a statically-typed [SvgSvg] — the single
 * root-narrowing surface for the mutation API, so no caller needs an
 * unsafe root cast. A new `SvgContainer` subtype is still forced into a
 * compile-time decision at the descent's [asContainerOrError] `when`.
 */
@InternalVektorApi
public fun SvgDocument.rebuildRoot(
    targetId: NodeId,
    replacement: SvgNode,
): SvgSvg {
    if (targetId == root.nodeId) {
        return replacement.asSvgOrError(where = "root replacement")
    }
    val chain = pathFromRoot(targetId = targetId) ?: error(message = "broken parent chain to $targetId")
    // chain[0] == targetId, chain[last] == root.nodeId.
    // Resolve the container instance at each depth from root down.
    val containers = mutableListOf<SvgContainer>(root)
    for (i in chain.size - 2 downTo 1) {
        val parent = containers.last()
        val idx = childIndexOf[chain[i]] ?: error(message = "no childIndex for ${chain[i]}")
        val child =
            parent.children[idx].asContainerOrError(where = "expected container at depth ${chain.size - 1 - i}")
        containers.add(element = child)
    }
    // Rebuild from leaf up. containers[i] sits at chain[chain.size-1-i],
    // so the path child being replaced INSIDE it is the chain entry one
    // step further down: chain[containers.size - 1 - i]. All containers
    // above the root rebuild via withChildren; the root (containers[0],
    // statically SvgSvg) rebuilds via copy so the return type is SvgSvg.
    var current: SvgNode = replacement
    for (i in containers.size - 1 downTo 1) {
        val parent = containers[i]
        val pathChild = chain[containers.size - 1 - i]
        val idx = childIndexOf[pathChild] ?: error(message = "no childIndex for $pathChild")
        val newChildren = parent.children.asPersistent().set(index = idx, element = current)
        current = parent.withChildren(newChildren = newChildren)
    }
    val rootPathChild = chain[containers.size - 1]
    val rootIdx = childIndexOf[rootPathChild] ?: error(message = "no childIndex for $rootPathChild")
    return root.copy(children = root.children.asPersistent().set(index = rootIdx, element = current))
}

/**
 * Narrow [this] node to [SvgSvg] via an exhaustive `when` over the
 * sealed [SvgNode] hierarchy (no `else`), throwing [IllegalStateException]
 * (via [error]) on every non-`SvgSvg` subtype — the root-position
 * narrowing for [rebuildRoot]'s `targetId == root` path (a "can't
 * happen" case: that replacement is always the rebuilt [SvgSvg] root).
 *
 * The non-`SvgSvg` side folds onto the remaining containers plus the
 * sealed leaf sub-interfaces; only [SvgSvg] is singled out, so a new
 * container subtype still breaks compilation here.
 */
private fun SvgNode.asSvgOrError(where: String): SvgSvg =
    when (this) {
        is SvgSvg -> this

        is SvgG,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        is SvgGraphic,
        is SvgUse,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        -> error(message = "$where: expected an svg root, got ${this::class.simpleName}")
    }

@InternalVektorApi
public fun ImmutableList<SvgNode>.asPersistent(): PersistentList<SvgNode> =
    this as? PersistentList<SvgNode> ?: this.toPersistentList()
