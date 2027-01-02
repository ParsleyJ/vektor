package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.anyNode
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.render.SlotPainter
import com.parsleyj.vektor.render.internal.domain.EFFECT_LAYER_MAX_PIXELS
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.largePatternCells
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import com.parsleyj.vektor.render.internal.domain.withoutShaderSteps
import com.parsleyj.vektor.scene.shaderEffectsOf
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import androidx.compose.ui.graphics.BlendMode as ComposeBlendMode
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint
import com.parsleyj.vektor.document.geometry.Size as CoreSize

/**
 * Held while an SVG text is measured AND painted, by every draw in the process,
 * because Compose's Skia text stack is not thread-safe at three levels:
 *
 * - A [TextMeasurer] returns one paragraph for texts that differ only in
 *   colour, and painting a text changes the colour of its paragraph.
 * - The fonts behind a measurer are registered and looked up without a lock.
 * - One cache of text styles serves all measurers of the process, without a
 *   lock. So a measurer per call or per thread does not replace this lock.
 *
 * A race here usually ends the process or never returns, without an exception.
 * Text laid out outside this renderer (the application's own, the debug
 * overlay's labels) does not take this lock.
 */
private val textLock: SynchronizedObject = SynchronizedObject()

/** Farther from the origin than any drawing reaches. */
private const val FAR: Float = 1e9f

private class EffectLayer(
    val pass: EffectPassContext,
    val nodes: DrawScope.(List<Renderable>) -> Unit,
    val block: DrawScope.() -> Unit,
)

/** Bounds of a layer that only the current clip limits. */
internal val UNBOUNDED: Rect = Rect(x = -FAR, y = -FAR, width = 2 * FAR, height = 2 * FAR)

private fun Container.containsReader(reader: Renderable): Boolean = children.anyNode { node -> node === reader }

/** An unbounded alpha clip uses the canvas clip rather than an estimate of its glyphs. */
internal val MaskSpec.isGlyphClip: Boolean
    get() =
        region.x == Float.NEGATIVE_INFINITY && region.y == Float.NEGATIVE_INFINITY &&
            region.width == Float.POSITIVE_INFINITY && region.height == Float.POSITIVE_INFINITY

/**
 * The default [TreeRenderer]: walks a projected [Renderable] tree and
 * emits fill-then-stroke Compose draw calls on a [DrawScope].
 *
 * Each [Renderable.ctm] is the node-local transform; nested groups
 * accumulate transforms naturally without an explicit CTM stack.
 *
 * Path translation is confined to a single [draw] pass: each call
 * opens a new [CanvasDrawSession], which owns that pass's [PathTranslator]
 * and carries the measurer, font resolver and slot painter borrowed for it,
 * and is threaded explicitly to the draw methods. Two coroutines/threads each
 * calling [draw] touch disjoint path caches. That guarantee covers only the
 * renderer-owned path state: the borrowed measurer, resolver and painter
 * (the shared default measurer included) are the caller's, and may be shared.
 * Text layout shares state in any case, so concurrent renders draw their
 * texts one at a time under [textLock].
 */
internal class ComposeCanvasRenderer : TreeRenderer {
    private val backdropRenderer = BackdropReaderRenderer(drawContainer = ::drawContainer)
    private val maskRenderer = MaskRenderer(drawNode = ::drawNode)

    override fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontResolver?,
        slotPainter: SlotPainter?,
        initialAmbientScale: Float,
        effects: ShaderEffects,
        onIssue: (SvgIssue) -> Unit,
        canvasToDocument: Affine,
        timeSeconds: Float,
    ) {
        // The drawing surface in device pixels: the visible canvas at entry. A
        // backdrop snapshot raster never grows past it, which bounds the memory
        // a reader can make the platform allocate under a view zoom.
        val surface =
            scope.drawContext.canvas
                .deviceMatrix()
                .apply(r = Rect(x = 0f, y = 0f, width = scope.size.width, height = scope.size.height))
        val session =
            CanvasDrawSession(
                textMeasurer = textMeasurer,
                fontResolver = fontResolver,
                slotPainter = slotPainter,
                effects = effects,
                onIssue = onIssue,
                documentTransform = canvasToDocument,
                backdrops = BackdropSession(platform = platformBackdropRecorder(), surface = surface),
                timeSeconds = timeSeconds,
            )
        // The root fit is already composed into each root Renderable's own ctm
        // by `toCanvas` (see ToCanvas.kt), so drawNode's node.ctm handling picks
        // it up; initialAmbientScale carries any scale the caller applies on the
        // scope outside the tree (a view zoom).
        try {
            for (node in tree) {
                drawNode(scope = scope, node = node, session = session, ambientScale = initialAmbientScale)
            }
        } finally {
            session.backdrops.close()
        }
    }

    private fun drawNode(
        scope: DrawScope,
        node: Renderable,
        session: CanvasDrawSession,
        ambientScale: Float,
    ) {
        // A prefix re-draw (backdrop snapshot) stops at its reader: the reader
        // and everything after it in walk order draw nothing.
        if (session.backdrops.cutoffReached) {
            return
        }
        if (node === session.backdrops.cutoff) {
            session.backdrops.cutoffReached = true
            return
        }
        val parentTransform = session.documentTransform
        session.documentTransform = parentTransform * node.ctm
        try {
            when (node) {
                is PathLike -> {
                    drawPath(scope = scope, node = node, session = session, ambientScale = ambientScale)
                }

                is Container -> {
                    drawContainer(scope = scope, container = node, session = session, ambientScale = ambientScale)
                }

                is ImageLike -> {
                    drawImage(scope = scope, node = node, paths = session.paths)
                }

                is TextLike -> {
                    val renderScale = ambientScale * node.ctm.scaleFactor()
                    synchronized(lock = textLock) {
                        drawTextNode(scope = scope, node = node, session = session) { paint, area ->
                            paintPath(
                                composePath = Path().apply { addRect(rect = area.toComposeRect()) },
                                paint = paint,
                                style = Fill,
                                renderScale = renderScale,
                                session = session,
                                blendMode = ComposeBlendMode.SrcIn,
                            )
                        }
                    }
                }

                // A slot draws only when the caller supplies a painter; headless
                // rendering passes none and the marker draws nothing.
                is SlotMarker -> {
                    session.slotPainter?.let { painter -> drawSlot(scope = scope, node = node, painter = painter) }
                }
            }
        } finally {
            session.documentTransform = parentTransform
        }
    }

    private fun drawSlot(
        scope: DrawScope,
        node: SlotMarker,
        painter: SlotPainter,
    ) {
        scope.applyCtm(transform = node.ctm) { painter.paint(scope = this, marker = node) }
    }

    /**
     * Draws a resolved raster image fitted into [ImageLike.dst] per
     * its preserveAspectRatio, clipped to the dst rect (the image
     * viewport hides `slice` overflow). [ImageRef.Unresolved] sources
     * draw NOTHING — the projection already reported the issue and
     * the reserved bounds are all the lenient contract asks for. A
     * foreign decoder's [ImageRef.CustomKey] this renderer does not
     * recognise (not [BitmapKey]) is treated the same way.
     *
     * Element opacity is composited through [withGroupAlpha] with
     * [ImageLike.dst] as the group bounds and the bitmap drawn at
     * `alpha = 1f` inside the layer. (Output is unchanged from a direct
     * `drawImage(alpha = opacity)`: an image is a single primitive with
     * no self-overlap, so layer-at-k equals draw-at-k.)
     * An image with a `mix-blend-mode` stands in a [Container] that carries
     * it, so [withGroupAlpha] (opacity-only) is enough here.
     */
    private fun drawImage(
        scope: DrawScope,
        node: ImageLike,
        paths: PathTranslator,
    ) {
        if (!node.visible) {
            return
        }
        val bitmapKey =
            when (val source = node.source) {
                is ImageRef.Unresolved -> {
                    return
                }

                is ImageRef.Resolved -> {
                    when (val key = source.key) {
                        is BitmapKey -> key

                        // A foreign decoder's CustomKey this renderer does
                        // not recognise: reserve the bounds, paint nothing —
                        // the same lenient contract as ImageRef.Unresolved.
                        is ImageRef.CustomKey -> return
                    }
                }
            }
        val bitmap = bitmapKey.bitmap
        val original = bitmapKey.reducedFrom
        val width = (original?.width ?: bitmap.width).toFloat()
        val height = (original?.height ?: bitmap.height).toFloat()
        val dst = node.dst
        val fit =
            Affine.translate(tx = dst.x, ty = dst.y) *
                viewBoxFit(
                    viewBox = Rect(x = 0f, y = 0f, width = width, height = height),
                    canvas = CoreSize(width = dst.width, height = dst.height),
                    par = node.fit,
                )
        val bitmapFit =
            if (original == null) {
                fit
            } else {
                fit * Affine.scale(sx = width / bitmap.width, sy = height / bitmap.height)
            }
        scope.applyCtm(transform = node.ctm) {
            withClip(clip = node.clip, paths = paths) {
                withGroupAlpha(opacity = node.opacity, bounds = node.dst) {
                    clipRect(left = dst.x, top = dst.y, right = dst.x + dst.width, bottom = dst.y + dst.height) {
                        applyCtm(transform = bitmapFit) {
                            when (node.imageRendering) {
                                ImageRendering.Smooth -> bitmapKey.sampling.draw(scope = this)

                                ImageRendering.Pixelated ->
                                    drawImage(
                                        image = bitmap,
                                        filterQuality = FilterQuality.None,
                                    )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Draw one [Container], compositing its children through the canonical
     * SVG layer nesting.
     *
     * **COMPOSITING ORDER (the invariant, written down once, here, where it
     * is implemented).** Outermost to innermost the nesting below is:
     *
     * ```
     * applyCtm(ctm)                        // transform
     *   withClip(clip)                     // clip-path (hard 1-bit region)
     *     withCompositingLayer(blend)      // mix-blend-mode of a masked container
     *       withMask(mask)                 // mask (soft coverage)
     *         withGroupLayer(opacity, …)   // group opacity + isolation, and the blend mode without a mask
     *           renderWithEffect(effect)   // filter — INNERMOST, wraps the children
     *             children
     * ```
     *
     * Reading it as SVG's rendering model: the FILTER applies first (closest
     * to the children), its result gets the group's opacity, the MASK
     * multiplies coverage over that, the outcome BLENDS with what is below,
     * and the CLIP cuts it all — "filter innermost, mask around it" (ADR-0014;
     * stated in `CONTEXT.md` §`<mask>`). The mask draws into a layer of its
     * own, where there is nothing to blend with, so the blend mode of a masked
     * container goes around it. [withGroupLayer] routes to [renderWithEffect]
     * when [Container.effect] is non-null, which applies opacity to the
     * FILTERED result per the [renderWithEffect] seam contract.
     *
     * Anyone re-ordering these wrappers is changing the SVG compositing
     * order — update this block and ADR-0014 together with the code.
     */
    private fun drawContainer(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
        ambientScale: Float,
    ) {
        val childScale = ambientScale * container.ctm.scaleFactor()
        val backdrop = readerBackdrop(scope = scope, container = container, session = session)
        var formsRoot = false
        val canvas = scope.drawContext.canvas
        canvas.save()
        try {
            formsRoot =
                enterBackdropRoot(scope = scope, container = container, session = session, ambientScale = ambientScale)
            if (container.ctm != Affine.identity()) {
                canvas.concat(matrix = container.ctm.toComposeMatrix())
            }
            if (containsCutoff(container = container, session = session)) {
                drawContainerChildren(scope = scope, container = container, session = session, childScale = childScale)
            } else {
                container.clip?.let {
                    canvas.clipPath(path = session.paths.buildClipRegion(definition = it), clipOp = ClipOp.Intersect)
                }
                val opacity =
                    if (container.mask?.isGlyphClip == true) {
                        1f
                    } else {
                        container.opacity
                    }
                val blend =
                    if (container.mask == null) {
                        container.blendMode
                    } else {
                        BlendMode.Normal
                    }
                with(receiver = maskRenderer) {
                    scope.withMask(container = container, session = session, ambientScale = childScale) {
                        withGroupLayer(
                            opacity = opacity,
                            container = container,
                            blendMode = blend,
                            isolated = container.isolated,
                            session = session,
                            backdrop = backdrop,
                            drawNodes = { nodes ->
                                drawFragmentNodes(
                                    scope = this,
                                    nodes = nodes,
                                    session = session,
                                    childScale = childScale,
                                )
                            },
                        ) {
                            drawContainerChildren(
                                scope = this,
                                container = container,
                                session = session,
                                childScale = childScale,
                            )
                        }
                    }
                }
            }
        } finally {
            try {
                canvas.restore()
            } finally {
                if (formsRoot) {
                    session.backdrops.exitRoot()
                }
            }
        }
    }

    // The reader snapshots the enclosing root before this container enters its own root.
    private fun readerBackdrop(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
    ): BackdropBinding? {
        val platform = session.backdrops.platform
        return if (platform != null && !session.suppressShaders) {
            backdropRenderer.readerBackdrop(
                scope = scope,
                container = container,
                session = session,
                platform = platform,
            )
        } else {
            null
        }
    }

    private fun enterBackdropRoot(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
        ambientScale: Float,
    ): Boolean {
        val root = container.backdropRoot ?: return false
        if (session.backdrops.platform == null) {
            return false
        }
        session.backdrops.enterRoot(
            frame =
                BackdropFrame(
                    container = container,
                    documentTransform = session.documentTransform,
                    ambientScale = ambientScale,
                    baseTransform = session.layerToOuter * scope.drawContext.canvas.deviceMatrix(),
                    samplingAdjustment = session.samplingAdjustment,
                    region = root.region,
                ),
        )
        return true
    }

    private fun containsCutoff(
        container: Container,
        session: CanvasDrawSession,
    ): Boolean = session.backdrops.cutoff?.let(block = container::containsReader) == true

    private inline fun drawContainerChildren(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
        childScale: Float,
    ) {
        val fill = container.viewportFill
        val rect = container.viewportRect
        if (fill != null && rect != null) {
            val viewport = Path().apply { addRect(rect = rect.toComposeRect()) }
            scope.paintPath(
                composePath = viewport,
                paint = fill,
                style = Fill,
                renderScale = childScale,
                session = session,
            )
        }
        for (child in container.children) {
            drawNode(scope = scope, node = child, session = session, ambientScale = childScale)
        }
    }

    private fun drawFragmentNodes(
        scope: DrawScope,
        nodes: List<Renderable>,
        session: CanvasDrawSession,
        childScale: Float,
    ) {
        session.withShadersSuppressedAndNoCutoff {
            for (node in nodes) {
                drawNode(scope = scope, node = node, session = session, ambientScale = childScale)
            }
        }
    }

    /** The bounds of a group don't include its slots: the content of a slot is measured after projection. */
    private fun layerBounds(container: Container): Rect =
        if (container.effect == null && container.children.anyNode { it is SlotMarker }) {
            UNBOUNDED
        } else {
            container.bounds
        }

    /**
     * Draws [node]'s fill and stroke onto [scope] in the sequence dictated
     * by [PathLike.paintOrder] (fill/stroke/markers slots).
     *
     * Nodes whose fill is [ResolvedPaint.None] with no stroke are skipped
     * entirely. When [PathLike.opacity] is `< 1` (a filled+stroked element
     * with partial element opacity), fill and stroke are drawn into one
     * offscreen layer composited at that alpha, so the stroke covers the fill
     * edge instead of blending against it.
     */
    private fun drawPath(
        scope: DrawScope,
        node: PathLike,
        session: CanvasDrawSession,
        ambientScale: Float,
    ) {
        if (!node.visible) {
            return
        }
        if (node.fill == ResolvedPaint.None && node.stroke == null) {
            return
        }

        // Apply the per-node winding rule to a defensive COPY of the
        // translated path: structurally-equal PathData shares one cached
        // instance within the draw pass, so mutating it in place would let
        // one node's fillType clobber another's.
        // Mirrors buildClipRegion's copy-before-mutate pattern.
        val composePath =
            Path().apply {
                addPath(path = session.paths.translate(data = node.path))
                fillType = node.fillRule.toPathFillType()
            }
        // Total device-pixels-per-user-unit factor at this shape, for
        // pattern-tile bitmap resolution (see paintPath / patternBrush).
        val renderScale = ambientScale * node.ctm.scaleFactor()
        scope.applyCtm(transform = node.ctm) {
            withClip(clip = node.clip, paths = session.paths) {
                withCompositingLayer(
                    opacity = node.opacity,
                    bounds = node.bounds,
                    blendMode = node.blendMode,
                    isolated = false,
                ) {
                    drawShape(composePath = composePath, node = node, renderScale = renderScale, session = session)
                }
            }
        }
    }

    /**
     * Paints the fill and stroke of [node] in the resolved paint-order sequence.
     *
     * Each slot in [PathLike.paintOrder] is visited in order; the MARKERS slot stays a
     * structural no-op here BY DESIGN. Marker symbols are not painted at
     * this draw site: the projection stage synthesises one ordinary `<g>`
     * Renderable per marker vertex (see
     * `com.parsleyj.vektor.core.projection.internal.domain.MarkerProjection`), so they
     * paint through the normal container/shape draw path — this slot never gains
     * draw logic. The canonical FILL→STROKE→MARKERS order produces byte-identical
     * output to the previous hardcoded fill-then-stroke implementation.
     */
    private fun DrawScope.drawShape(
        composePath: Path,
        node: PathLike,
        renderScale: Float,
        session: CanvasDrawSession,
    ) {
        for (slot in node.paintOrder) {
            when (slot) {
                PaintOrderSlot.FILL -> {
                    paintPath(
                        composePath = composePath,
                        paint = node.fill,
                        style = Fill,
                        renderScale = renderScale,
                        session = session,
                    )
                }

                PaintOrderSlot.STROKE -> {
                    node.stroke?.let { stroke ->
                        paintPath(
                            composePath = composePath,
                            paint = stroke.paint,
                            style = stroke.toComposeStroke(),
                            renderScale = renderScale,
                            session = session,
                        )
                    }
                }

                // Markers paint as ordinary <g> Renderables synthesised by the
                // projection stage (MarkerProjection), NOT at this draw
                // site — so this slot is permanently inert, not merely deferred.
                PaintOrderSlot.MARKERS -> {
                    Unit
                }
            }
        }
    }

    /**
     * One paint application: solids by color (their composed alpha is
     * premultiplied into the color), gradients by platform brush with
     * the paint-level alpha applied as the draw's layer alpha.
     *
     * **Gotcha — the solid/gradient alpha fork is a platform constraint.** A
     * Compose [ComposeColor] carries an alpha channel, so a solid folds its
     * composed alpha straight into the color via [withGroupAlpha]; an
     * [androidx.compose.ui.graphics.Brush] carries none, so gradient opacity
     * has to ride the draw call's own `alpha` parameter. Do not "unify" the
     * gradient branch through [withGroupAlpha] — there is nothing to fold into.
     */
    private fun DrawScope.paintPath(
        composePath: Path,
        paint: ResolvedPaint,
        style: androidx.compose.ui.graphics.drawscope.DrawStyle,
        renderScale: Float,
        session: CanvasDrawSession,
        blendMode: ComposeBlendMode = ComposeBlendMode.SrcOver,
    ) {
        when (paint) {
            ResolvedPaint.None -> {
                Unit
            }

            is ResolvedPaint.Solid -> {
                drawPath(
                    path = composePath,
                    color =
                        ComposeColor(
                            red = paint.color.r,
                            green = paint.color.g,
                            blue = paint.color.b,
                            alpha = paint.color.a,
                        ),
                    style = style,
                    blendMode = blendMode,
                )
            }

            is ResolvedPaint.Gradient -> {
                // NOT routed through withGroupAlpha: a Brush cannot carry a
                // group alpha, so gradient opacity rides the draw's `alpha`
                // (the fill/stroke-opacity product; NOT baked into the stops).
                drawPath(
                    path = composePath,
                    brush = gradientBrush(gradient = paint),
                    alpha = paint.alpha,
                    style = style,
                    blendMode = blendMode,
                )
            }

            is ResolvedPaint.Pattern -> {
                // Same Brush-alpha constraint as gradients: the pattern's
                // composed opacity rides the draw's `alpha` (a Brush carries
                // no alpha channel, so the group-alpha cannot be baked in).
                val canvasTransform = drawContext.canvas.deviceMatrix()
                val deviceTransform =
                    canvasTransform.patternDeviceTransform(
                        renderScale = renderScale,
                        samplingAdjustment = session.samplingAdjustment,
                    )
                val cells =
                    largePatternCells(
                        pattern = paint,
                        bounds = composePath.paintedBounds(style = style),
                        deviceTransform = deviceTransform,
                    )
                if (cells == null) {
                    patternBrush(
                        pattern = paint,
                        deviceTransform = deviceTransform,
                        canvasTransform = canvasTransform,
                    ) { adjustment ->
                        val tileSession =
                            CanvasDrawSession(
                                textMeasurer = session.textMeasurer,
                                fontResolver = session.fontResolver,
                                slotPainter = null,
                                samplingAdjustment = adjustment,
                            )
                        paint.tile.forEach { node ->
                            drawNode(scope = this, node = node, session = tileSession, ambientScale = renderScale)
                        }
                    }.use { brush ->
                        drawPath(
                            path = composePath,
                            brush = brush,
                            alpha = paint.alpha,
                            style = style,
                            blendMode = blendMode,
                        )
                    }
                } else {
                    // One session for all cells: each path is translated once.
                    val tileSession =
                        CanvasDrawSession(
                            textMeasurer = session.textMeasurer,
                            fontResolver = session.fontResolver,
                            slotPainter = null,
                            samplingAdjustment = session.samplingAdjustment,
                        )
                    val layerPaint =
                        ComposePaint().apply {
                            alpha = paint.alpha
                            this.blendMode = blendMode
                        }
                    drawPatternCells(path = composePath, style = style, paint = layerPaint, cells = cells) {
                        paint.tile.forEach { node ->
                            drawNode(scope = this, node = node, session = tileSession, ambientScale = renderScale)
                        }
                    }
                }
            }
        }
    }

    /** Without a nested adjustment, preserve canvas resolution and grow uniformly if ambient scale requires more. */
    private fun Affine.patternDeviceTransform(
        renderScale: Float,
        samplingAdjustment: Affine?,
    ): Affine {
        if (samplingAdjustment != null) {
            return samplingAdjustment * Affine(a = a, b = b, c = c, d = d, e = 0f, f = 0f)
        }
        val matrixScale = scaleFactor()
        return if (matrixScale > 0f) {
            val growth = max(a = 1f, b = renderScale / matrixScale)
            Affine(a = a * growth, b = b * growth, c = c * growth, d = d * growth, e = 0f, f = 0f)
        } else {
            Affine.scale(sx = renderScale, sy = renderScale)
        }
    }

    /**
     * Route [block]'s draws through an offscreen layer that composes them
     * at [opacity] with [blendMode] and [isolated] semantics, and, when
     * [effect] is non-null, applies the filter.
     *
     * - `effect == null` → delegates to [withCompositingLayer] (the fast path;
     *   no extra saveLayer when opacity is also ≥ 1, blend is Normal, and not
     *   isolated).
     * - `effect != null` → routes [block]'s draws through [renderWithEffect],
     *   which fully wraps them: it opens an effect layer using the container bounds (already
     *   outset by the effect's spread at projection time — see
     *   [FilterProjection.outsetBounds]), runs the children, and composites the
     *   layer back with the filter applied. Skiko attaches the native image-filter;
     *   Android records into a `RenderNode` (or an offscreen-bitmap fallback).
     *   This guarantees the blur halo has room to spread beyond the sharp edge.
     * - `effect != null` with a [blendMode] other than Normal → the filtered
     *   result goes into one more layer, composited at [opacity] with [blendMode].
     *   That layer is not cut to the bounds: a filter that paints transparent
     *   black reaches beyond them (see [renderWithEffect]).
     *
     * Nothing is drawn outside the filter's region ([FilterGraphSpec.region]).
     */
    private inline fun DrawScope.withGroupLayer(
        opacity: Float,
        container: Container,
        blendMode: BlendMode,
        isolated: Boolean,
        session: CanvasDrawSession,
        backdrop: BackdropBinding?,
        noinline drawNodes: DrawScope.(List<Renderable>) -> Unit,
        noinline block: DrawScope.() -> Unit,
    ) {
        val effect = container.effect
        if (effect == null) {
            withCompositingLayer(
                opacity = opacity,
                bounds = layerBounds(container = container),
                blendMode = blendMode,
                isolated = isolated,
                block = block,
            )
            return
        }
        val layer =
            prepareEffectLayer(
                container = container,
                session = session,
                backdrop = backdrop,
                drawNodes = drawNodes,
                block = block,
            )
        withinRegion(region = effect.region) {
            if (blendMode == BlendMode.Normal) {
                renderWithEffect(
                    scope = this,
                    pass = layer.pass,
                    opacity = opacity,
                    drawNodes = layer.nodes,
                    drawChildren = layer.block,
                )
            } else {
                renderBlendedEffect(layer = layer, opacity = opacity, blendMode = blendMode, isolated = isolated)
            }
        }
    }

    private fun DrawScope.renderBlendedEffect(
        layer: EffectLayer,
        opacity: Float,
        blendMode: BlendMode,
        isolated: Boolean,
    ) {
        withCompositingLayer(opacity = opacity, bounds = UNBOUNDED, blendMode = blendMode, isolated = isolated) {
            renderWithEffect(
                scope = this,
                pass = layer.pass,
                opacity = 1f,
                drawNodes = layer.nodes,
                drawChildren = layer.block,
            )
        }
    }

    private fun DrawScope.prepareEffectLayer(
        container: Container,
        session: CanvasDrawSession,
        backdrop: BackdropBinding?,
        drawNodes: DrawScope.(List<Renderable>) -> Unit,
        block: DrawScope.() -> Unit,
    ): EffectLayer {
        val effect = requireNotNull(value = container.effect)
        val activeEffect =
            if (session.suppressShaders) {
                effect.withoutShaderSteps()
            } else {
                effect
            }
        val parentMatrix = drawContext.canvas.deviceMatrix()
        val layerNodes: DrawScope.(List<Renderable>) -> Unit =
            if (session.samplingAdjustment == null) {
                drawNodes
            } else {
                { nodes -> withLayerSampling(session = session, parentMatrix = parentMatrix) { drawNodes(nodes) } }
            }
        val layerBlock: DrawScope.() -> Unit =
            if (!effectLayersChangeCoordinates() && session.samplingAdjustment == null) {
                block
            } else {
                {
                    withLayerCoordinates(session = session, parentMatrix = parentMatrix) {
                        if (session.samplingAdjustment == null) {
                            block()
                        } else {
                            withLayerSampling(session = session, parentMatrix = parentMatrix, block = block)
                        }
                    }
                }
            }
        val bounds = layerBounds(container = container)
        val inputs =
            EffectInputs(
                effects = session.effects,
                onIssue = session::reportIssue,
                timeSeconds = session.timeSeconds,
                masked = session.masked,
            )
        val pass =
            EffectPassContext(
                bounds = bounds,
                effect = activeEffect,
                inputs = inputs,
                documentBounds = session.documentTransform.apply(r = bounds),
                backdrop = backdrop,
            )
        return EffectLayer(pass = pass, nodes = layerNodes, block = layerBlock)
    }

    private inline fun DrawScope.withLayerCoordinates(
        session: CanvasDrawSession,
        parentMatrix: Affine,
        block: DrawScope.() -> Unit,
    ) {
        val previous = session.layerToOuter
        val inverse = drawContext.canvas.deviceMatrix().inverseOrNull()
        if (inverse != null) {
            session.layerToOuter = previous * parentMatrix * inverse
        }
        try {
            block()
        } finally {
            session.layerToOuter = previous
        }
    }

    /** Run [block] with nothing drawn outside the filter region [region], or as it is without one. */
    private inline fun DrawScope.withinRegion(
        region: Rect?,
        block: DrawScope.() -> Unit,
    ) {
        if (region == null) {
            block()
        } else {
            clipRect(left = region.x, top = region.y, right = region.right, bottom = region.bottom) { block() }
        }
    }

    /**
     * The uniform area-scale factor `sqrt(|det|)` of this transform — the
     * device-pixels-per-user-unit factor it contributes regardless of any
     * rotation component.
     *
     * Unlike the column lengths of a transform (which size a pattern tile),
     * the determinant-based factor is exactly multiplicative under
     * composition — `sqrt(|det(A∘B)|) ==
     * sqrt(|det A|) * sqrt(|det B|)` — so accumulating it node-by-node while
     * walking the tree (see [drawContainer] / [drawPath]) yields the exact
     * total ancestor scale at any depth, even through rotated groups, without
     * needing an explicit composed-matrix stack.
     */
    private fun Affine.scaleFactor(): Float = sqrt(x = abs(x = a * d - b * c))

    /** Map the winding rule onto Compose's [PathFillType]. */
    private fun FillRule.toPathFillType(): PathFillType =
        when (this) {
            FillRule.NonZero -> PathFillType.NonZero
            FillRule.EvenOdd -> PathFillType.EvenOdd
        }
}

/**
 * Map the VeKTor [BlendMode] to the Compose [ComposeBlendMode] constant used
 * in [ComposePaint.blendMode] for saveLayer compositing.
 *
 * Coverage: all 16 CSS `mix-blend-mode` keywords. Exhaustive `when` — no `else`
 * — so adding a new [BlendMode] member breaks here at compile time.
 *
 * Notable mappings:
 * - [BlendMode.Normal] → [ComposeBlendMode.SrcOver] (plain alpha compositing)
 * - [BlendMode.Multiply] → [ComposeBlendMode.Multiply] (Skia kMultiply;
 *   W3C CSS compositing spec §8.1. Empirically validated against resvg: Compose
 *   Multiply scores 99.95 SSIM vs resvg's multiply.svg; the prior Modulate
 *   mapping scored only 55.83 — Modulate is a fundamentally different Skia
 *   operator that multiplies all four channels including alpha.)
 * - [BlendMode.HardLight] → [ComposeBlendMode.Hardlight] (lowercase 'l')
 * - [BlendMode.SoftLight] → [ComposeBlendMode.Softlight] (lowercase 'l')
 * - [BlendMode.Color] → [ComposeBlendMode.Color] (alias resolves via `ComposeBlendMode`)
 */
internal fun BlendMode.toComposeBlendMode(): ComposeBlendMode = COMPOSE_BLEND_MODES.getValue(key = this)

private val COMPOSE_BLEND_MODES: Map<BlendMode, ComposeBlendMode> =
    mapOf(
        BlendMode.Normal to ComposeBlendMode.SrcOver,
        BlendMode.Multiply to ComposeBlendMode.Multiply,
        BlendMode.Screen to ComposeBlendMode.Screen,
        BlendMode.Overlay to ComposeBlendMode.Overlay,
        BlendMode.Darken to ComposeBlendMode.Darken,
        BlendMode.Lighten to ComposeBlendMode.Lighten,
        BlendMode.ColorDodge to ComposeBlendMode.ColorDodge,
        BlendMode.ColorBurn to ComposeBlendMode.ColorBurn,
        BlendMode.HardLight to ComposeBlendMode.Hardlight,
        BlendMode.SoftLight to ComposeBlendMode.Softlight,
        BlendMode.Difference to ComposeBlendMode.Difference,
        BlendMode.Exclusion to ComposeBlendMode.Exclusion,
        BlendMode.Hue to ComposeBlendMode.Hue,
        BlendMode.Saturation to ComposeBlendMode.Saturation,
        BlendMode.Color to ComposeBlendMode.Color,
        BlendMode.Luminosity to ComposeBlendMode.Luminosity,
    )

/**
 * One [ComposeCanvasRenderer.draw] pass: the [PathTranslator] and [LineMeasurer] it owns
 * and the [fontResolver], [slotPainter] and text measurer it borrows from the caller.
 * Each pass opens its own, so a draw nested in a slot painter or a pattern tile
 * gets a fresh one; nothing keeps it after the pass returns.
 * [samplingAdjustment] caps nested pattern bitmap enlargement in tile bitmap axes. It is
 * temporarily mapped into offscreen layer axes while their callbacks draw, then restored.
 */
internal class CanvasDrawSession(
    internal val textMeasurer: TextMeasurer?,
    internal val fontResolver: FontResolver?,
    internal val slotPainter: SlotPainter?,
    internal var samplingAdjustment: Affine? = null,
    internal val effects: ShaderEffects = shaderEffectsOf(),
    private val onIssue: (SvgIssue) -> Unit = {},
    internal var documentTransform: Affine = Affine.identity(),
    internal var suppressShaders: Boolean = false,
    internal var layerToOuter: Affine = Affine.identity(),
    internal var masked: Boolean = false,
    internal val backdrops: BackdropSession = BackdropSession(),
    internal val timeSeconds: Float = 0f,
) {
    private val reportedIssues: MutableSet<SvgIssue> = mutableSetOf()
    internal val paths: PathTranslator = PathTranslator()
    internal val lineMeasurer: LineMeasurer? = textMeasurer?.let(block = ::LineMeasurer)

    /** Draws an auxiliary subtree without shaders or the prefix cutoff, then restores both states. */
    internal inline fun <T> withShadersSuppressedAndNoCutoff(block: () -> T): T {
        val previous = suppressShaders
        val cutoff = backdrops.cutoff
        val reached = backdrops.cutoffReached
        suppressShaders = true
        backdrops.cutoff = null
        backdrops.cutoffReached = false
        try {
            return block()
        } finally {
            suppressShaders = previous
            backdrops.cutoff = cutoff
            backdrops.cutoffReached = reached
        }
    }

    internal fun reportIssue(issue: SvgIssue) {
        if (reportedIssues.add(element = issue)) {
            onIssue(issue)
        }
    }
}

/**
 * Clip everything [block] draws to the materialized [clip] region
 * (node-local space — callers invoke this inside [applyCtm]).
 * `null` short-circuits to a plain [block] call.
 *
 * File-level (not a [ComposeCanvasRenderer] member) so the text draw
 * steps in `TextDrawing.kt` share the exact same clip semantics as the
 * shape/image/container draws.
 */
internal inline fun DrawScope.withClip(
    clip: ClipDefinition?,
    paths: PathTranslator,
    block: DrawScope.() -> Unit,
) {
    if (clip == null) {
        block()
    } else {
        clipPath(path = paths.buildClipRegion(definition = clip), clipOp = ClipOp.Intersect) { block() }
    }
}

/**
 * Apply [transform] to [this] draw scope for the duration of
 * [block]. Identity transforms are short-circuited so flat docs
 * (every node at the root, identity local CTM) do not pay for
 * matrix push/pop.
 *
 * File-level (not a [ComposeCanvasRenderer] member) so the text draw
 * steps in `TextDrawing.kt` share the exact same CTM handling as the
 * shape/image/container draws.
 */
internal inline fun DrawScope.applyCtm(
    transform: Affine,
    block: DrawScope.() -> Unit,
) {
    if (transform == Affine.identity()) {
        block()
    } else {
        withTransform(transformBlock = {
            transform(matrix = transform.toComposeMatrix())
        }) { block() }
    }
}
