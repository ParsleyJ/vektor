package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.BlendMode
import androidx.compose.ui.graphics.Paint as ComposePaint

internal class MaskRenderer(
    private val drawNode: (DrawScope, Renderable, CanvasDrawSession, Float) -> Unit,
) {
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
    internal fun DrawScope.withMask(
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
        withCompositingLayer(
            opacity = opacity,
            bounds = region ?: UNBOUNDED,
            blendMode = container.blendMode,
            isolated = false,
        ) {
            val parentMatrix = drawContext.canvas.deviceMatrix()
            renderWithMask(
                scope = this,
                region = region,
                maskType = mask.maskType,
                drawMaskContent = {
                    drawMaskNodes(
                        scope = this,
                        mask = mask,
                        session = session,
                        parentMatrix = parentMatrix,
                        ambientScale = ambientScale,
                    )
                },
                drawMaskedContent =
                    if (!effectLayersChangeCoordinates() && session.samplingAdjustment == null) {
                        drawMasked
                    } else {
                        {
                            val previousMasked = session.masked
                            session.masked = previousMasked || region != null
                            try {
                                if (session.samplingAdjustment == null) {
                                    drawMasked()
                                } else {
                                    withLayerSampling(
                                        session = session,
                                        parentMatrix = parentMatrix,
                                        block = drawMasked,
                                    )
                                }
                            } finally {
                                session.masked = previousMasked
                            }
                        }
                    },
            )
        }
    }

    private fun drawMaskNodes(
        scope: DrawScope,
        mask: MaskSpec,
        session: CanvasDrawSession,
        parentMatrix: Affine,
        ambientScale: Float,
    ) {
        session.withShadersSuppressedAndNoCutoff {
            scope.withLayerSampling(session = session, parentMatrix = parentMatrix) {
                for (maskChild in mask.content) {
                    drawNode(this, maskChild, session, ambientScale)
                }
            }
        }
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
internal inline fun DrawScope.withGroupAlpha(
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
                bounds = bounds.toComposeRect(),
                paint = ComposePaint().apply { alpha = opacity },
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
internal inline fun DrawScope.withCompositingLayer(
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
                bounds = bounds.toComposeRect(),
                paint =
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

/** Keep the tile-axis adjustment aligned when an effect records into another canvas. */
internal inline fun DrawScope.withLayerSampling(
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
    val linear = Affine(a = matrix.a, b = matrix.b, c = matrix.c, d = matrix.d, e = 0f, f = 0f)
    val inverse =
        try {
            linear.inverse()
        } catch (_: ArithmeticException) {
            null
        }
    if (inverse != null) {
        val parent =
            Affine(a = parentMatrix.a, b = parentMatrix.b, c = parentMatrix.c, d = parentMatrix.d, e = 0f, f = 0f)
        session.samplingAdjustment = previous * parent * inverse
    }
    try {
        block()
    } finally {
        session.samplingAdjustment = previous
    }
}
