package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.AndroidEffectPlan
import com.parsleyj.vektor.render.internal.domain.CHANNEL_MAX
import com.parsleyj.vektor.render.internal.domain.EffectLayerGeometry
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.ShadowGeometry
import com.parsleyj.vektor.render.internal.domain.blurReach
import com.parsleyj.vektor.render.internal.domain.blurX
import com.parsleyj.vektor.render.internal.domain.blurY
import com.parsleyj.vektor.render.internal.domain.canRunAndroidShader
import com.parsleyj.vektor.render.internal.domain.deviceX
import com.parsleyj.vektor.render.internal.domain.deviceY
import com.parsleyj.vektor.render.internal.domain.finalNodeReadsSourceAlpha
import com.parsleyj.vektor.render.internal.domain.finalNodeRendersUnfiltered
import com.parsleyj.vektor.render.internal.domain.gaussianBlur
import com.parsleyj.vektor.render.internal.domain.isDisabledPassThrough
import com.parsleyj.vektor.render.internal.domain.planAndroidEffect
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import com.parsleyj.vektor.render.internal.domain.withoutShaderSteps
import java.nio.IntBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import androidx.compose.ui.graphics.Color as ComposeColor

/** Name given to the offscreen [android.graphics.RenderNode] of an effect layer. */
private const val EFFECT_NODE_NAME: String = "vektor-effect"

/** The platform draws a blur of radius r with a sigma of [SIGMA_PER_RADIUS] · r + [SIGMA_AT_ZERO_RADIUS]. */
private const val SIGMA_PER_RADIUS: Float = 0.57735f

private const val SIGMA_AT_ZERO_RADIUS: Float = 0.5f

/** Smallest radius for a blur; the platform draws a radius of zero as no blur. */
private const val MIN_BLUR_RADIUS: Float = 0.001f

/** Numbers in one row of a colour matrix: the four channels, then the one that is added. */
private const val MATRIX_ROW: Int = 5

/**
 * {@inheritDoc}
 *
 * Two tiers based on canvas hardware-acceleration and API level:
 * - Hardware-accelerated canvas, API ≥ 31: renders via a native
 *   `android.graphics.RenderEffect` attached to a `RenderNode`.
 * - Software canvas or API < 31: renders to an offscreen bitmap, applies a
 *   CPU blur ([gaussianBlur]), and composites back at [opacity].
 *
 * **Graph degradation (documented):** Android applies only the
 * graph's FINAL node — `in`/`result` chains collapse to their last primitive.
 * The Skiko backends are the resvg-graded reference; Android parity for full
 * chains is future work. The SVG §15.13 in-error rule still applies to the
 * whole graph: a disabled `feConvolveMatrix` ANYWHERE suppresses the element.
 *
 * **Opacity ordering:** [opacity] multiplies the FILTERED result
 * (`RenderNode.alpha` / the composite paint), never the filter input. Every
 * path that draws the children unfiltered goes through [drawUnfiltered], which
 * puts them in a group-alpha layer like the skiko reference.
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    pass: EffectPassContext,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
) {
    val bounds = pass.bounds
    val effect = pass.effect
    val planned = effect.withoutShaderSteps()
    val shader =
        effect.nodes
            .lastOrNull()
            ?.op
            ?.shaderStepOrNull()
    if (shader != null) {
        val registered = pass.effects.entries[shader.effect]
        if (registered == null) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "unknown shader effect '${shader.effect}'",
                    source = null,
                ),
            )
        } else if (pass.inputs.masked && !scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader effect is masked and cannot run on Android; it draws without the effect",
                    source = null,
                ),
            )
        } else if (!canRunAndroidShader(
                apiLevel = Build.VERSION.SDK_INT,
                hardwareAccelerated = scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated,
            )
        ) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader effects require API 33 and a hardware canvas",
                    source = null,
                ),
            )
        } else {
            val drawn =
                renderAndroidShader(scope = scope, effect = registered, opacity = opacity, pass = pass) {
                    when (triageEffect(effect = planned)) {
                        EffectTriage.Unfiltered -> drawChildren()

                        EffectTriage.Suppressed -> Unit

                        EffectTriage.Filtered ->
                            renderCropped(
                                scope = this,
                                bounds = bounds,
                                effect = planned,
                                opacity = 1f,
                                drawChildren = drawChildren,
                            )
                    }
                }
            if (drawn) {
                return
            }
        }
    }
    when (triageEffect(effect = planned)) {
        EffectTriage.Unfiltered -> {
            drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
        }

        // SVG §15.13: the whole filtered element is fully transparent — nothing is drawn.
        EffectTriage.Suppressed -> {
            Unit
        }

        EffectTriage.Filtered -> {
            renderCropped(
                scope = scope,
                bounds = bounds,
                effect = planned,
                opacity = opacity,
                drawChildren = drawChildren,
            )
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
    canvas.saveLayer(bounds = bounds.toComposeRect(), paint = Paint().apply { alpha = opacity })
    try {
        scope.drawChildren()
    } finally {
        canvas.restore()
    }
}

/**
 * Applies the final primitive of [effect] to its input inside its own subregion, where it has one. A primitive
 * that changes nothing here has no subregion to keep to: the element stays whole.
 */
private fun renderCropped(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    val last = effect.nodes.last()
    val drawInput: DrawScope.() -> Unit =
        if (finalNodeReadsSourceAlpha(effect = effect)) {
            {
                drawFiltered(
                    scope = this,
                    bounds = bounds,
                    filter = ColorFilter.tint(color = ComposeColor.Black, blendMode = BlendMode.SrcIn),
                    drawChildren = drawChildren,
                )
            }
        } else {
            drawChildren
        }
    val crop = last.subregion
    if (crop == null || isDisabledPassThrough(op = last.op) || finalNodeRendersUnfiltered(op = last.op)) {
        renderFinalNode(scope = scope, bounds = bounds, lastOp = last.op, opacity = opacity, drawChildren = drawInput)
    } else if (crop.width > 0f && crop.height > 0f) {
        scope.clipRect(left = crop.x, top = crop.y, right = crop.x + crop.width, bottom = crop.y + crop.height) {
            renderFinalNode(
                scope = this,
                bounds = bounds,
                lastOp = last.op,
                opacity = opacity,
                drawChildren = drawInput,
            )
        }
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
    if (isDisabledPassThrough(op = lastOp)) {
        drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
        return
    }
    val hardwareAccelerated = scope.drawContext.canvas.nativeCanvas.isHardwareAccelerated
    val plan =
        planAndroidEffect(
            effect = lastOp,
            bounds = bounds,
            hardwareAccelerated = hardwareAccelerated,
            apiLevel = Build.VERSION.SDK_INT,
        )
    when (plan) {
        is AndroidEffectPlan.RenderNode -> {
            renderViaRenderNode(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        is AndroidEffectPlan.OffscreenFallback -> {
            renderViaOffscreenFallback(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        is AndroidEffectPlan.Flood -> {
            renderViaFlood(scope = scope, bounds = bounds, plan = plan, opacity = opacity, drawChildren = drawChildren)
        }

        is AndroidEffectPlan.ColorMatrix -> {
            renderViaColorMatrix(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        is AndroidEffectPlan.ComponentTransfer -> {
            renderViaComponentTransfer(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        is AndroidEffectPlan.Offset -> {
            renderViaOffset(scope = scope, bounds = bounds, plan = plan, opacity = opacity, drawChildren = drawChildren)
        }

        is AndroidEffectPlan.Morphology -> {
            renderViaMorphology(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        is AndroidEffectPlan.ConvolveMatrix -> {
            renderViaConvolveMatrix(
                scope = scope,
                bounds = bounds,
                plan = plan,
                opacity = opacity,
                drawChildren = drawChildren,
            )
        }

        AndroidEffectPlan.Unsupported -> {
            // Two/N-input graph ops: documented
            // degraded output on Android — render the children unfiltered.
            drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
        }
    }
}

/**
 * Solid-colour generator path (`feFlood`).
 *
 * `feFlood` is a GENERATOR: it ignores its input and fills its own subregion, or the
 * filter region where it has none, with a constant colour. This path draws a filled
 * rect over [bounds], which [renderCropped] has clipped to that subregion, and does NOT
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
    val argb = Color.Resolved(r = c.r, g = c.g, b = c.b, a = c.a * opacity).toArgb()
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
 *   skip convolution entirely, matching the skiko in-error path (SVG §15.13).
 */
private fun renderViaConvolveMatrix(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.ConvolveMatrix,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // Not implemented yet: no convolution applied yet — render unfiltered. See TODO above.
    drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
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
    drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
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
    drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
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
 * Not implemented yet: renders [drawChildren] UNFILTERED (pass-through). The gap is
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
    drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
}

/**
 * Per-pixel colour-matrix path: a layer whose paint applies the matrix when the layer is drawn. It works on
 * hardware and software canvases of every API level. The matrix sees the children at full opacity, and
 * [opacity] applies to its result.
 */
private fun renderViaColorMatrix(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.ColorMatrix,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    // The last number of each row is added to a channel, which goes to 255 here and to 1 in the plan.
    val matrix = plan.matrix.toFloatArray()
    for (i in MATRIX_ROW - 1 until matrix.size step MATRIX_ROW) {
        matrix[i] *= CHANNEL_MAX
    }
    drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity) {
        drawFiltered(
            scope = this,
            bounds = bounds,
            filter = ColorFilter.colorMatrix(colorMatrix = ColorMatrix(values = matrix)),
            drawChildren = drawChildren,
        )
    }
}

/** Draws [drawChildren] into a layer that [filter] recolours when it is done. */
private fun drawFiltered(
    scope: DrawScope,
    bounds: Rect,
    filter: ColorFilter,
    drawChildren: DrawScope.() -> Unit,
) {
    val canvas = scope.drawContext.canvas
    canvas.saveLayer(bounds = bounds.toComposeRect(), paint = Paint().apply { colorFilter = filter })
    try {
        scope.drawChildren()
    } finally {
        canvas.restore()
    }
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
        drawUnfiltered(scope = scope, bounds = bounds, opacity = opacity, drawChildren = drawChildren)
        return
    }

    val geom =
        deviceEffectLayerGeometry(
            scope = scope,
            bounds = bounds,
            sigmaX = plan.blurRadiusX,
            sigmaY = plan.blurRadiusY,
            shadow = plan.shadow,
        )

    // The RenderNode covers only the effect bounds at device resolution: origin
    // is (0,0), extent is (bitmapWidth × bitmapHeight). The composite offset is
    // applied ONCE when drawing the node back (see drawEffectLayer).
    val node = android.graphics.RenderNode(EFFECT_NODE_NAME)
    node.setPosition(0, 0, geom.bitmapWidth, geom.bitmapHeight)
    node.alpha = opacity

    val recordingCanvas = node.beginRecording()
    try {
        drawEffectLayerContent(
            scope = scope,
            geom = geom,
            target = Canvas(c = recordingCanvas),
            drawContent = drawChildren,
        )
    } finally {
        node.endRecording()
    }

    node.setRenderEffect(androidRenderEffectFor(plan = plan, geom = geom))

    drawEffectLayer(scope = scope, geom = geom) { canvas -> canvas.drawRenderNode(node) }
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
            blurRadiusFor(sigma = geom.blurX(sigma = plan.blurRadiusX)),
            blurRadiusFor(sigma = geom.blurY(sigma = plan.blurRadiusY)),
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
    val tintedBlur =
        if (plan.blurRadiusX <= 0f && plan.blurRadiusY <= 0f) {
            android.graphics.RenderEffect.createColorFilterEffect(colorFilter)
        } else {
            android.graphics.RenderEffect.createColorFilterEffect(colorFilter, blurEffect)
        }
    val offsetShadow =
        android.graphics.RenderEffect.createOffsetEffect(
            geom.deviceX(userLength = shadow.dx),
            geom.deviceY(userLength = shadow.dy),
            tintedBlur,
        )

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
 * - for a plain blur: blurs it in place with [gaussianBlur];
 * - for a drop shadow: blurs a copy of it the same way, and composites that in the
 *   flood colour behind the unfiltered source.
 *
 * The composite is drawn back into [scope] at [opacity].
 */
private fun renderViaOffscreenFallback(
    scope: DrawScope,
    bounds: Rect,
    plan: AndroidEffectPlan.OffscreenFallback,
    opacity: Float,
    drawChildren: DrawScope.() -> Unit,
) {
    val geom =
        deviceEffectLayerGeometry(
            scope = scope,
            bounds = bounds,
            sigmaX = plan.blurRadiusX,
            sigmaY = plan.blurRadiusY,
            shadow = plan.shadow,
        )
    val w = geom.bitmapWidth
    val h = geom.bitmapHeight

    // Render the children into an offscreen bitmap at device resolution. The
    // record offset and scale place a child at container-local (bounds.x + cx,
    // bounds.y + cy) at bitmap-local (cx * scaleX, cy * scaleY).
    val offscreen = ImageBitmap(width = w, height = h, config = ImageBitmapConfig.Argb8888)
    drawEffectLayerContent(scope = scope, geom = geom, target = Canvas(image = offscreen), drawContent = drawChildren)

    val shadow = plan.shadow
    if (shadow != null) {
        drawDropShadowFallback(
            scope = scope,
            geom = geom,
            source = offscreen,
            plan = plan,
            shadow = shadow,
            opacity = opacity,
        )
    } else {
        blur(
            bitmap = offscreen.asAndroidBitmap(),
            sigmaX = geom.blurX(sigma = plan.blurRadiusX),
            sigmaY = geom.blurY(sigma = plan.blurRadiusY),
        )
        compositeAt(scope = scope, geom = geom, bitmap = offscreen, opacity = opacity)
    }
}

/** The radius for `createBlurEffect` that the platform turns back into [sigma]. */
private fun blurRadiusFor(sigma: Float): Float =
    ((sigma - SIGMA_AT_ZERO_RADIUS) / SIGMA_PER_RADIUS).coerceAtLeast(minimumValue = MIN_BLUR_RADIUS)

/** Blurs [bitmap] in place. The blur sees premultiplied pixels, so transparent ones don't darken the edge. */
private fun blur(
    bitmap: Bitmap,
    sigmaX: Float,
    sigmaY: Float,
) {
    val pixels = IntArray(size = bitmap.width * bitmap.height)
    bitmap.copyPixelsToBuffer(IntBuffer.wrap(pixels))
    gaussianBlur(pixels = pixels, width = bitmap.width, height = bitmap.height, sigmaX = sigmaX, sigmaY = sigmaY)
    bitmap.copyPixelsFromBuffer(IntBuffer.wrap(pixels))
}

/**
 * Draws the blurred silhouette of [source] in the flood colour, moved by the shadow's offset, and [source] on top.
 *
 * The blur comes first: what the move takes out of the layer still counts for the soft edge of what stays. The
 * bitmap of the blur is larger than the layer on the side from which the move brings pixels in.
 */
private fun drawDropShadowFallback(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    source: ImageBitmap,
    plan: AndroidEffectPlan.OffscreenFallback,
    shadow: ShadowGeometry,
    opacity: Float,
) {
    val sigmaX = geom.blurX(sigma = plan.blurRadiusX)
    val sigmaY = geom.blurY(sigma = plan.blurRadiusY)
    val dx = geom.deviceX(userLength = shadow.dx)
    val dy = geom.deviceY(userLength = shadow.dy)
    val extraX = min(a = ceil(x = abs(x = dx)).toInt(), b = blurReach(sigma = sigmaX))
    val extraY = min(a = ceil(x = abs(x = dy)).toInt(), b = blurReach(sigma = sigmaY))
    val origin =
        Offset(
            x = ceil(x = dx).coerceIn(minimumValue = 0f, maximumValue = extraX.toFloat()),
            y = ceil(x = dy).coerceIn(minimumValue = 0f, maximumValue = extraY.toFloat()),
        )
    val blurred =
        ImageBitmap(width = source.width + extraX, height = source.height + extraY, config = ImageBitmapConfig.Argb8888)
    Canvas(image = blurred).drawImage(image = source, topLeftOffset = origin, paint = Paint())
    blur(bitmap = blurred.asAndroidBitmap(), sigmaX = sigmaX, sigmaY = sigmaY)
    val behind =
        Paint().apply {
            colorFilter =
                ColorFilter.tint(color = ComposeColor(color = shadow.color.toArgb()), blendMode = BlendMode.SrcIn)
            blendMode = BlendMode.DstOver
        }
    Canvas(image = source).drawImage(image = blurred, topLeftOffset = Offset(x = dx, y = dy) - origin, paint = behind)
    compositeAt(scope = scope, geom = geom, bitmap = source, opacity = opacity)
}

/** Draw [bitmap] (device-resolution pixels) at the layer's layout position at [opacity] into [scope]. */
private fun compositeAt(
    scope: DrawScope,
    geom: EffectLayerGeometry,
    bitmap: ImageBitmap,
    opacity: Float,
) {
    val paint =
        android.graphics.Paint().apply {
            alpha = (opacity.coerceIn(minimumValue = 0f, maximumValue = 1f) * CHANNEL_MAX + 0.5f).toInt()
            isFilterBitmap = isFilterBitmap || geom.isReduced
        }
    drawEffectLayer(scope = scope, geom = geom) { canvas -> canvas.drawBitmap(bitmap.asAndroidBitmap(), 0f, 0f, paint) }
}
