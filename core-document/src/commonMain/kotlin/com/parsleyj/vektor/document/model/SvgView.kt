package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

/**
 * The SVG 1.1 `<view>` element: a DEFINITIONAL node
 * that declares a named alternate viewport — its own [viewBox] and
 * [preserveAspectRatio] — which a consumer navigates to by fragment
 * (`file.svg#viewId`).
 *
 * Modeled as a leaf-ish [SvgNode] (NOT an [SvgContainer]): it has no
 * children, mirroring the [SvgFilter] precedent. It is also NOT
 * [SvgStylable] — a `<view>` carries no rendered presentation style.
 *
 * Like `<defs>`, an unselected `<view>` is INERT: it projects to nothing
 * and is only consulted when the document is rendered by a referenced
 * view id, where its [viewBox]/[preserveAspectRatio] replace the root's
 * for the canvas fit. Indexed by [id] like every other reference target.
 *
 * The primary constructor is `internal`; mint via [Build.view].
 */
@ConsistentCopyVisibility
public data class SvgView internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    /** The named viewport's `viewBox`, or `null` when none is declared. */
    val viewBox: Rect?,
    /** The named viewport's `preserveAspectRatio` fit policy. */
    val preserveAspectRatio: PreserveAspectRatio,
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode
