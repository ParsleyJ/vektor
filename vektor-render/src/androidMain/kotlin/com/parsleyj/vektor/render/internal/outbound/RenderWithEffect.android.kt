package com.parsleyj.vektor.render.internal.outbound

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.AndroidEffectPlan
import com.parsleyj.vektor.render.internal.domain.CHANNEL_MAX
import com.parsleyj.vektor.render.internal.domain.EffectLayerGeometry
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.ShadowGeometry
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import com.parsleyj.vektor.render.internal.domain.deviceIsotropic
import com.parsleyj.vektor.render.internal.domain.deviceX
import com.parsleyj.vektor.render.internal.domain.deviceY
import com.parsleyj.vektor.render.internal.domain.effectLayerGeometry
import com.parsleyj.vektor.render.internal.domain.isDisabledPassThrough
import com.parsleyj.vektor.render.internal.domain.planAndroidEffect
import com.parsleyj.vektor.render.internal.domain.stackBlurArgb
import com.parsleyj.vektor.render.internal.domain.triageEffect
import kotlin.math.roundToInt

/** Name given to the offscreen [android.graphics.RenderNode] of an effect layer. */
private const val EFFECT_NODE_NAME: String = "vektor-effect"

/** Smallest blur radius passed to [BlurMaskFilter], which rejects zero. */
private const val MIN_BLUR_RADIUS: Float = 0.001f

/** Bitmap.copy mutability: Java's `copy(Config, Boolean)` takes no named arguments. */
private const val MUTABLE_COPY: Boolean = true

/** Number of floats in an `android.graphics.Matrix` (3×3, row-major). */
private const val MATRIX_VALUE_COUNT: Int = 9

/**
 * Layer geometry for [bounds] at the device scale of [scope]'s current canvas
 * matrix, so the backing bitmap or `RenderNode` is allocated at device
 * resolution rather than one pixel per user unit.
 *
 * Shared by the effect and mask tiers. A file-level `internal fun`, not a
 * member, so both `.android.kt` files use the same derivation.
 */
internal fun deviceEffectLayerGeometry(
    scope: DrawScope,
    bounds: Rect,
): EffectLayerGeometry {
    val matrix = android.graphics.Matrix()
    scope.drawContext.canvas.nativeCanvas
        .getMatrix(matrix)
    val values = FloatArray(MATRIX_VALUE_COUNT)
    matrix.getValues(values)
    return effectLayerGeometry(
        bounds = bounds,
        scaleX = canvasAxisScale(values[android.graphics.Matrix.MSCALE_X], values[android.graphics.Matrix.MSKEW_Y]),
        scaleY = canvasAxisScale(values[android.graphics.Matrix.MSKEW_X], values[android.graphics.Matrix.MSCALE_Y]),
    )
}

/**
 * Records [drawContent] into [target], sized to [geom]'s device-pixel extent.
 *
 * The recording is scaled by the device scale about the origin, then translated
 * by the user-unit record offset, so the children land at their device-resolution
 * bitmap-local position (see [EffectLayerGeometry]).
 */
internal fun drawEffectLayerContent(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    target: Canvas,
    drawContent: DrawScope.() -> Unit,
) {
    CanvasDrawScope().draw(
        density = scope.drawContext.density,
        layoutDirection = scope.layoutDirection,
        canvas = target,
        size = Size(geom.bitmapWidth.toFloat(), geom.bitmapHeight.toFloat()),
    ) {
        scale(geom.scaleX, geom.scaleY, pivot = Offset.Zero) {
            translate(geom.recordDx, geom.recordDy) {
                drawContent()
            }
        }
    }
}

/**
 * {@inheritDoc}
 *
 * Two tiers based on canvas hardware-acceleration and API level:
 * - Hardware-accelerated canvas, API ≥ 31: renders via a native
 *   `android.graphics.RenderEffect` attached to a `RenderNode`.
 * - Software canvas or API < 31: renders to an offscreen bitmap, applies a
 *   CPU stack-blur approximation, and composites back at [opacity].
 *
 * **Graph degradation (documented):** Android applies only the
 * graph's FINAL node — `in`/`result` chains collapse to their last primitive.
 * The Skiko backends are the resvg-graded reference; Android parity for full
 * chains is future work. The SVG §15.18 in-error rule still applies to the
 * whole graph: a disabled `feConvolveMatrix` ANYWHERE suppresses the element.
 *
 * **Opacity ordering:** [opacity] multiplies the FILTERED result
 * (`RenderNode.alpha` / the composite paint), never the filter input. Every
 * path that draws the children unfiltered goes through [drawUnfiltered], which
 * puts them in a group-alpha layer like the skiko reference.
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
) {
    when (triageEffect(effect)) {
        EffectTriage.Unfiltered -> {
            drawUnfiltered(scope, bounds, opacity, drawChildren)
        }

        // SVG §15.18: the whole filtered element is fully transparent — nothing is drawn.
        EffectTriage.Suppressed -> {
            Unit
        }

        EffectTriage.Filtered -> {
            renderFinalNode(scope, bounds, effect.nodes.last().op, opacity, drawChildren)
        }
    }
}

/**
 * Draws [drawChildren] without a filter, as one group at [opacity]: overlapping children don't
 * show through each other. At full opacity they draw straight onto the canvas, without a layer.
 */
private fun drawUnfiltered(
    scope: DrawScope,
    bounds: Rect,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    if (opacity >= 1f) {
        scope.drawChildren()
        return
    }
    val canvas = scope.drawContext.canvas
    canvas.saveLayer(bounds.toComposeRect(), Paint().apply { alpha = opacity })
    try {
        scope.drawChildren()
    } finally {
        canvas.restore()
    }
}

/**
 * Applies [lastOp], the graph's final primitive, to [drawChildren]: the only
 * node Android renders.
 */
private fun renderFinalNode(
    scope: DrawScope,
    bounds: Rect,
    lastOp: RenderEffectSpec,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Disable guards from before graph lowering, preserved for the final node: blur with
    // σ ≤ 0 and morphology with any radius ≤ 0 pass the source through unchanged.
    if (isDisabledPassThrough(lastOp)) {
        drawUnfiltered(scope, bounds, opacity, drawChildren)
        return
    }
    val hardwareAccelerated = scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated
    val plan = planAndroidEffect(lastOp, bounds, hardwareAccelerated, Build.VERSION.SDK_INT)
    when (plan) {
        is AndroidEffectPlan.RenderNode -> {
            renderViaRenderNode(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.OffscreenFallback -> {
            renderViaOffscreenFallback(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.Flood -> {
            renderViaFlood(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.ColorMatrix -> {
            renderViaColorMatrix(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.ComponentTransfer -> {
            renderViaComponentTransfer(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.Offset -> {
            renderViaOffset(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.Morphology -> {
            renderViaMorphology(scope, bounds, plan, opacity, drawChildren)
        }

        is AndroidEffectPlan.ConvolveMatrix -> {
            renderViaConvolveMatrix(scope, bounds, plan, opacity, drawChildren)
        }

        AndroidEffectPlan.Unsupported -> {
            // Two/N-input graph ops: documented
            // degraded output on Android — render the children unfiltered.
            drawUnfiltered(scope, bounds, opacity, drawChildren)
        }
    }
}

/**
 * Solid-colour generator path (`feFlood`).
 *
 * `feFlood` is a GENERATOR: it ignores its input and fills the filter region with
 * a constant colour, so this path draws a filled rect over [bounds] and does NOT
 * draw the source ([drawChildren] is intentionally unused). A trivial filled rect
 * — no `RenderEffect` is needed on Android, so this is REAL (not a stub).
 *
 * The flood colour ([plan].color) already carries `flood-opacity` pre-multiplied
 * into alpha; the element's group-compositing [opacity] is folded on top into the
 * final alpha (mirroring the skiko Flood path).
 */
private fun renderViaFlood(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.Flood,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    val c = plan.color
    val argb = Color.Resolved(c.r, c.g, c.b, c.a * opacity).toArgb()
    scope.drawContext.canvas.nativeCanvas.drawRect(
        bounds.x,
        bounds.y,
        bounds.x + bounds.width,
        bounds.y + bounds.height,
        android.graphics.Paint().apply { color = argb },
    )
}

/**
 * Spatial convolution path (`feConvolveMatrix`).
 *
 * Android exposes no *purpose-built* convolution `RenderEffect` (no
 * `createConvolveEffect`, and `ColorMatrixColorFilter` is a per-pixel colour op,
 * not a spatial kernel) — but the implementation is NOT limited to the CPU.
 * An AGSL `RuntimeShader` via `RenderEffect.createRuntimeShaderEffect` (API ≥ 33) can
 * sample neighbour texels to run this separable kernel on the GPU, plugging into
 * the same `RenderNode` path as the blur; raw GLES (`android.opengl.*`, ES3) is a
 * broader-reach option that can also cover the software-canvas tier. A CPU
 * offscreen pass (mirroring [renderViaMorphology]) stays the deterministic,
 * headless-safe fallback.
 *
 * Not implemented yet: renders [drawChildren] UNFILTERED (pass-through), like
 * [renderViaMorphology]. The gap is pinned by the Skiko-graded reference
 * render tests.
 *
 * TODO: apply [plan]'s kernel (extent [plan].orderX × [plan].orderY,
 *   gain `1 / [plan].divisor`, [plan].bias, anchor [plan].targetX × [plan].targetY,
 *   [plan].edgeMode, [plan].preserveAlpha) — prefer a `createRuntimeShaderEffect`
 *   (API ≥ 33) / GLES GPU pass for this spatial kernel, with a CPU offscreen
 *   fallback — then composite at [opacity].
 *   Honor [plan].disabled: when `true`, render transparent (RGBA 0,0,0,0) and
 *   skip convolution entirely, matching the skiko in-error path (SVG §15.18).
 */
private fun renderViaConvolveMatrix(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.ConvolveMatrix,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Not implemented yet: no convolution applied yet — render unfiltered. See TODO above.
    drawUnfiltered(scope, bounds, opacity, drawChildren)
}

/**
 * Geometric erode/dilate path (`feMorphology`).
 *
 * Android exposes no *purpose-built* morphology `RenderEffect` (no
 * `createErodeEffect` / `createDilateEffect`, and `ColorMatrixColorFilter` is a
 * per-pixel colour op, not a spatial kernel) — but the implementation is NOT limited
 * to the CPU. An AGSL `RuntimeShader` via `RenderEffect.createRuntimeShaderEffect`
 * (API ≥ 33) can take per-channel min/max over the neighbourhood on the GPU
 * (separable into two 1-D passes), plugging into the same `RenderNode` path as the
 * blur; raw GLES (`android.opengl.*`, ES3) is a broader-reach option that can also
 * cover the software-canvas tier. A CPU offscreen pass stays the deterministic,
 * headless-safe fallback.
 *
 * Not implemented yet: renders [drawChildren] UNFILTERED (pass-through), like
 * [renderViaComponentTransfer]. The gap is pinned by the Skiko-graded
 * reference render tests.
 *
 * TODO: apply [plan]'s erode/dilate kernel (half-extent [plan].rx ×
 *   [plan].ry, per [plan].operator) — prefer a `createRuntimeShaderEffect`
 *   (API ≥ 33) / GLES GPU pass for this spatial kernel, with a CPU offscreen
 *   fallback — then composite at [opacity].
 */
private fun renderViaMorphology(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.Morphology,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Not implemented yet: no erode/dilate applied yet — render unfiltered. See TODO above.
    drawUnfiltered(scope, bounds, opacity, drawChildren)
}

/**
 * Pure-translation path (`feOffset`).
 *
 * The implementation must shift the source by ([AndroidEffectPlan.Offset.dx],
 * [AndroidEffectPlan.Offset.dy]) — on API ≥ 31 via a
 * `android.graphics.RenderEffect.createOffsetEffect` attached to a `RenderNode`
 * (mirroring [renderViaRenderNode]), with an offscreen-bitmap + `translate`
 * fallback for pre-API-31 / software canvases.
 *
 * Not implemented yet: renders [drawChildren] UNTRANSLATED (pass-through), like
 * [renderViaComponentTransfer]. The gap is pinned by the Skiko-graded
 * reference render tests.
 *
 * TODO: translate the recorded children by ([plan].dx, [plan].dy) via
 *   `RenderEffect.createOffsetEffect` on API ≥ 31, plus a software fallback that
 *   draws the offscreen bitmap at the offset; composite at [opacity].
 */
private fun renderViaOffset(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.Offset,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Not implemented yet: no translation applied yet — render unfiltered. See TODO above.
    drawUnfiltered(scope, bounds, opacity, drawChildren)
}

/**
 * Per-pixel, per-channel transfer path.
 *
 * Android exposes no purpose-built per-channel table colour filter (no
 * `createTableColorFilterEffect`, and `ColorMatrixColorFilter` is a 4×5 matrix,
 * not arbitrary LUTs). Unlike the spatial kernels ([renderViaMorphology],
 * [renderViaConvolveMatrix]), this is a per-pixel O(n) op, so a CPU offscreen LUT
 * pass is the simplest, deterministic choice; an AGSL `RuntimeShader` LUT via
 * `RenderEffect.createRuntimeShaderEffect` (API ≥ 33) is a possible GPU
 * alternative but rarely worth it here.
 *
 * Not implemented yet: renders [drawChildren] UNFILTERED (pass-through), like
 * the pre-API-31 colour-matrix path in [renderViaColorMatrix]. The gap is
 * pinned by the Skiko-graded reference render tests.
 *
 * TODO: apply [plan]'s four 256-entry LUTs per channel over an
 *   offscreen bitmap (read pixels, map each channel byte through its table,
 *   write back), then composite at [opacity]. A `createRuntimeShaderEffect`
 *   (API ≥ 33) LUT shader is an optional GPU alternative.
 */
private fun renderViaComponentTransfer(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.ComponentTransfer,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Not implemented yet: no per-channel LUT application yet — render unfiltered. See TODO above.
    drawUnfiltered(scope, bounds, opacity, drawChildren)
}

/**
 * Per-pixel colour-matrix path.
 *
 * Records [drawChildren] into a `RenderNode` covering [bounds] and attaches a
 * `android.graphics.RenderEffect.createColorFilterEffect` built from an
 * `android.graphics.ColorMatrixColorFilter` over the plan's 20-float matrix
 * (API ≥ 31), then draws the node back at [opacity].
 *
 * Incomplete: applies the colour filter but has NO offscreen/software
 * fallback for pre-API-31 or software canvases.
 *
 * TODO: add a pre-API-31 / software-canvas fallback that applies
 *   the ColorMatrixColorFilter via an offscreen bitmap + paint colorFilter,
 *   mirroring [renderViaOffscreenFallback]. Wire the plan selection in
 *   [planAndroidEffect] accordingly if a fallback tier is introduced.
 */
private fun renderViaColorMatrix(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.ColorMatrix,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        // Not implemented yet: no pre-S fallback yet — render unfiltered. See TODO above.
        drawUnfiltered(scope, bounds, opacity, drawChildren)
        return
    }

    val geom = deviceEffectLayerGeometry(scope, bounds)

    val node = android.graphics.RenderNode(EFFECT_NODE_NAME)
    node.setPosition(0, 0, geom.bitmapWidth, geom.bitmapHeight)
    node.alpha = opacity

    val recordingCanvas = node.beginRecording()
    try {
        drawEffectLayerContent(scope, geom, Canvas(recordingCanvas), drawChildren)
    } finally {
        node.endRecording()
    }

    node.setRenderEffect(androidColorMatrixEffectFor(plan))

    drawEffectNodeAt(scope, geom, node)
}

/**
 * Draws the finished effect [node] into [scope]'s canvas at the layer's layout
 * position: translated by the user-unit composite offset, then scaled by the
 * inverse device scale so the device-resolution node maps 1:1 to device pixels.
 */
private fun drawEffectNodeAt(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    node: android.graphics.RenderNode,
) {
    val nativeCanvas = scope.drawContext.canvas.nativeCanvas
    nativeCanvas.save()
    nativeCanvas.translate(geom.compositeDx, geom.compositeDy)
    nativeCanvas.scale(1f / geom.scaleX, 1f / geom.scaleY)
    nativeCanvas.drawRenderNode(node)
    nativeCanvas.restore()
}

/**
 * Build an `android.graphics.RenderEffect` that applies the plan's expanded
 * 20-float RGBA matrix as a `ColorMatrixColorFilter` (API ≥ 31).
 *
 * **Gotcha:** requires API ≥ 31; only call this on the colour-matrix path.
 */
private fun androidColorMatrixEffectFor(plan: AndroidEffectPlan.ColorMatrix): android.graphics.RenderEffect {
    val colorFilter = android.graphics.ColorMatrixColorFilter(plan.matrix.toFloatArray())
    return android.graphics.RenderEffect.createColorFilterEffect(colorFilter)
}

/**
 * Hardware-accelerated effect path for API ≥ 31.
 *
 * Records [drawChildren] into a `RenderNode` covering [bounds], attaches a
 * `android.graphics.RenderEffect` for [plan], sets [opacity], and draws the
 * node onto the native canvas.
 *
 * **Gotcha:** a `RenderNode` must be drawn onto a hardware-accelerated canvas.
 * Calling this on a software canvas (e.g. test injection) is guarded by an
 * early-return that falls through to unfiltered children.
 */
private fun renderViaRenderNode(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.RenderNode,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        // Safety guard: the plan should never be RenderNode on pre-S, but
        // if it somehow is (e.g. test injection), fall through unfiltered.
        drawUnfiltered(scope, bounds, opacity, drawChildren)
        return
    }

    val geom = deviceEffectLayerGeometry(scope, bounds)

    // The RenderNode covers only the effect bounds at device resolution: origin
    // is (0,0), extent is (bitmapWidth × bitmapHeight). The composite offset is
    // applied ONCE when drawing the node back (see drawEffectNodeAt).
    val node = android.graphics.RenderNode(EFFECT_NODE_NAME)
    node.setPosition(0, 0, geom.bitmapWidth, geom.bitmapHeight)
    node.alpha = opacity

    val recordingCanvas = node.beginRecording()
    try {
        drawEffectLayerContent(scope, geom, Canvas(recordingCanvas), drawChildren)
    } finally {
        node.endRecording()
    }

    node.setRenderEffect(androidRenderEffectFor(plan, geom))

    drawEffectNodeAt(scope, geom, node)
}

/**
 * Build an `android.graphics.RenderEffect` from the resolved geometry in [plan].
 * For a plain blur, returns a `createBlurEffect`; for a drop shadow, composes
 * an offset+tinted blur behind the unfiltered source via
 * `createBlendModeEffect`.
 *
 * **Gotcha:** requires API ≥ 31; only call this on the `RenderNode` path.
 */
private fun androidRenderEffectFor(
    plan: AndroidEffectPlan.RenderNode,
    geom: EffectLayerGeometry,
): android.graphics.RenderEffect {
    val blurEffect =
        android.graphics.RenderEffect.createBlurEffect(
            geom.deviceX(plan.blurRadiusX),
            geom.deviceY(plan.blurRadiusY),
            android.graphics.Shader.TileMode.DECAL,
        )
    val shadow = plan.shadow ?: return blurEffect

    // Drop-shadow composite: offset+blur tinted to the flood color, drawn behind
    // the unfiltered source so the element sits on top of its shadow.
    //
    // Compose chain (API 31):
    //   1. tint the blurred image to the shadow color via a color-filter effect
    //   2. offset it by (dx, dy)
    //   3. blend the un-effected source over the top
    //
    // android.graphics.RenderEffect.createColorFilterEffect / createOffsetEffect /
    // createBlendModeEffect are all API 31.
    val argb = shadow.color.toArgb()
    val colorFilter =
        android.graphics.PorterDuff.Mode.SRC_IN.let { mode ->
            android.graphics.PorterDuffColorFilter(argb, mode)
        }
    val tintedBlur = android.graphics.RenderEffect.createColorFilterEffect(colorFilter, blurEffect)
    val offsetShadow =
        android.graphics.RenderEffect.createOffsetEffect(geom.deviceX(shadow.dx), geom.deviceY(shadow.dy), tintedBlur)

    // Blend the un-effected source on top of the shadow layer.
    val sourceEffect = android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
    return android.graphics.RenderEffect.createBlendModeEffect(
        offsetShadow,
        sourceEffect,
        android.graphics.BlendMode.SRC_OVER,
    )
}

/**
 * CPU fallback path — software canvas or API < 31.
 *
 * Renders [drawChildren] to an offscreen [ImageBitmap] sized to [bounds], then:
 * - for a plain blur: applies a separable CPU stack-blur in-place;
 * - for a drop shadow: produces a [BlurMaskFilter]-blurred silhouette in the
 *   flood colour and composites it behind the unfiltered source.
 *
 * The composite is drawn back into [scope] at [opacity].
 *
 * **Gotcha:** the drop-shadow fallback uses a `BlurMaskFilter` silhouette, not
 * a true Gaussian — the result approximates the spec but differs from the
 * RenderNode and Skiko paths near soft edges.
 */
private fun renderViaOffscreenFallback(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.OffscreenFallback,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    val geom = deviceEffectLayerGeometry(scope, bounds)
    val w = geom.bitmapWidth
    val h = geom.bitmapHeight

    // Render the children into an offscreen bitmap at device resolution. The
    // record offset and scale place a child at container-local (bounds.x + cx,
    // bounds.y + cy) at bitmap-local (cx * scaleX, cy * scaleY).
    val offscreen = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    drawEffectLayerContent(scope, geom, Canvas(offscreen), drawChildren)

    val shadow = plan.shadow
    if (shadow != null) {
        drawDropShadowFallback(scope, geom, offscreen, shadow, plan.blurRadiusX, opacity)
    } else {
        drawBlurFallback(scope, geom, offscreen, plan.blurRadiusX, plan.blurRadiusY, opacity)
    }
}

/** Apply Gaussian-approximation blur and composite the result. */
private fun drawBlurFallback(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    offscreen: ImageBitmap,
    radiusX: Float,
    radiusY: Float,
    opacity: Float,
) {
    val androidBitmap = offscreen.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, MUTABLE_COPY)
    val w = androidBitmap.width
    val h = androidBitmap.height
    val pixels = IntArray(w * h)
    androidBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

    val rx = geom.deviceX(radiusX).roundToInt().coerceAtLeast(0)
    val ry = geom.deviceY(radiusY).roundToInt().coerceAtLeast(0)
    stackBlurArgb(pixels, w, h, rx.coerceAtLeast(ry))

    androidBitmap.setPixels(pixels, 0, w, 0, 0, w, h)

    val result = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    val resultCanvas = Canvas(result)
    resultCanvas.nativeCanvas.drawBitmap(androidBitmap, 0f, 0f, null)

    compositeAt(scope, geom, result, opacity)
}

/**
 * Draw a [BlurMaskFilter]-based drop shadow behind the source, then the source on top.
 * The user-unit blur radius and shadow offset are converted to device pixels.
 */
private fun drawDropShadowFallback(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    source: ImageBitmap,
    shadow: ShadowGeometry,
    blurRadius: Float,
    opacity: Float,
) {
    val w = source.width
    val h = source.height
    val deviceBlurRadius = geom.deviceIsotropic(blurRadius)
    val deviceDx = geom.deviceX(shadow.dx)
    val deviceDy = geom.deviceY(shadow.dy)

    // Build the shadow bitmap by tinting the source silhouette and blurring it.
    val shadowBitmap = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    val shadowCanvas = Canvas(shadowBitmap)

    val shadowPaint =
        android.graphics.Paint().apply {
            isAntiAlias = true
            maskFilter = BlurMaskFilter(deviceBlurRadius.coerceAtLeast(MIN_BLUR_RADIUS), BlurMaskFilter.Blur.NORMAL)
            colorFilter =
                android.graphics.PorterDuffColorFilter(
                    shadow.color.toArgb(),
                    android.graphics.PorterDuff.Mode.SRC_IN,
                )
        }

    val srcAndroid = source.asAndroidBitmap()
    shadowCanvas.nativeCanvas.drawBitmap(srcAndroid, deviceDx, deviceDy, shadowPaint)

    // Composite: shadow first, then the unfiltered source on top, all at [opacity].
    val composite = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
    val compositeCanvas = Canvas(composite)
    compositeCanvas.nativeCanvas.drawBitmap(shadowBitmap.asAndroidBitmap(), 0f, 0f, null)
    compositeCanvas.nativeCanvas.drawBitmap(srcAndroid, 0f, 0f, null)

    compositeAt(scope, geom, composite, opacity)
}

/**
 * Draw [bitmap] (device-resolution pixels) at the layer's layout position at
 * [opacity] into [scope], scaling it back by the inverse device scale.
 */
private fun compositeAt(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    bitmap: ImageBitmap,
    opacity: Float,
) {
    val nativeCanvas = scope.drawContext.canvas.nativeCanvas
    nativeCanvas.save()
    nativeCanvas.translate(geom.compositeDx, geom.compositeDy)
    nativeCanvas.scale(1f / geom.scaleX, 1f / geom.scaleY)
    nativeCanvas.drawBitmap(
        bitmap.asAndroidBitmap(),
        0f,
        0f,
        android.graphics.Paint().apply { alpha = (opacity.coerceIn(0f, 1f) * CHANNEL_MAX + 0.5f).toInt() },
    )
    nativeCanvas.restore()
}
