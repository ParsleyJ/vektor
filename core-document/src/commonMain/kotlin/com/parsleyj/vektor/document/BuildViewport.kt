package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableList

/**
 * Mint the [SvgG] of a nested `<svg>`, carrying its [viewport] and direct
 * children. For ordinary groups, use [Build.g].
 */
public fun Build.viewportG(
    children: ImmutableList<SvgNode>,
    viewport: NestedSvgViewport?,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
    effect: String? = null,
): SvgG =
    SvgG(
        nodeId = NodeId.mint(),
        children = children,
        style = style,
        transform = transform,
        id = id,
        viewport = viewport,
        effect = effect,
    )
