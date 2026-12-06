// Shares the BuildDslKt JVM facade with the generated BuildDslTwins.kt (issue #279).
@file:kotlin.jvm.JvmMultifileClass
@file:kotlin.jvm.JvmName("BuildDslKt")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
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
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * DSL-scope marker for the [Build] receivers — keeps inner scopes
 * from accidentally calling outer-scope receivers (e.g., calling
 * `svg(...)` from inside a `ContainerScope`).
 */
@DslMarker
public annotation class VektorDsl

/**
 * Receiver scope inside a [Build.document] block — the place where
 * the single root `<svg>` is declared via [svg].
 */
@VektorDsl
public class DocumentScope internal constructor() {
    internal var root: SvgSvg? = null
}

/**
 * Declare the document's root `<svg>` with the given [viewBox], [style],
 * and node-local [transform]. The [block] populates the root's children
 * via a [ContainerScope].
 *
 * @param viewBox The `viewBox` attribute; `null` means no viewBox is declared.
 * @param style Presentation attributes for the `<svg>` element.
 * @param transform Node-local affine applied before the canvas-fit transform.
 * @param preserveAspectRatio Fit policy applied by [viewBoxFit] when [viewBox]
 *   is non-null. Defaults to [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
 * @param block DSL block that appends child nodes to this `<svg>`.
 *
 * @throws IllegalStateException if called more than once within the same
 *   [DocumentScope] — SVG documents have a single root element.
 */
context(doc: DocumentScope)
public fun svg(
    viewBox: Rect?,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    id: String? = null,
    block: context(ContainerScope) () -> Unit = {},
) {
    check(doc.root == null) { "document supports a single root <svg>" }
    val inner = ContainerScope()
    with(inner) { block() }
    doc.root =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = inner.children.toPersistentList(),
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
            id = id,
        )
}

/**
 * Receiver scope inside an `svg { ... }` (or, in later phases, a
 * `g { ... }`) block. Each node builder ([circle], [rect], ...) mints
 * a fresh `NodeId`, returns the constructed node, and appends it to
 * this scope's accumulating children list.
 *
 * Every builder returns the constructed node so the caller can grab
 * its `NodeId` for downstream [SvgDocument.set] / `findById` use.
 */
@VektorDsl
public class ContainerScope internal constructor() {
    internal val children: MutableList<SvgNode> = mutableListOf()
}

/** Append a freshly minted [SvgImage] with an [ImageRef.Unresolved] href. */
context(scope: ContainerScope)
public fun image(
    href: String,
    x: Float = 0f,
    y: Float = 0f,
    width: Float? = null,
    height: Float? = null,
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgImage =
    image(
        ImageRef.Unresolved(href),
        x,
        y,
        width,
        height,
        preserveAspectRatio,
        style,
        transform,
        id,
    )

/**
 * Builder scope for [SvgText] runs: literal strings append via unary
 * plus; [tspan] nests a styled/positioned sub-scope.
 */
@VektorDsl
public class TextScope internal constructor() {
    internal val runs: MutableList<SvgTextRun> = mutableListOf()
}

/** Append literal character data to a [TextScope]. */
context(scope: TextScope)
public operator fun String.unaryPlus() {
    scope.runs += SvgTextRun.Text(this)
}

/** Append a `<tspan>` run with its own pen controls and style layer. */
context(scope: TextScope)
public fun tspan(
    x: Float? = null,
    y: Float? = null,
    dx: Float = 0f,
    dy: Float = 0f,
    style: Style = Style(),
    block: context(TextScope) () -> Unit = {},
) {
    val inner = TextScope()
    with(inner) { block() }
    scope.runs +=
        SvgTextRun.Tspan(
            x = x,
            y = y,
            dx = dx,
            dy = dy,
            runs = inner.runs.toPersistentList(),
            style = style,
        )
}

/**
 * Receiver scope of the `linearGradient { ... }` / `radialGradient
 * { ... }` DSL blocks: collects `<stop>`s in declaration order.
 * Offsets are clamped to `0..1` and made non-decreasing (the SVG
 * stop-list normalization the parser applies too).
 */
@VektorDsl
public class GradientScope internal constructor() {
    internal val stops: MutableList<SvgStop> = mutableListOf()
}

/** Append one gradient stop to a [GradientScope]. */
context(scope: GradientScope)
public fun stop(
    offset: Float,
    color: Color,
    opacity: Float = 1f,
) {
    val floor = scope.stops.lastOrNull()?.offset ?: 0f
    scope.stops +=
        SvgStop(
            offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
            stopColor = color,
            stopOpacity = opacity,
        )
}
