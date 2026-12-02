package com.parsleyj.vektor

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList

/**
 * Mint the outer [SvgG] of a lowered nested `<svg>` (ADR-0019) carrying its
 * [viewport] geometry (ADR-0028). Used by the parser; ordinary groups
 * use [Build.g].
 */
public fun Build.viewportG(
    children: ImmutableList<SvgNode>,
    viewport: NestedSvgViewport?,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgG = SvgG(NodeId.mint(), children, style, transform, id, viewport = viewport)
