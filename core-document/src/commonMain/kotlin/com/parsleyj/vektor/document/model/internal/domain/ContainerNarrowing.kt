package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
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
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import kotlinx.collections.immutable.ImmutableList

/**
 * Narrow [this] node to its [SvgContainer] type via an exhaustive
 * `when` over the sealed [SvgNode] hierarchy (no `else`), returning
 * `null` on any non-container node.
 *
 * This is the single container-narrowing surface for the mutation API:
 * [asContainerOrError] and `asContainerOrThrow` are thin wrappers that
 * turn the `null` into their respective failure, and
 * [findById][com.parsleyj.vektor.document.model.SvgDocument.findById]'s walk
 * consumes the `null` directly. Keeping one `when` means a new
 * `SvgContainer` subtype forces a compile-time decision in exactly one
 * place.
 *
 * The non-container side is folded onto the sealed sub-interfaces
 * ([SvgGraphic] for the drawable leaves, [SvgUse]) plus the handful of
 * direct [SvgNode] leaves, rather than re-listing every concrete type:
 * a new graphics leaf is correctly a non-container and needs no edit
 * here, while a new container (positive arm) or a new non-graphic
 * direct [SvgNode] leaf (uncovered) still breaks compilation.
 */
@InternalVektorApi
public fun SvgNode.asContainerOrNull(): SvgContainer? =
    when (this) {
        is SvgSvg,
        is SvgG,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        -> this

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
        -> null
    }

/** This node as a group, or `null` when it is none. */
@InternalVektorApi
public fun SvgNode.asGroupOrNull(): SvgG? =
    when (val container = asContainerOrNull()) {
        is SvgG -> container

        is SvgSvg,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        null,
        -> null
    }

/**
 * Narrow [this] node to [SvgStylable], or `null` on the nodes that carry no
 * style surface — the a11y nodes (`<title>`, `<desc>`, `<metadata>`), the
 * paint servers, `<filter>` and `<view>`.
 *
 * The exhaustive `when` over sealed sub-hierarchies flags every newly-added
 * node subtype at compile time.
 */
@InternalVektorApi
public fun SvgNode.asStylableOrNull(): SvgStylable? =
    when (this) {
        is SvgContainer -> this

        is SvgGraphic -> this

        is SvgPattern -> this

        is SvgUse -> this

        is SvgText -> this

        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgSolidColor,
        is SvgView,
        -> null
    }

/**
 * Narrow [this] node to its [SvgContainer] type, throwing
 * [IllegalStateException] (via [error]) on any non-container node —
 * the "can't happen" contract for the [remove]/[replace] entry points
 * and the `rebuildRoot` descent. [where] describes the call context.
 */
@InternalVektorApi
public fun SvgNode.asContainerOrError(where: String): SvgContainer =
    asContainerOrNull()
        ?: error(message = "$where: expected a container, got ${this::class.simpleName}")

/**
 * Return a copy of [this] container with its [SvgContainer.children]
 * replaced. The exhaustive `when` flags every newly-added container
 * subtype at compile time.
 */
@InternalVektorApi
public fun SvgContainer.withChildren(newChildren: ImmutableList<SvgNode>): SvgContainer =
    when (this) {
        is SvgSvg -> this.copy(children = newChildren)
        is SvgG -> this.copy(children = newChildren)
        is SvgClipPath -> this.copy(children = newChildren)
        is SvgMask -> this.copy(children = newChildren)
        is SvgMarker -> this.copy(children = newChildren)
        is SvgDefs -> this.copy(children = newChildren)
        is SvgSymbol -> this.copy(children = newChildren)
    }
