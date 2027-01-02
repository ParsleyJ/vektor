// Shares the BuildDslKt JVM facade with the generated BuildDslTwins.kt.
@file:kotlin.jvm.JvmMultifileClass
@file:kotlin.jvm.JvmName("BuildDslKt")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.PersistentList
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
 * @param effect The app-registered shader effect name (`vk:effect`), or `null`.
 * @param enableBackground The `enable-background` attribute — [EnableBackground.New]
 *   marks a candidate backdrop root for shader effects (ADR-0037, Decision 4);
 *   folded into [style], the parameter wins when both are given.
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
    effect: String? = null,
    enableBackground: EnableBackground? = null,
    block: context(ContainerScope) () -> Unit = {},
) {
    check(value = doc.root == null) { "document supports a single root <svg>" }
    val inner = ContainerScope()
    with(receiver = inner) { block() }
    doc.root =
        Build.svg(
            viewBox = viewBox,
            children = inner.childrenSnapshot(),
            preserveAspectRatio = preserveAspectRatio,
            style =
                if (enableBackground == null) {
                    style
                } else {
                    style.copy(enableBackground = enableBackground)
                },
            transform = transform,
            id = id,
            effect = effect,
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
    private val children: MutableList<SvgNode> = mutableListOf()

    internal fun appendChild(child: SvgNode) {
        children.add(element = child)
    }

    internal fun childrenSnapshot(): PersistentList<SvgNode> = children.toPersistentList()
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
    effect: String? = null,
): SvgImage =
    image(
        href = ImageRef.Unresolved(href = href),
        x = x,
        y = y,
        width = width,
        height = height,
        preserveAspectRatio = preserveAspectRatio,
        style = style,
        transform = transform,
        id = id,
        effect = effect,
    )

/**
 * Builder scope for [SvgText] runs: literal strings append via unary
 * plus; [tspan] nests a styled/positioned sub-scope.
 */
@VektorDsl
public class TextScope internal constructor() {
    private val runs: MutableList<SvgTextRun> = mutableListOf()

    internal fun appendRun(run: SvgTextRun) {
        runs.add(element = run)
    }

    internal fun runsSnapshot(): PersistentList<SvgTextRun> = runs.toPersistentList()
}

/** Append literal character data to a [TextScope]. */
context(scope: TextScope)
public operator fun String.unaryPlus() {
    scope.appendRun(run = SvgTextRun.Text(content = this))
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
    with(receiver = inner) { block() }
    scope.appendRun(
        run =
            SvgTextRun.Tspan(
                x = x,
                y = y,
                dx = dx,
                dy = dy,
                runs = inner.runsSnapshot(),
                style = style,
            ),
    )
}

/**
 * Receiver scope of the `linearGradient { ... }` / `radialGradient
 * { ... }` DSL blocks: collects `<stop>`s in declaration order.
 * Each offset is clamped to `0..1`, then raised to the previous
 * stop's offset if it would otherwise be smaller.
 */
@VektorDsl
public class GradientScope internal constructor() {
    private val stops: MutableList<SvgStop> = mutableListOf()

    internal fun appendStop(
        offset: Float,
        color: Color,
        opacity: Float,
    ) {
        val floor = stops.lastOrNull()?.offset ?: 0f
        stops +=
            SvgStop(
                offset = offset.coerceIn(minimumValue = 0f, maximumValue = 1f).coerceAtLeast(minimumValue = floor),
                stopColor = color,
                stopOpacity = opacity,
            )
    }

    internal fun stopsSnapshot(): PersistentList<SvgStop> = stops.toPersistentList()
}

/** Append one gradient stop to a [GradientScope]. */
context(scope: GradientScope)
public fun stop(
    offset: Float,
    color: Color,
    opacity: Float = 1f,
) {
    scope.appendStop(offset = offset, color = color, opacity = opacity)
}
