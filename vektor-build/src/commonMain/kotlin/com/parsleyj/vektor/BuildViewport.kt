package com.parsleyj.vektor

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.Style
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
