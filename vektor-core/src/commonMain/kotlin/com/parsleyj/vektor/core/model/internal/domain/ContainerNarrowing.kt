package com.parsleyj.vektor.core.model.internal.domain

import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import kotlinx.collections.immutable.ImmutableList

/**
 * Narrow [this] node to its [SvgContainer] type via an exhaustive
 * `when` over the sealed [SvgNode] hierarchy (no `else`), returning
 * `null` on any non-container node.
 *
 * This is the single container-narrowing surface for the mutation API:
 * [asContainerOrError] and `asContainerOrThrow` are thin wrappers that
 * turn the `null` into their respective failure, and
 * [findById][com.parsleyj.vektor.core.model.SvgDocument.findById]'s walk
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
internal fun SvgNode.asContainerOrNull(): SvgContainer? =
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
internal fun SvgNode.asGroupOrNull(): SvgG? =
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
 * The exhaustive `when` over the concrete subtypes (no `else`, no
 * capability-interface `is` check) flags every newly-added node subtype at
 * compile time, so a new stylable node cannot silently miss the narrowing.
 */
internal fun SvgNode.asStylableOrNull(): SvgStylable? =
    when (this) {
        is SvgSvg -> this
        is SvgG -> this
        is SvgDefs -> this
        is SvgSymbol -> this
        is SvgClipPath -> this
        is SvgMask -> this
        is SvgMarker -> this
        is SvgPattern -> this
        is SvgUse -> this
        is SvgCircle -> this
        is SvgRect -> this
        is SvgEllipse -> this
        is SvgLine -> this
        is SvgPolygon -> this
        is SvgPolyline -> this
        is SvgPath -> this
        is SvgImage -> this
        is SvgText -> this

        is SvgFilter -> null
        is SvgTitle -> null
        is SvgDesc -> null
        is SvgMetadata -> null
        is SvgLinearGradient -> null
        is SvgRadialGradient -> null
        is SvgSolidColor -> null
        is SvgView -> null
    }

/**
 * Narrow [this] node to its [SvgContainer] type, throwing
 * [IllegalStateException] (via [error]) on any non-container node —
 * the "can't happen" contract for the [remove]/[replace] entry points
 * and the `rebuildRoot` descent. [where] describes the call context.
 */
internal fun SvgNode.asContainerOrError(where: String): SvgContainer =
    asContainerOrNull()
        ?: error("$where: expected a container, got ${this::class.simpleName}")

/**
 * Return a copy of [this] container with its [SvgContainer.children]
 * replaced. The exhaustive `when` flags every newly-added container
 * subtype at compile time.
 */
internal fun SvgContainer.withChildren(newChildren: ImmutableList<SvgNode>): SvgContainer =
    when (this) {
        is SvgSvg -> this.copy(children = newChildren)
        is SvgG -> this.copy(children = newChildren)
        is SvgClipPath -> this.copy(children = newChildren)
        is SvgMask -> this.copy(children = newChildren)
        is SvgMarker -> this.copy(children = newChildren)
        is SvgDefs -> this.copy(children = newChildren)
        is SvgSymbol -> this.copy(children = newChildren)
    }
