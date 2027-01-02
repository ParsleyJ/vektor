package com.parsleyj.vektor.core.style.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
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
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.colorInterpolationOverrideOrNull
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withPrimitivesAndColorInterpolation
import com.parsleyj.vektor.document.model.internal.domain.withStopsAndColorInterpolation
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withTile
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.paint.internal.domain.resolveColor
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.colorProp
import com.parsleyj.vektor.document.style.internal.domain.displayProp
import com.parsleyj.vektor.document.style.internal.domain.fillProp
import com.parsleyj.vektor.document.style.internal.domain.mapPainters
import com.parsleyj.vektor.document.style.internal.domain.opacityProp
import com.parsleyj.vektor.document.style.internal.domain.paintsOnly
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import com.parsleyj.vektor.document.style.internal.domain.strokeProp
import com.parsleyj.vektor.document.style.internal.domain.viewportFillProp
import com.parsleyj.vektor.document.style.internal.domain.withLines
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 2: resolve the SVG presentation-attribute cascade
 * top-down so every node carries a fully-inherited paint and style
 * by the time it reaches [com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry].
 *
 * The real walker is [InheritingCascadeStyle]; [IdentityCascadeStyle]
 * is the pass-through stub kept for stage-isolation tests.
 *
 * **Uniform stage-shape contract:** every issue-emitting [SvgDocument]
 * stage is `(input, IssueSink) -> output` — [com.parsleyj.vektor.core.projection.internal.domain.ExpandUses], this stage,
 * and [com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry] all end in an [IssueSink] so [VektorPipeline.renderTree] can
 * thread one shared sink through each. CascadeStyle accepts the sink to
 * match its peers but currently reports nothing; it may begin emitting
 * cascade diagnostics later without a signature change.
 *
 * **Stage contract:** input must have passed `ExpandUses` (stage 1)
 * — inlined `<use>` clones inherit from their use site, so cascading an
 * un-expanded document would bake the wrong ancestor chain into clones
 * inlined later. Postcondition: every stylable node carries its fully
 * inherited effective style — a `currentColor` keyword in `fill`/`stroke`
 * is part of it and resolves at paint projection, on the element that
 * paints; `ProjectGeometry`'s `ResolvedStyle`
 * initial-value defaulting downstream is a stage-isolation safety net,
 * not the cascade. The canonical stage order is stated once at
 * `renderTree`.
 */
internal fun interface CascadeStyle {
    public operator fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument
}

/**
 * Merges one generic (non-special) row of the cascade: replacement
 * inheritance when [row] inherits (own wins, else the parent's resolved
 * value propagates), own-value-only otherwise (`null` stays `null` —
 * unset, defaulted later at the [com.parsleyj.vektor.document.style.ResolvedStyle] boundary). A file-level
 * helper (not inlined into [InheritingCascadeStyle.resolveStyle]'s loop
 * body) so the per-row type parameter `T` of [StyleProp] stays scoped to
 * a single call, per the no-local-functions house rule.
 */
private fun <T> mergeGenericRow(
    row: StyleProp<T, *>,
    own: Style,
    inherited: Style,
    acc: StyleAccumulator,
) {
    val ownValue = row.get(own)
    val merged =
        if (row.inherited) {
            ownValue ?: row.get(inherited)
        } else {
            ownValue
        }
    row.writeInto(acc, merged)
}

/** This stop, with [color] for a `currentColor`. */
private fun SvgStop.withCurrentColor(color: Color.Resolved): SvgStop =
    when (stopColor) {
        is Color.Resolved -> this
        Color.CurrentColor -> copy(stopColor = color)
    }

/** This primitive, with [color] for a `currentColor`. */
private fun FilterPrimitive.withCurrentColor(color: Color.Resolved): FilterPrimitive =
    when (this) {
        is FilterPrimitive.DropShadow -> copy(floodColor = resolveColor(color = floodColor, currentColor = color))

        is FilterPrimitive.Flood -> copy(floodColor = resolveColor(color = floodColor, currentColor = color))

        is FilterPrimitive.DiffuseLighting ->
            copy(
                lightingColor = resolveColor(color = lightingColor, currentColor = color),
            )

        is FilterPrimitive.SpecularLighting ->
            copy(
                lightingColor = resolveColor(color = lightingColor, currentColor = color),
            )

        is FilterPrimitive.GaussianBlur,
        is FilterPrimitive.ColorMatrix,
        is FilterPrimitive.ComponentTransfer,
        is FilterPrimitive.Offset,
        is FilterPrimitive.Morphology,
        is FilterPrimitive.ConvolveMatrix,
        is FilterPrimitive.Blend,
        is FilterPrimitive.Composite,
        is FilterPrimitive.Merge,
        is FilterPrimitive.DisplacementMap,
        is FilterPrimitive.Tile,
        is FilterPrimitive.Turbulence,
        is FilterPrimitive.Image,
        -> this
    }

/** Pass-through stub; resolves nothing. Retained for stage-isolation tests. */
internal class IdentityCascadeStyle : CascadeStyle {
    override fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument = doc
}

/**
 * The production cascade implementation: a top-down walk seeded by
 * [Style.INITIAL] that fully resolves every stylable node's [Style]
 * before [com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry] runs.
 *
 * **Inheritance rules:**
 * - All inheritable [Style] fields use *replacement* inheritance: a
 *   node's own non-null value wins; otherwise the parent's resolved
 *   value propagates unchanged (no multiplication or merging).
 * - `opacity` does **not** inherit and is NOT accumulated here: each
 *   node's resolved `opacity` is its own value (`?: 1`). It is
 *   group-compositing alpha — [com.parsleyj.vektor.core.projection.internal.domain.ProjectGeometry] routes it onto the
 *   node's [Renderable] (containers always; leaves only when both fill
 *   and stroke paint) and the renderer composites via `saveLayer`.
 *   (The product baking double-darkened overlapping siblings
 *   once `<g>` existed; later removed it.)
 * - `color` is resolved before fill/stroke paints, because a
 *   `currentColor` keyword in them references it.
 * - `fill` and `stroke` inherit the authored value as written: a
 *   `currentColor` stays the keyword and resolves where the element
 *   paints ([com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint]),
 *   against that element's own cascaded `color` — not against the color
 *   of the element where the paint was written (CSS Color 4, as Chrome
 *   draws it).
 * - [Color.CurrentColor] in a gradient stop or in a primitive of an
 *   [SvgFilter] is rewritten to the `color` in force where the gradient or
 *   the filter stands; in a filter function, to that of the element that
 *   has the `filter` property.
 *
 * **Identity preservation (copy-on-write):**
 * When a node's resolved [Style] equals its existing one and no
 * descendant changed, the *same* node instance is returned. A changed
 * subtree produces a rebuilt, re-indexed [SvgDocument]; either way the
 * output is always a valid [SvgDocument].
 *
 * **Accessibility nodes:**
 * [SvgTitle], [SvgDesc], and [SvgMetadata] are not stylable and pass
 * through untouched.
 */
@InternalVektorApi
public class InheritingCascadeStyle : CascadeStyle {
    // onIssue is accepted for the uniform stage shape (see [CascadeStyle]);
    // CascadeStyle emits no issues yet, so it is intentionally not reported to.
    override fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument {
        val newRoot = cascadeNode(node = doc.root, inherited = Style.INITIAL) as SvgSvg
        return if (newRoot === doc.root) {
            doc
        } else {
            // The cascade changes styles only, so every id keeps its node.
            SvgDocument.fromRoot(root = newRoot, svgIds = doc.svgIdLazy)
        }
    }

    /**
     * Walk [node] top-down, resolving its style against [inherited]
     * context. Returns the same instance when nothing changed; returns
     * a new instance otherwise.
     */
    private fun cascadeNode(
        node: SvgNode,
        inherited: Style,
    ): SvgNode =
        when (node) {
            is SvgSvg -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            is SvgG -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            is SvgClipPath -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            is SvgMask -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            // A <marker> is a definitional container like <mask>: cascade it as a
            // container so its children inherit the resolved style (their paint
            // matters when the symbol is projected at vertices).
            is SvgMarker -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            is SvgDefs -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            is SvgSymbol -> {
                cascadeContainer(node = node, inherited = inherited) { style, children ->
                    node.withStyleOf(style = style).withChildren(newChildren = children)
                }
            }

            // Unexpanded <use> (the cascade normally runs after expansion;
            // totality for direct stage calls): resolve like a leaf.
            is SvgUse -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgCircle -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgRect -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgEllipse -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgLine -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgPolygon -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgPolyline -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgPath -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            is SvgImage -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            // The text ELEMENT cascades like a leaf; tspan style layers
            // inside the runs fold at projection time instead.
            is SvgText -> {
                cascadeLeaf(node = node, inherited = inherited) { style ->
                    node.withStyle(style = style)
                }
            }

            // Both the working space and the primitives' currentColor resolve at the definition site.
            is SvgFilter -> {
                val primitives =
                    rewriteCurrentColors(
                        items = node.primitives,
                        color = inherited.color,
                        rewrite = FilterPrimitive::withCurrentColor,
                    )
                val ownColorSpace = node.colorInterpolationOverrideOrNull()
                val colorSpace = ownColorSpace ?: inherited.colorInterpolationLinear
                if (primitives == null && colorSpace == ownColorSpace) {
                    node
                } else {
                    node.withPrimitivesAndColorInterpolation(
                        primitives = primitives ?: node.primitives,
                        colorInterpolationOverride = colorSpace,
                    )
                }
            }

            // A11y nodes are not stylable — pass through.
            is SvgTitle -> {
                node
            }

            is SvgDesc -> {
                node
            }

            is SvgMetadata -> {
                node
            }

            // Paint servers are not stylable either, but their stops'
            // `currentColor` resolves against the cascaded `color` at the
            // DEFINITION site (resvg-pinned) — rewrite the sentinel here so
            // resolution never needs the referencing element's color. Their
            // `color-interpolation` is inherited there as well.
            is SvgLinearGradient -> {
                val interpolation = node.colorInterpolation ?: inherited.colorInterpolation
                val stops =
                    rewriteCurrentColors(
                        items = node.stops,
                        color = node.color ?: inherited.color,
                        rewrite = SvgStop::withCurrentColor,
                    )
                if (stops == null && interpolation == node.colorInterpolation) {
                    node
                } else {
                    node.withStopsAndColorInterpolation(
                        stops = stops ?: node.stops,
                        colorInterpolation = interpolation,
                    )
                }
            }

            is SvgRadialGradient -> {
                val interpolation = node.colorInterpolation ?: inherited.colorInterpolation
                val stops =
                    rewriteCurrentColors(
                        items = node.stops,
                        color = node.color ?: inherited.color,
                        rewrite = SvgStop::withCurrentColor,
                    )
                if (stops == null && interpolation == node.colorInterpolation) {
                    node
                } else {
                    node.withStopsAndColorInterpolation(
                        stops = stops ?: node.stops,
                        colorInterpolation = interpolation,
                    )
                }
            }

            is SvgPattern -> {
                val resolved = resolveStyle(own = node.style, inherited = inherited)
                val tile = node.tile.map { child -> cascadeNode(node = child, inherited = resolved) }
                if (resolved == node.style && tile.indices.all { tile[it] === node.tile[it] }) {
                    node
                } else {
                    node.withTile(tile = tile.toPersistentList()).withStyle(style = resolved)
                }
            }

            // <solidColor> and <view> are definitional and not
            // stylable — pass through.
            is SvgSolidColor -> {
                node
            }

            is SvgView -> {
                node
            }
        }

    /**
     * Rewrite the [Color.CurrentColor] in [items] (gradient stops or filter
     * primitives) to [color], or to INITIAL black when no `color` is in force.
     * [rewrite] does it for one item. Returns null when no item changed so
     * the caller can preserve node identity.
     */
    private inline fun <T> rewriteCurrentColors(
        items: ImmutableList<T>,
        color: Color?,
        rewrite: (T, Color.Resolved) -> T,
    ): PersistentList<T>? {
        val effective: Color.Resolved =
            resolveColor(color = color ?: SvgInitialValues.COLOR, currentColor = SvgInitialValues.COLOR)
        val out = items.map { rewrite(it, effective) }
        return if (out == items) {
            null
        } else {
            out.toPersistentList()
        }
    }

    private inline fun cascadeContainer(
        node: SvgContainer,
        inherited: Style,
        rebuild: (Style, PersistentList<SvgNode>) -> SvgNode,
    ): SvgNode {
        // Children inherit from the container's resolved style. Opacity is
        // NOT part of that inheritance context (resolveStyle keeps each
        // node's own value); it surfaces on the Renderable.Container.
        val resolved = resolveStyle(own = node.style, inherited = inherited)
        var anyChildChanged = false
        val newChildren =
            node.children.map { child ->
                val newChild = cascadeNode(node = child, inherited = resolved)
                if (newChild !== child) {
                    anyChildChanged = true
                }
                newChild
            }
        return when {
            resolved == node.style && !anyChildChanged -> node
            else -> rebuild(resolved, newChildren.toPersistentList())
        }
    }

    private inline fun cascadeLeaf(
        node: SvgStylable,
        inherited: Style,
        rebuild: (Style) -> SvgNode,
    ): SvgNode {
        val resolved = resolveStyle(own = node.style, inherited = inherited)
        return if (resolved == node.style) {
            node
        } else {
            rebuild(resolved)
        }
    }

    /**
     * Compute the fully-resolved [Style] for a node given its own [own] style
     * and the parent's [inherited] style (already fully resolved).
     *
     * Fields use replacement inheritance: own non-null wins; otherwise the
     * parent's value. Opacity neither inherits nor accumulates — the node's
     * own value (`?: 1`) is concretized in place. Color is resolved first;
     * fill and stroke keep a `currentColor` keyword, which paint projection
     * resolves against the color of the element that paints.
     */
    private fun resolveStyle(
        own: Style,
        inherited: Style,
    ): Style {
        val acc = StyleAccumulator()

        // Generic rows: replacement inheritance (own wins, else the parent's
        // resolved value) when the row inherits; own-value-only (null = unset,
        // defaulted at the ResolvedStyle boundary) otherwise. The five special
        // rows below (fill, stroke, opacity, color, viewport-fill) are skipped
        // here and resolved explicitly — see the class doc for why.
        for (row in presentationProps) {
            when (row.cssName) {
                fillProp.cssName, strokeProp.cssName, opacityProp.cssName, colorProp.cssName, viewportFillProp.cssName -> Unit
                else -> mergeGenericRow(row = row, own = own, inherited = inherited, acc = acc)
            }
        }

        // Resolve color first: a currentColor keyword in fill or stroke resolves
        // where the element paints, against this color.
        val resolvedColor: Color? = foldedColor(own = own.color, inherited = inherited.color)
        acc.color = resolvedColor

        // Opacity is group-compositing alpha: own value only, concretized.
        acc.opacity = own.opacity ?: 1f

        // Fill and stroke inherit the authored value AS WRITTEN: a currentColor
        // stays the keyword (CSS Color 4) and resolves on the element that paints
        // — in PaintProjection, against that element's own cascaded color — not
        // on the element where the paint was written.
        acc.fill = own.fill ?: inherited.fill
        acc.stroke = own.stroke ?: inherited.stroke

        // viewport-fill is NOT inherited: own value only (null = none).
        // Rewrite Paint.CurrentColor here, so resolveViewportFill never sees
        // the CurrentColor sentinel: viewport-fill resolves on the element
        // itself, and this bake uses exactly its own cascaded color.
        acc.viewportFill = own.viewportFill?.let { rewriteCurrentColor(paint = it, resolvedColor = resolvedColor) }

        // The generic row took the filter; settle a drop-shadow() colour in it.
        acc.filter = acc.filter?.let { rewriteCurrentColor(filter = it, resolvedColor = resolvedColor) }

        // Paints that a <use> gave its line have not met the element around it yet.
        val lines = own.textDecoration?.mapPainters { resolveStyle(own = it, inherited = inherited).paintsOnly() }
        return acc.toStyle().withLines(own = lines, around = inherited.textDecoration)
    }

    /**
     * Rewrite [Paint.CurrentColor] (and [Paint.Solid] wrapping [Color.CurrentColor])
     * to [Paint.Solid] of [resolvedColor], for the own-only properties whose
     * `currentColor` resolves on the element itself (`viewport-fill`, the
     * functions of an inline `filter`). When [resolvedColor] is null or itself
     * [Color.CurrentColor], falls back to the INITIAL black. Inherited
     * properties (`fill`, `stroke`) keep the keyword instead — see
     * [resolveStyle].
     */
    private fun rewriteCurrentColor(
        paint: Paint,
        resolvedColor: Color?,
    ): Paint {
        val effectiveColor: Color.Resolved =
            when (resolvedColor) {
                is Color.Resolved -> resolvedColor

                Color.CurrentColor,
                null,
                -> SvgInitialValues.COLOR
            }
        return when (paint) {
            is Paint.Solid -> {
                when (val c = paint.color) {
                    is Color.Resolved -> paint
                    Color.CurrentColor -> Paint.Solid(color = effectiveColor)
                }
            }

            Paint.None -> {
                paint
            }

            Paint.CurrentColor -> {
                Paint.Solid(color = effectiveColor)
            }

            is Paint.Ref -> {
                paint
            }

            // Context paints survive the cascade AS SENTINELS:
            // they are substituted later, at the shadow-tree boundary that
            // supplies the referencing element's paints (marker expansion /
            // use expansion) — the cascade has no context to resolve against.
            Paint.ContextFill,
            Paint.ContextStroke,
            -> {
                paint
            }
        }
    }

    /** Rewrite the `currentColor` of the functions in [filter]; what a reference names is settled where it stands. */
    private fun rewriteCurrentColor(
        filter: FilterValue,
        resolvedColor: Color?,
    ): FilterValue =
        when (filter) {
            is FilterValue.Ref -> {
                filter
            }

            is FilterValue.Inline -> {
                rewriteCurrentColors(
                    items = filter.primitives,
                    color = resolvedColor,
                    rewrite = FilterPrimitive::withCurrentColor,
                )?.let { filter.copy(primitives = it) } ?: filter
            }
        }
}

/** The `color` of an element that sets [own] in one that has [inherited]; `currentColor` is the inherited one. */
internal fun foldedColor(
    own: Color?,
    inherited: Color?,
): Color? =
    when (own) {
        is Color.Resolved -> own

        Color.CurrentColor,
        null,
        -> inherited
    }
