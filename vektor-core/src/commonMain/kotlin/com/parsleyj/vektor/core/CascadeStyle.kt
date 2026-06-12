package com.parsleyj.vektor.core

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 2: resolve the SVG presentation-attribute cascade
 * top-down so every node carries a fully-inherited paint and style
 * by the time it reaches [ProjectGeometry].
 *
 * The real walker is [InheritingCascadeStyle]; [IdentityCascadeStyle]
 * is the pass-through stub kept for stage-isolation tests.
 */
internal fun interface CascadeStyle {
    operator fun invoke(doc: SvgDocument): SvgDocument
}

/** Pass-through stub; resolves nothing. Retained for stage-isolation tests. */
internal class IdentityCascadeStyle : CascadeStyle {
    override fun invoke(doc: SvgDocument): SvgDocument = doc
}

/**
 * The production cascade implementation: a top-down walk seeded by
 * [Style.INITIAL] that fully resolves every stylable node's [Style]
 * before [ProjectGeometry] runs.
 *
 * **Inheritance rules:**
 * - All inheritable [Style] fields use *replacement* inheritance: a
 *   node's own non-null value wins; otherwise the parent's resolved
 *   value propagates unchanged (no multiplication or merging).
 * - `opacity` does **not** inherit. Instead, the parent's accumulated
 *   opacity product multiplies the node's own `opacity` (`?: 1`), and
 *   the product is stored back into the node's `opacity` field. Every
 *   leaf therefore carries the full group-opacity product baked in,
 *   ready for [ProjectGeometry] to fold into alpha.
 * - `color` is resolved before fill/stroke paints, because
 *   [Paint.CurrentColor] references it.
 * - [Paint.CurrentColor] on `fill` or `stroke` is rewritten to
 *   [Paint.Solid] of the element's *own* cascaded `color` value.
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
internal class InheritingCascadeStyle : CascadeStyle {

    override fun invoke(doc: SvgDocument): SvgDocument {
        val newRoot = cascadeNode(doc.root, Style.INITIAL, parentOpacityProduct = 1f) as SvgSvg
        return if (newRoot === doc.root) doc else SvgDocument.wrap(newRoot)
    }

    /**
     * Walk [node] top-down, resolving its style against [inherited] context
     * and the [parentOpacityProduct]. Returns the same instance when nothing
     * changed; returns a new instance otherwise.
     */
    private fun cascadeNode(
        node: SvgNode,
        inherited: Style,
        parentOpacityProduct: Float,
    ): SvgNode = when (node) {
        is SvgSvg -> cascadeContainer(node, inherited, parentOpacityProduct) { style, children ->
            node.copy(style = style, children = children)
        }
        is SvgG -> cascadeContainer(node, inherited, parentOpacityProduct) { style, children ->
            node.copy(style = style, children = children)
        }
        is SvgCircle -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        is SvgRect -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        is SvgEllipse -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        is SvgLine -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        is SvgPolygon -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        is SvgPolyline -> cascadeLeaf(node, inherited, parentOpacityProduct) { style ->
            node.copy(style = style)
        }
        // A11y nodes are not stylable — pass through untouched.
        is SvgTitle -> node
        is SvgDesc -> node
        is SvgMetadata -> node
    }

    private inline fun cascadeContainer(
        node: SvgContainer,
        inherited: Style,
        parentOpacityProduct: Float,
        rebuild: (Style, PersistentList<SvgNode>) -> SvgNode,
    ): SvgNode {
        val resolved = resolveStyle(node.style, inherited, parentOpacityProduct)
        // Children inherit from the container's resolved style; opacity product
        // passed down is the container's baked opacity (always non-null:
        // resolveStyle always stores a concrete Float into opacity).
        val bakedOpacity = resolved.opacity ?: error("opacity must not be null after resolveStyle")
        var anyChildChanged = false
        val newChildren = node.children.map { child ->
            val newChild = cascadeNode(child, resolved, bakedOpacity)
            if (newChild !== child) anyChildChanged = true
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
        parentOpacityProduct: Float,
        rebuild: (Style) -> SvgNode,
    ): SvgNode {
        val resolved = resolveStyle(node.style, inherited, parentOpacityProduct)
        return if (resolved == node.style) node else rebuild(resolved)
    }

    /**
     * Compute the fully-resolved [Style] for a node given its own [own] style,
     * the parent's [inherited] style (already fully resolved), and the
     * [parentOpacityProduct] (the baked opacity carried by the parent).
     *
     * Fields use replacement inheritance: own non-null wins; otherwise the
     * parent's value. Opacity is baked multiplicatively. Color is resolved
     * first; then fill/stroke CurrentColor sentinels are rewritten.
     */
    private fun resolveStyle(
        own: Style,
        inherited: Style,
        parentOpacityProduct: Float,
    ): Style {
        // Resolve color first (needed to rewrite CurrentColor in fill/stroke).
        val resolvedColor: Color? = own.color ?: inherited.color

        // Bake opacity multiplicatively: own opacity (default 1) × parent product.
        val bakedOpacity = (own.opacity ?: 1f) * parentOpacityProduct

        // Resolve fill: replacement inherit, then rewrite CurrentColor sentinels.
        val rawFill = own.fill ?: inherited.fill
        val resolvedFill = rawFill?.let { rewriteCurrentColor(it, resolvedColor) }

        // Resolve stroke: replacement inherit, then rewrite CurrentColor sentinels.
        val rawStroke = own.stroke ?: inherited.stroke
        val resolvedStroke = rawStroke?.let { rewriteCurrentColor(it, resolvedColor) }

        return Style(
            fill = resolvedFill,
            stroke = resolvedStroke,
            strokeWidth = own.strokeWidth ?: inherited.strokeWidth,
            strokeLineCap = own.strokeLineCap ?: inherited.strokeLineCap,
            strokeLineJoin = own.strokeLineJoin ?: inherited.strokeLineJoin,
            strokeMiterLimit = own.strokeMiterLimit ?: inherited.strokeMiterLimit,
            strokeDashArray = own.strokeDashArray ?: inherited.strokeDashArray,
            strokeDashOffset = own.strokeDashOffset ?: inherited.strokeDashOffset,
            fillOpacity = own.fillOpacity ?: inherited.fillOpacity,
            strokeOpacity = own.strokeOpacity ?: inherited.strokeOpacity,
            opacity = bakedOpacity,
            fillRule = own.fillRule ?: inherited.fillRule,
            color = resolvedColor,
        )
    }

    /**
     * Rewrite [Paint.CurrentColor] (and [Paint.Solid] wrapping [Color.CurrentColor])
     * to [Paint.Solid] of [resolvedColor]. When [resolvedColor] is null or itself
     * [Color.CurrentColor], falls back to the INITIAL black.
     */
    private fun rewriteCurrentColor(paint: Paint, resolvedColor: Color?): Paint {
        val effectiveColor: Color.Resolved = when (resolvedColor) {
            is Color.Resolved -> resolvedColor
            Color.CurrentColor,
            null -> SvgInitialValues.COLOR
        }
        return when (paint) {
            is Paint.Solid -> when (val c = paint.color) {
                is Color.Resolved -> paint
                Color.CurrentColor -> Paint.Solid(effectiveColor)
            }
            Paint.None -> paint
            Paint.CurrentColor -> Paint.Solid(effectiveColor)
            is Paint.Ref -> paint
        }
    }
}
