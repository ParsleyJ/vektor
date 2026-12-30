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
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.anyNode
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.render.SlotPainter
import com.parsleyj.vektor.render.ShaderEffects
import com.parsleyj.vektor.render.shaderEffectsOf
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.EFFECT_LAYER_MAX_PIXELS
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import com.parsleyj.vektor.render.internal.domain.withoutShaderSteps
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.internal.domain.largePatternCells
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import androidx.compose.ui.graphics.BlendMode as ComposeBlendMode
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint
import com.parsleyj.vektor.core.geometry.Size as CoreSize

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

/** Bounds of a layer that only the current clip limits. */
private val UNBOUNDED: Rect = Rect(-FAR, -FAR, 2 * FAR, 2 * FAR)

/** An unbounded alpha clip uses the canvas clip rather than an estimate of its glyphs. */
private val MaskSpec.isGlyphClip: Boolean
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
        val surface = scope.drawContext.canvas.deviceMatrix().apply(Rect(0f, 0f, scope.size.width, scope.size.height))
        val session = CanvasDrawSession(
            textMeasurer, fontResolver, slotPainter, effects = effects, onIssue = onIssue, documentTransform = canvasToDocument,
            backdrops = BackdropSession(platformBackdropRecorder(), surface = surface),
            timeSeconds = timeSeconds,
        )
        // The root fit is already composed into each root Renderable's own ctm
        // by `toCanvas` (see ToCanvas.kt), so drawNode's node.ctm handling picks
        // it up; initialAmbientScale carries any scale the caller applies on the
        // scope outside the tree (a view zoom).
        try {
            for (node in tree) {
                drawNode(scope, node, session, initialAmbientScale)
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
                    drawPath(scope, node, session, ambientScale)
                }

                is Container -> {
                    drawContainer(scope, node, session, ambientScale)
                }

                is ImageLike -> {
                    drawImage(scope, node, session.paths)
                }

                is TextLike -> {
                    val renderScale = ambientScale * node.ctm.scaleFactor()
                    synchronized(textLock) {
                        drawTextNode(scope, node, session) { paint, area ->
                            paintPath(Path().apply { addRect(area.toComposeRect()) }, paint, Fill, renderScale, session, ComposeBlendMode.SrcIn)
                        }
                    }
                }

                // A slot draws only when the caller supplies a painter; headless
                // rendering passes none and the marker draws nothing.
                is SlotMarker -> {
                    session.slotPainter?.let { painter -> drawSlot(scope, node, painter) }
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
        scope.applyCtm(node.ctm) { painter.paint(this, node) }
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
            Affine.translate(dst.x, dst.y) *
                viewBoxFit(
                    Rect(0f, 0f, width, height),
                    CoreSize(dst.width, dst.height),
                    node.fit,
                )
        val bitmapFit =
            if (original == null) {
                fit
            } else {
                fit * Affine.scale(width / bitmap.width, height / bitmap.height)
            }
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                withGroupAlpha(node.opacity, node.dst) {
                    clipRect(dst.x, dst.y, dst.x + dst.width, dst.y + dst.height) {
                        applyCtm(bitmapFit) {
                            when (node.imageRendering) {
                                ImageRendering.Smooth -> bitmapKey.sampling.draw(this)
                                ImageRendering.Pixelated -> drawImage(bitmap, filterQuality = FilterQuality.None)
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
        // The scale a child (or mask content, drawn in the same coordinate
        // frame — see withMask) sees once container.ctm is applied.
        val childScale = ambientScale * container.ctm.scaleFactor()
        val backdrops = session.backdrops
        val platform = backdrops.platform
        // A reader's snapshot is taken BEFORE this container's own wrappers
        // open and BEFORE its own root frame is pushed: a container that is
        // both root and reader reads the root ABOVE it (ADR-0037, Decision 4).
        val backdrop =
            if (platform != null && !session.suppressShaders) {
                readerBackdrop(scope, container, session, platform)
            } else {
                null
            }
        val root = container.backdropRoot
        val formsRoot = platform != null && root != null
        if (formsRoot) {
            backdrops.enterRoot(
                BackdropFrame(
                    container = container,
                    documentTransform = session.documentTransform,
                    ambientScale = ambientScale,
                    baseTransform = scope.drawContext.canvas.deviceMatrix(),
                    samplingAdjustment = session.samplingAdjustment,
                    region = root?.region,
                ),
            )
        }
        try {
            scope.applyCtm(container.ctm) {
                withClip(container.clip, session.paths) {
                    val isGlyphClip = container.mask?.isGlyphClip == true
                    withMask(
                        container = container,
                        session = session,
                        ambientScale = childScale,
                        drawMasked = {
                            withGroupLayer(
                                if (isGlyphClip) {
                                    1f
                                } else {
                                    container.opacity
                                },
                                layerBounds(container),
                                container.effect,
                                if (container.mask == null) {
                                    container.blendMode
                                } else {
                                    BlendMode.Normal
                                },
                                container.isolated,
                                session,
                                backdrop,
                                drawNodes = { nodes ->
                                    for (n in nodes) {
                                        drawNode(this, n, session, childScale)
                                    }
                                },
                            ) {
                                // Viewport background fill: draw a filled rect
                                // covering the viewport before any content, when the root
                                // <svg> carries a `viewport-fill` property. The paint is
                                // already opacity-folded (viewport-fill-opacity × alpha).
                                val vFill = container.viewportFill
                                val vRect = container.viewportRect
                                if (vFill != null && vRect != null) {
                                    val viewport = Path().apply { addRect(vRect.toComposeRect()) }
                                    paintPath(viewport, vFill, Fill, childScale, session)
                                }
                                for (child in container.children) {
                                    drawNode(this, child, session, childScale)
                                }
                            }
                        },
                    )
                }
            }
        } finally {
            if (formsRoot) {
                backdrops.exitRoot()
            }
        }
    }

    /**
     * The backdrop binding for [container] when it is a backdrop reader (ADR-0037,
     * Decision 4), or `null`. A reader is a container whose effect graph carries a
     * shader step whose registered program declares a `uniform shader backdrop`
     * input. With no root on the session's stack the reader keeps today's
     * transparent backdrop and reports ONE warning per draw pass (deduplicated
     * like the other shader issues). With a root, the snapshot is the cached
     * binding for this reader or a fresh prefix re-draw.
     */
    private fun readerBackdrop(
        scope: DrawScope,
        container: Container,
        session: CanvasDrawSession,
        platform: BackdropRecorder,
    ): BackdropBinding? {
        val graph = container.effect ?: return null
        if (triageEffect(graph) == EffectTriage.Suppressed) {
            return null
        }
        val readers = graph.backdropReaders(session.effects)
        if (readers.isEmpty()) {
            return null
        }
        val backdrops = session.backdrops
        val frame = backdrops.nearestRoot()
        if (frame == null) {
            for (reader in readers) {
                session.reportIssue(
                    SvgIssue(Severity.Warning, "shader effect '${reader.effectName}' declares a backdrop input but no backdrop root encloses it", null),
                )
            }
            return null
        }
        val cached = backdrops.bindingFor(container.nodeId)
        if (cached != null) {
            return cached
        }
        val binding = recordPrefixBackdrop(scope, frame, container, session, platform)
        if (binding != null) {
            backdrops.rememberBinding(container.nodeId, binding)
        }
        return binding
    }

    /**
     * The backdrop snapshot for [reader] under [frame]'s root: re-draw the root's
     * subtree into a fresh platform recording through a session that stops at
     * [reader], so the picture holds exactly what the root has drawn before the
     * reader. The re-draw re-enters the root's own [drawContainer], so the root's
     * wrappers apply as they do live, and pre-applies the root's base transform so
     * every draw sees the live device matrix. Earlier readers inside the re-draw
     * reuse their cached bindings, so a later reader sees an earlier reader's
     * output. Returns `null` when the geometry is singular, the crop is empty,
     * the clamped device crop is empty or over the effect-layer pixel budget
     * (one warning), or the re-draw never reached the reader.
     */
    private fun recordPrefixBackdrop(
        scope: DrawScope,
        frame: BackdropFrame,
        reader: Container,
        session: CanvasDrawSession,
        platform: BackdropRecorder,
    ): BackdropBinding? {
        val rootToDevice = frame.baseTransform * frame.container.ctm
        val readerToDevice = scope.drawContext.canvas.deviceMatrix() * reader.ctm
        val rootInverse = rootToDevice.inverseOrNull() ?: return null
        val readerInverse = readerToDevice.inverseOrNull() ?: return null
        val area = (rootInverse * readerToDevice).apply(reader.bounds)
        val region = frame.region
        val crop =
            if (region == null) {
                area
            } else {
                area.intersect(region) ?: return null
            }
        if (crop.isEmpty) {
            return null
        }
        // Clamp the snapshot to the visible surface: a reader far past it (a
        // zoomed view, a huge element) must not make the platform allocate past
        // it. ponytail: content just outside the surface reads transparent, so
        // a blur at the surface edge fades there; the upgrade path is a margin
        // of the program's reach around the surface.
        val deviceBounds = rootToDevice.apply(crop).intersect(session.backdrops.surface) ?: return null
        if (deviceBounds.width * deviceBounds.height > EFFECT_LAYER_MAX_PIXELS.toFloat()) {
            session.reportIssue(
                SvgIssue(Severity.Warning, "backdrop snapshot too large for the effect-layer pixel budget; it reads transparent", null),
            )
            return null
        }
        val prefixSession =
            CanvasDrawSession(
                session.textMeasurer,
                session.fontResolver,
                session.slotPainter,
                samplingAdjustment = frame.samplingAdjustment,
                effects = session.effects,
                onIssue = session::reportIssue,
                documentTransform = frame.documentTransform,
                backdrops = session.backdrops.prefixSession(reader),
            )
        val request =
            BackdropRequest(
                baseTransform = frame.baseTransform,
                cropTransform = rootToDevice,
                crop = crop,
                deviceBounds = deviceBounds,
                pictureToReader = readerInverse,
            )
        val binding =
            platform.recordBackdrop(scope, request) {
                drawContainer(this, frame.container, prefixSession, frame.ambientScale)
            }
        if (!prefixSession.backdrops.cutoffReached) {
            // The re-draw never reached the reader: the picture would hold
            // content from after it. Discard rather than hand over a wrong backdrop.
            binding?.close()
            return null
        }
        return binding
    }

    /** The bounds of a group don't include its slots: the content of a slot is measured after projection. */
    private fun layerBounds(container: Container): Rect =
        if (container.effect == null && container.children.anyNode { it is SlotMarker }) {
            UNBOUNDED
        } else {
            container.bounds
        }

    /**
     * Route [drawMasked] through [renderWithMask] when [Container.mask] is non-null,
     * using its content as the mask draw and its region as the clip rect.
     * The mask content is drawn by walking [MaskSpec.content] through the same
     * [drawNode] dispatch used for container children. The masked result is
     * composited with the container's blend mode.
     *
     * A `null` mask short-circuits to a plain [drawMasked] call (the fast path
     * for the overwhelming majority of elements).
     *
     * Not inline: [drawMasked] would be copied to both calls, and the frame of
     * [drawContainer], which is on the stack once for each nested group, would
     * more than double.
     */
    private fun DrawScope.withMask(
        container: Container,
        session: CanvasDrawSession,
        ambientScale: Float,
        drawMasked: DrawScope.() -> Unit,
    ) {
        val mask = container.mask
        if (mask == null) {
            drawMasked()
            return
        }
        val isGlyphClip = mask.isGlyphClip
        val region =
            if (isGlyphClip) {
                null
            } else {
                mask.region
            }
        val opacity =
            if (isGlyphClip) {
                container.opacity
            } else {
                1f
            }
        withCompositingLayer(opacity, region ?: UNBOUNDED, container.blendMode, isolated = false) {
            val parentMatrix = drawContext.canvas.deviceMatrix()
            renderWithMask(
                scope = this,
                region = region,
                maskType = mask.maskType,
                drawMaskContent = {
                    val previous = session.suppressShaders
                    session.suppressShaders = true
                    try {
                        withLayerSampling(session, parentMatrix) {
                            for (maskChild in mask.content) {
                                drawNode(this, maskChild, session, ambientScale)
                            }
                        }
                    } finally {
                        session.suppressShaders = previous
                    }
                },
                drawMaskedContent =
                    if (session.samplingAdjustment == null) {
                        drawMasked
                    } else {
                        { withLayerSampling(session, parentMatrix, drawMasked) }
                    },
            )
        }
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
                addPath(session.paths.translate(node.path))
                fillType = node.fillRule.toPathFillType()
            }
        // Total device-pixels-per-user-unit factor at this shape, for
        // pattern-tile bitmap resolution (see paintPath / patternBrush).
        val renderScale = ambientScale * node.ctm.scaleFactor()
        scope.applyCtm(node.ctm) {
            withClip(node.clip, session.paths) {
                withCompositingLayer(node.opacity, node.bounds, node.blendMode, isolated = false) {
                    drawShape(composePath, node, renderScale, session)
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
                    paintPath(composePath, node.fill, Fill, renderScale, session)
                }

                PaintOrderSlot.STROKE -> {
                    node.stroke?.let { stroke ->
                        paintPath(composePath, stroke.paint, stroke.toComposeStroke(), renderScale, session)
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
                    color = ComposeColor(paint.color.r, paint.color.g, paint.color.b, paint.color.a),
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
                    brush = gradientBrush(paint),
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
                val deviceTransform = canvasTransform.patternDeviceTransform(renderScale, session.samplingAdjustment)
                val cells = largePatternCells(paint, composePath.paintedBounds(style), deviceTransform)
                if (cells == null) {
                    patternBrush(paint, deviceTransform, canvasTransform) { adjustment ->
                        val tileSession =
                            CanvasDrawSession(
                                session.textMeasurer,
                                session.fontResolver,
                                slotPainter = null,
                                samplingAdjustment = adjustment,
                            )
                        paint.tile.forEach { node -> drawNode(this, node, tileSession, renderScale) }
                    }.use { brush ->
                        drawPath(path = composePath, brush = brush, alpha = paint.alpha, style = style, blendMode = blendMode)
                    }
                } else {
                    // One session for all cells: each path is translated once.
                    val tileSession =
                        CanvasDrawSession(
                            session.textMeasurer,
                            session.fontResolver,
                            slotPainter = null,
                            samplingAdjustment = session.samplingAdjustment,
                        )
                    val layerPaint =
                        ComposePaint().apply {
                            alpha = paint.alpha
                            this.blendMode = blendMode
                        }
                    drawPatternCells(composePath, style, layerPaint, cells) {
                        paint.tile.forEach { node -> drawNode(this, node, tileSession, renderScale) }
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
            return samplingAdjustment * Affine(a, b, c, d, 0f, 0f)
        }
        val matrixScale = scaleFactor()
        return if (matrixScale > 0f) {
            val growth = max(1f, renderScale / matrixScale)
            Affine(a * growth, b * growth, c * growth, d * growth, 0f, 0f)
        } else {
            Affine.scale(renderScale, renderScale)
        }
    }

    /**
     * Composite everything [block] draws as ONE group at [opacity].
     *
     * `opacity >= 1` short-circuits to a plain [block] call; `<= 0`
     * draws nothing (the subtree is invisible). Otherwise the draws go
     * into an offscreen layer bounded by [bounds] (node-local space —
     * callers invoke this inside their [applyCtm] scope) and the layer
     * is composited back at [opacity].
     *
     * **Gotcha:** the layer rect also clips: [bounds] must already
     * cover everything the block draws. [PathLike.bounds] is outset by
     * half the stroke width, but miter spikes beyond the miter-limit
     * ratio can still exceed it (documented on [PathLike.bounds]).
     */
    private inline fun DrawScope.withGroupAlpha(
        opacity: Float,
        bounds: Rect,
        block: DrawScope.() -> Unit,
    ) {
        when {
            opacity >= 1f -> {
                block()
            }

            opacity <= 0f -> {
                Unit
            }

            else -> {
                val canvas = drawContext.canvas
                canvas.saveLayer(
                    bounds.toComposeRect(),
                    ComposePaint().apply { alpha = opacity },
                )
                try {
                    block()
                } finally {
                    canvas.restore()
                }
            }
        }
    }

    /**
     * Composite everything [block] draws as ONE group, applying [opacity],
     * [blendMode], and [isolated] compositing semantics.
     *
     * A saveLayer is opened when any of the following applies:
     * - [opacity] is strictly less than `1f` (group-compositing alpha)
     * - [blendMode] is not [BlendMode.Normal] (non-standard compositing operator)
     * - [isolated] is `true` (explicit `isolation:isolate` forces an isolated group)
     *
     * `opacity <= 0` draws nothing (subtree invisible). When none of the three
     * conditions holds, [block] draws straight onto the caller's canvas — no
     * layer, no offscreen buffer, no cost.
     */
    private inline fun DrawScope.withCompositingLayer(
        opacity: Float,
        bounds: Rect,
        blendMode: BlendMode,
        isolated: Boolean,
        block: DrawScope.() -> Unit,
    ) {
        val needsLayer = opacity < 1f || blendMode != BlendMode.Normal || isolated
        when {
            opacity <= 0f -> {
                Unit
            }

            !needsLayer -> {
                block()
            }

            else -> {
                val composeBlend = blendMode.toComposeBlendMode()
                val canvas = drawContext.canvas
                canvas.saveLayer(
                    bounds.toComposeRect(),
                    ComposePaint().apply {
                        alpha = opacity
                        this.blendMode = composeBlend
                    },
                )
                try {
                    block()
                } finally {
                    canvas.restore()
                }
            }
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
     *   which fully wraps them: it opens an effect layer using [bounds] (already
     *   outset by the effect's spread at projection time — see
     *   [FilterProjection.outsetBounds]), runs the children, and composites the
     *   layer back with the filter applied. Skiko attaches the native image-filter;
     *   Android records into a `RenderNode` (or an offscreen-bitmap fallback).
     *   This guarantees the blur halo has room to spread beyond the sharp edge.
     * - `effect != null` with a [blendMode] other than Normal → the filtered
     *   result goes into one more layer, composited at [opacity] with [blendMode].
     *   That layer is not cut to [bounds]: a filter that paints transparent
     *   black reaches beyond them (see [renderWithEffect]).
     *
     * Nothing is drawn outside the filter's region ([FilterGraphSpec.region]).
     */
    private inline fun DrawScope.withGroupLayer(
        opacity: Float,
        bounds: Rect,
        effect: FilterGraphSpec?,
        blendMode: BlendMode,
        isolated: Boolean,
        session: CanvasDrawSession,
        backdrop: BackdropBinding?,
        noinline drawNodes: DrawScope.(List<Renderable>) -> Unit,
        noinline block: DrawScope.() -> Unit,
    ) {
        if (effect == null) {
            withCompositingLayer(opacity, bounds, blendMode, isolated, block)
            return
        }
        val activeEffect =
            if (session.suppressShaders) {
                effect.withoutShaderSteps()
            } else {
                effect
            }
        withinRegion(effect.region) {
            val parentMatrix = drawContext.canvas.deviceMatrix()
            val layerNodes: DrawScope.(List<Renderable>) -> Unit =
                if (session.samplingAdjustment == null) {
                    drawNodes
                } else {
                    { nodes -> withLayerSampling(session, parentMatrix) { drawNodes(nodes) } }
                }
            val layerBlock: DrawScope.() -> Unit =
                if (session.samplingAdjustment == null) {
                    block
                } else {
                    { withLayerSampling(session, parentMatrix, block) }
                }
            val inputs = EffectInputs(session.effects, session::reportIssue, session.timeSeconds)
            val pass = EffectPassContext(bounds, activeEffect, inputs, session.documentTransform.apply(bounds), backdrop)
            if (blendMode == BlendMode.Normal) {
                renderWithEffect(this, pass, opacity, layerNodes, layerBlock)
            } else {
                withCompositingLayer(opacity, UNBOUNDED, blendMode, isolated) {
                    renderWithEffect(this, pass, opacity = 1f, layerNodes, layerBlock)
                }
            }
        }
    }

    /** Keep the tile-axis adjustment aligned when an effect records into another canvas. */
    private inline fun DrawScope.withLayerSampling(
        session: CanvasDrawSession,
        parentMatrix: Affine,
        block: DrawScope.() -> Unit,
    ) {
        val previous = session.samplingAdjustment
        val matrix = drawContext.canvas.deviceMatrix()
        if (previous == null || matrix == parentMatrix) {
            block()
            return
        }
        val linear = Affine(matrix.a, matrix.b, matrix.c, matrix.d, 0f, 0f)
        val inverse =
            try {
                linear.inverse()
            } catch (_: ArithmeticException) {
                null
            }
        if (inverse != null) {
            val parent = Affine(parentMatrix.a, parentMatrix.b, parentMatrix.c, parentMatrix.d, 0f, 0f)
            session.samplingAdjustment = previous * parent * inverse
        }
        try {
            block()
        } finally {
            session.samplingAdjustment = previous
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
            clipRect(region.x, region.y, region.right, region.bottom) { block() }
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
    private fun Affine.scaleFactor(): Float = sqrt(abs(a * d - b * c))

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
private fun BlendMode.toComposeBlendMode(): ComposeBlendMode =
    when (this) {
        BlendMode.Normal -> ComposeBlendMode.SrcOver
        BlendMode.Multiply -> ComposeBlendMode.Multiply
        BlendMode.Screen -> ComposeBlendMode.Screen
        BlendMode.Overlay -> ComposeBlendMode.Overlay
        BlendMode.Darken -> ComposeBlendMode.Darken
        BlendMode.Lighten -> ComposeBlendMode.Lighten
        BlendMode.ColorDodge -> ComposeBlendMode.ColorDodge
        BlendMode.ColorBurn -> ComposeBlendMode.ColorBurn
        BlendMode.HardLight -> ComposeBlendMode.Hardlight
        BlendMode.SoftLight -> ComposeBlendMode.Softlight
        BlendMode.Difference -> ComposeBlendMode.Difference
        BlendMode.Exclusion -> ComposeBlendMode.Exclusion
        BlendMode.Hue -> ComposeBlendMode.Hue
        BlendMode.Saturation -> ComposeBlendMode.Saturation
        BlendMode.Color -> ComposeBlendMode.Color
        BlendMode.Luminosity -> ComposeBlendMode.Luminosity
    }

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
    internal val backdrops: BackdropSession = BackdropSession(),
    internal val timeSeconds: Float = 0f,
) {
    private val reportedIssues: MutableSet<SvgIssue> = mutableSetOf()
    internal val paths: PathTranslator = PathTranslator()
    internal val lineMeasurer: LineMeasurer? = textMeasurer?.let(::LineMeasurer)

    internal fun reportIssue(issue: SvgIssue) {
        if (reportedIssues.add(issue)) {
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
        clipPath(paths.buildClipRegion(clip), ClipOp.Intersect) { block() }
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
            transform(transform.toComposeMatrix())
        }) { block() }
    }
}

/** One shader step of a [FilterGraphSpec] whose registered program declares a backdrop input. */
private class BackdropReader(
    val effectName: String,
    val program: String,
)

/**
 * The shader steps of this graph whose programs declare a `uniform shader backdrop`
 * input and resolve in [effects]. Steps with an unknown effect name report their own
 * issue at draw time and read nothing, so they are not readers here.
 */
private fun FilterGraphSpec.backdropReaders(effects: ShaderEffects): List<BackdropReader> =
    nodes.mapNotNull { node ->
        val step = node.op.shaderStepOrNull() ?: return@mapNotNull null
        val program = effects.entries[step.effect]?.program ?: return@mapNotNull null
        if (declaresBackdrop(program)) {
            BackdropReader(step.effect, program)
        } else {
            null
        }
    }
