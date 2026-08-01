package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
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
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/**
 * Pipeline stage 2: resolve the SVG presentation-attribute cascade
 * top-down so every node carries a fully-inherited paint and style
 * by the time it reaches [ProjectGeometry].
 *
 * The real walker is [InheritingCascadeStyle]; [IdentityCascadeStyle]
 * is the pass-through stub kept for stage-isolation tests.
 *
 * **Uniform stage-shape contract:** every issue-emitting [SvgDocument]
 * stage is `(input, IssueSink) -> output` — [ExpandUses], this stage,
 * and [ProjectGeometry] all end in an [IssueSink] so [renderTree] can
 * thread one shared sink through each. CascadeStyle accepts the sink to
 * match its peers but currently reports nothing; it may begin emitting
 * cascade diagnostics later without a signature change.
 *
 * **Stage contract (#264):** input must have passed `ExpandUses` (stage 1)
 * — inlined `<use>` clones inherit from their use site, so cascading an
 * un-expanded document would bake the wrong ancestor chain into clones
 * inlined later. Postcondition: every stylable node carries its fully
 * inherited effective style; `ProjectGeometry`'s `ResolvedStyle`
 * initial-value defaulting downstream is a stage-isolation safety net,
 * not the cascade. The canonical stage order is stated once at
 * `renderTree`.
 */
internal fun interface CascadeStyle {
    operator fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument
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
 * before [ProjectGeometry] runs.
 *
 * **Inheritance rules:**
 * - All inheritable [Style] fields use *replacement* inheritance: a
 *   node's own non-null value wins; otherwise the parent's resolved
 *   value propagates unchanged (no multiplication or merging).
 * - `opacity` does **not** inherit and is NOT accumulated here: each
 *   node's resolved `opacity` is its own value (`?: 1`). It is
 *   group-compositing alpha — [ProjectGeometry] routes it onto the
 *   node's [Renderable] (containers always; leaves only when both fill
 *   and stroke paint) and the renderer composites via `saveLayer`.
 *   (The product baking double-darkened overlapping siblings
 *   once `<g>` existed; later removed it.)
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
    // onIssue is accepted for the uniform stage shape (see [CascadeStyle]);
    // CascadeStyle emits no issues yet, so it is intentionally not reported to.
    override fun invoke(
        doc: SvgDocument,
        onIssue: IssueSink,
    ): SvgDocument {
        val newRoot = cascadeNode(doc.root, Style.INITIAL) as SvgSvg
        return if (newRoot === doc.root) doc else SvgDocument.wrap(newRoot)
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
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            is SvgG -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            is SvgClipPath -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            is SvgMask -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            // A <marker> is a definitional container like <mask>: cascade it as a
            // container so its children inherit the resolved style (their paint
            // matters when the symbol is projected at vertices).
            is SvgMarker -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            is SvgDefs -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            is SvgSymbol -> {
                cascadeContainer(node, inherited) { style, children ->
                    node.copy(style = style, children = children)
                }
            }

            // Unexpanded <use> (the cascade normally runs after expansion;
            // totality for direct stage calls): resolve like a leaf.
            is SvgUse -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgCircle -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgRect -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgEllipse -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgLine -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgPolygon -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgPolyline -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgPath -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            is SvgImage -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            // The text ELEMENT cascades like a leaf; tspan style layers
            // inside the runs fold at projection time instead.
            is SvgText -> {
                cascadeLeaf(node, inherited) { style ->
                    node.copy(style = style)
                }
            }

            // <filter> is definitional and not stylable — pass through.
            is SvgFilter -> {
                node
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
            // resolution never needs the referencing element's color.
            is SvgLinearGradient -> {
                rewriteStopCurrentColor(node.stops, node.color, inherited)
                    ?.let { node.copy(stops = it) } ?: node
            }

            is SvgRadialGradient -> {
                rewriteStopCurrentColor(node.stops, node.color, inherited)
                    ?.let { node.copy(stops = it) } ?: node
            }

            // A pattern is not stylable and its tile is not cascaded
            // (ruling B pass-through; currentColor-at-definition parity for
            // tile content is deferred). TODO(#71 follow-up): if tile-content
            // currentColor parity is ever needed, cascade the tile here.
            is SvgPattern -> {
                node
            }

            // <solidColor> (#225) and <view> (#224) are definitional and not
            // stylable — pass through, like <filter> and the paint servers.
            is SvgSolidColor -> {
                node
            }

            is SvgView -> {
                node
            }
        }

    /**
     * Rewrite [Color.CurrentColor] stop colors to the gradient's own
     * `color` (else the [inherited] cascaded color, else INITIAL
     * black). Returns null when no stop referenced `currentColor` so
     * the caller can preserve node identity.
     */
    private fun rewriteStopCurrentColor(
        stops: kotlinx.collections.immutable.ImmutableList<SvgStop>,
        ownColor: Color?,
        inherited: Style,
    ): PersistentList<SvgStop>? {
        val effective: Color.Resolved =
            when (val c = ownColor ?: inherited.color) {
                is Color.Resolved -> c

                Color.CurrentColor,
                null,
                -> SvgInitialValues.COLOR
            }
        var changed = false
        val out =
            stops.map { stop ->
                when (stop.stopColor) {
                    is Color.Resolved -> {
                        stop
                    }

                    Color.CurrentColor -> {
                        changed = true
                        stop.copy(stopColor = effective)
                    }
                }
            }
        return if (changed) out.toPersistentList() else null
    }

    private inline fun cascadeContainer(
        node: SvgContainer,
        inherited: Style,
        rebuild: (Style, PersistentList<SvgNode>) -> SvgNode,
    ): SvgNode {
        // Children inherit from the container's resolved style. Opacity is
        // NOT part of that inheritance context (resolveStyle keeps each
        // node's own value); it surfaces on the Renderable.Container.
        val resolved = resolveStyle(node.style, inherited)
        var anyChildChanged = false
        val newChildren =
            node.children.map { child ->
                val newChild = cascadeNode(child, resolved)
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
        rebuild: (Style) -> SvgNode,
    ): SvgNode {
        val resolved = resolveStyle(node.style, inherited)
        return if (resolved == node.style) node else rebuild(resolved)
    }

    /**
     * Compute the fully-resolved [Style] for a node given its own [own] style
     * and the parent's [inherited] style (already fully resolved).
     *
     * Fields use replacement inheritance: own non-null wins; otherwise the
     * parent's value. Opacity neither inherits nor accumulates — the node's
     * own value (`?: 1`) is concretized in place. Color is resolved first;
     * then fill/stroke CurrentColor sentinels are rewritten.
     */
    private fun resolveStyle(
        own: Style,
        inherited: Style,
    ): Style {
        // Resolve color first (needed to rewrite CurrentColor in fill/stroke).
        val resolvedColor: Color? = own.color ?: inherited.color

        // Opacity is group-compositing alpha: own value only, concretized.
        val concreteOpacity = own.opacity ?: 1f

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
            opacity = concreteOpacity,
            fillRule = own.fillRule ?: inherited.fillRule,
            color = resolvedColor,
            // clip-path is NOT inherited: own value only (null = none).
            clipPath = own.clipPath,
            // clip (deprecated rect clip) is NOT inherited: own value only (null = none).
            clip = own.clip,
            // filter is NOT inherited: own value only (null = none).
            filter = own.filter,
            // mask is NOT inherited: own value only (null = unset, None = explicit none).
            mask = own.mask,
            // mask-type is NOT inherited: own value only (null = luminance via initial).
            maskType = own.maskType,
            clipRule = own.clipRule ?: inherited.clipRule,
            fontFamily = own.fontFamily ?: inherited.fontFamily,
            fontSize = own.fontSize ?: inherited.fontSize,
            fontWeight = own.fontWeight ?: inherited.fontWeight,
            fontStyle = own.fontStyle ?: inherited.fontStyle,
            // font-stretch IS inherited: own wins, else parent's resolved value propagates.
            fontStretch = own.fontStretch ?: inherited.fontStretch,
            // font-variant IS inherited: own wins, else parent's resolved value propagates.
            fontVariant = own.fontVariant ?: inherited.fontVariant,
            // font-kerning IS inherited: own wins, else parent's resolved value propagates.
            fontKerning = own.fontKerning ?: inherited.fontKerning,
            textAnchor = own.textAnchor ?: inherited.textAnchor,
            // text-decoration IS inherited: own wins, else parent's resolved value propagates.
            textDecoration = own.textDecoration ?: inherited.textDecoration,
            // letter-spacing IS inherited: own wins, else parent's resolved value propagates.
            letterSpacing = own.letterSpacing ?: inherited.letterSpacing,
            // word-spacing IS inherited: own wins, else parent's resolved value propagates.
            wordSpacing = own.wordSpacing ?: inherited.wordSpacing,
            // baseline-shift is NOT inherited: own value only (null = Baseline via initial).
            baselineShift = own.baselineShift,
            // mix-blend-mode is NOT inherited: own value only (null = Normal via initial).
            mixBlendMode = own.mixBlendMode,
            // isolation is NOT inherited: own value only (null = AUTO via initial).
            isolation = own.isolation,
            // overflow is NOT inherited: own value only (null = HIDDEN via initial).
            overflow = own.overflow,
            // display is NOT inherited: own value only (null = Inline via initial).
            display = own.display,
            // visibility IS inherited: own wins, else parent's resolved value propagates.
            visibility = own.visibility ?: inherited.visibility,
            // paint-order IS inherited: own wins, else parent's resolved value propagates.
            paintOrder = own.paintOrder ?: inherited.paintOrder,
            // marker-start/mid/end ARE inherited (#185): own wins, else parent's resolved
            // value propagates (replacement inheritance, like paint-order).
            markerStart = own.markerStart ?: inherited.markerStart,
            markerMid = own.markerMid ?: inherited.markerMid,
            markerEnd = own.markerEnd ?: inherited.markerEnd,
            // image-rendering IS inherited: own wins, else parent's resolved value propagates.
            imageRendering = own.imageRendering ?: inherited.imageRendering,
            // shape-rendering IS inherited: own wins, else parent's resolved value propagates.
            shapeRendering = own.shapeRendering ?: inherited.shapeRendering,
            // transform-origin is NOT inherited: own value only (null = 0 0 via initial).
            transformOrigin = own.transformOrigin,
            // direction IS inherited: own wins, else parent's resolved value propagates.
            direction = own.direction ?: inherited.direction,
            // writing-mode IS inherited (issue #205).
            writingMode = own.writingMode ?: inherited.writingMode,
            // dominant-baseline IS inherited (issue #195).
            dominantBaseline = own.dominantBaseline ?: inherited.dominantBaseline,
            // alignment-baseline is NOT inherited: own value only.
            alignmentBaseline = own.alignmentBaseline,
            // unicode-bidi is NOT inherited: own value only (null = NORMAL via initial).
            unicodeBidi = own.unicodeBidi,
            // vector-effect is NOT inherited: own value only (null = None via initial).
            vectorEffect = own.vectorEffect,
            // viewport-fill is NOT inherited: own value only (null = none).
            // Rewrite Paint.CurrentColor here, mirroring the fill/stroke path, so
            // resolveViewportFill never sees the CurrentColor sentinel.
            viewportFill = own.viewportFill?.let { rewriteCurrentColor(it, resolvedColor) },
            // viewport-fill-opacity is NOT inherited: own value only (null = 1 via initial).
            viewportFillOpacity = own.viewportFillOpacity,
        )
    }

    /**
     * Rewrite [Paint.CurrentColor] (and [Paint.Solid] wrapping [Color.CurrentColor])
     * to [Paint.Solid] of [resolvedColor]. When [resolvedColor] is null or itself
     * [Color.CurrentColor], falls back to the INITIAL black.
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
                    Color.CurrentColor -> Paint.Solid(effectiveColor)
                }
            }

            Paint.None -> {
                paint
            }

            Paint.CurrentColor -> {
                Paint.Solid(effectiveColor)
            }

            is Paint.Ref -> {
                paint
            }

            // Context paints survive the cascade AS SENTINELS (issue #186):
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
}
