package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.min

/**
 * The platform-neutral decision of which Android layering strategy to use and
 * the resolved effect geometry (blur radii / shadow offset) that strategy will
 * apply. Pure: no Android runtime types in or out.
 *
 * Closed sum (`sealed class`, no `else` at dispatch sites) over the two
 * strategies the Android seam supports.
 *
 * **Gotcha:** blur radii are the SVG `stdDeviation` σ values passed straight
 * through. The platform actual turns them into the radius that its API wants.
 */
internal sealed class AndroidEffectPlan {
    /**
     * Use a native `android.graphics.RenderEffect` on a `RenderNode`. Chosen
     * when the canvas is hardware-accelerated AND API ≥ 31
     * (`Build.VERSION_CODES.S`).
     *
     * @property blurRadiusX Gaussian σ on the X axis (= SVG `stdDeviation`).
     * @property blurRadiusY Gaussian σ on the Y axis.
     * @property shadow Non-null for a drop shadow (offset + flood colour); null
     *   for a plain blur.
     */
    internal data class RenderNode(
        val blurRadiusX: Float,
        val blurRadiusY: Float,
        val shadow: ShadowGeometry?,
    ) : AndroidEffectPlan()

    /**
     * Software / pre-API-31 path: render the children to an offscreen
     * `Bitmap`, blur it (or a copy of it, for a drop shadow) with
     * [gaussianBlur], and composite back. Chosen when the canvas is NOT
     * hardware-accelerated OR API < 31.
     *
     * Carries the same resolved geometry as [RenderNode] so the fallback
     * blur uses identical radii.
     */
    internal data class OffscreenFallback(
        val blurRadiusX: Float,
        val blurRadiusY: Float,
        val shadow: ShadowGeometry?,
    ) : AndroidEffectPlan()

    /**
     * Fill the subregion of an `feFlood` primitive, or the filter region where
     * it has none, with its solid colour — the first GENERATOR effect.
     *
     * Carries no blur radii and no source-dependent geometry: a generator
     * ignores its input and paints a constant-colour rectangle over the bounds.
     * The platform actual fills the clipped bounds rect with [color] and does NOT draw
     * the source (see [Flood]'s render path, which is a trivial filled rect — no
     * `RenderEffect` is needed on Android).
     *
     * [color] is the flood colour with `flood-opacity` already pre-multiplied into
     * alpha (mirrors [ShadowGeometry.color]); the actual must NOT apply additional
     * opacity beyond the element's group-compositing `opacity`.
     *
     * @property color Flood colour with `flood-opacity` pre-multiplied into alpha.
     */
    internal data class Flood(
        val color: Color.Resolved,
    ) : AndroidEffectPlan()

    /**
     * Apply the expanded 5×4 RGBA colour matrix of an `feColorMatrix`
     * primitive as a per-pixel colour transform.
     *
     * A per-pixel op with no geometric spread, so it carries no blur radii —
     * unlike [RenderNode]/[OffscreenFallback]. The platform actual puts
     * [matrix] into the paint of a layer.
     *
     * @property matrix The 20 expanded RGBA coefficients, row-major.
     */
    internal data class ColorMatrix(
        val matrix: ImmutableList<Float>,
    ) : AndroidEffectPlan()

    /**
     * Apply the four expanded 256-entry per-channel LUTs of an
     * `feComponentTransfer` primitive as a per-pixel,
     * per-channel colour transform.
     *
     * A per-pixel op with no geometric spread, so it carries no blur radii —
     * like [ColorMatrix]. Each table has 256 entries, each `0..255`.
     *
     * @property tableR Red-channel LUT (256 entries, each `0..255`).
     * @property tableG Green-channel LUT.
     * @property tableB Blue-channel LUT.
     * @property tableA Alpha-channel LUT.
     */
    internal data class ComponentTransfer(
        val tableR: ImmutableList<Int>,
        val tableG: ImmutableList<Int>,
        val tableB: ImmutableList<Int>,
        val tableA: ImmutableList<Int>,
    ) : AndroidEffectPlan()

    /**
     * Apply the pure translation of an `feOffset` primitive,
     * shifting the source by ([dx], [dy]) user units.
     *
     * Carries no blur radii — a translation, not a blur. The platform actual
     * maps it to an `android.graphics.RenderEffect.createOffsetEffect`
     * (API ≥ 31).
     *
     * @property dx X offset in user units.
     * @property dy Y offset in user units.
     */
    internal data class Offset(
        val dx: Float,
        val dy: Float,
    ) : AndroidEffectPlan()

    /**
     * Apply the geometric erode/dilate of an `feMorphology` primitive,
     * thinning or fattening the source by a kernel of
     * half-extent ([rx], [ry]) user units, selected by [operator].
     *
     * Carries no blur radii — a morphology, not a blur. Android exposes no
     * public morphology `RenderEffect`, so the platform actual must implement
     * it on the CPU over an offscreen bitmap (see [Morphology]'s render stub).
     *
     * @property operator Erode vs. dilate.
     * @property rx Kernel half-extent on the X axis, in user units; at most the layer's width.
     * @property ry Kernel half-extent on the Y axis, in user units; at most the layer's height.
     */
    internal data class Morphology(
        val operator: MorphologyOperator,
        val rx: Float,
        val ry: Float,
    ) : AndroidEffectPlan()

    /**
     * Apply the spatial convolution of an `feConvolveMatrix` primitive:
     * an [orderX] × [orderY] [kernel] weighted-sum over each
     * pixel's neighbourhood, scaled by `1 / divisor` plus [bias].
     *
     * Carries no blur radii — a convolution, not a blur. Android exposes no
     * public convolution `RenderEffect`, so the platform actual must implement
     * it on the CPU over an offscreen bitmap (see [ConvolveMatrix]'s render
     * stub), mirroring [Morphology].
     *
     * @property orderX Kernel width in cells.
     * @property orderY Kernel height in cells.
     * @property kernel The `orderX × orderY` kernel coefficients, row-major.
     * @property divisor Kernel normalisation divisor.
     * @property bias Additive bias applied after normalisation.
     * @property targetX Kernel anchor X, in cells.
     * @property targetY Kernel anchor Y, in cells.
     * @property edgeMode Edge handling for out-of-bounds samples.
     * @property preserveAlpha Whether the alpha channel is left unconvolved.
     * @property disabled `true` when the primitive is in-error (SVG §15.18):
     *   the platform actual must render the element as fully transparent
     *   (RGBA 0,0,0,0), NOT as a pass-through of the source.
     */
    internal data class ConvolveMatrix(
        val orderX: Int,
        val orderY: Int,
        val kernel: ImmutableList<Float>,
        val divisor: Float,
        val bias: Float,
        val targetX: Int,
        val targetY: Int,
        val edgeMode: ConvolveEdgeMode,
        val preserveAlpha: Boolean,
        val disabled: Boolean,
    ) : AndroidEffectPlan()

    /**
     * A graph op Android does not implement yet (the two/N-input primitives
     * of `feBlend`, `feComposite`, `feMerge`, `feDisplacementMap`): the actual renders the children
     * UNFILTERED (documented degraded output; the Skiko backends are the
     * resvg-graded reference — mirrors the Morphology/ConvolveMatrix stubs).
     */
    internal data object Unsupported : AndroidEffectPlan()
}

/**
 * The offset + flood colour of a drop shadow, carried by an
 * [AndroidEffectPlan] so the platform actual has the shadow geometry without
 * re-inspecting the source [RenderEffectSpec]. Absent (null) for a plain blur.
 *
 * [color] is the flood colour with `flood-opacity` already pre-multiplied into
 * alpha (mirrors [RenderEffectSpec.DropShadow.color]); the actual must NOT
 * apply additional opacity.
 */
internal data class ShadowGeometry(
    val dx: Float,
    val dy: Float,
    val color: Color.Resolved,
)

/**
 * Decide the Android layering strategy and resolve the effect geometry for
 * [effect] on a layer covering [bounds], given whether the target canvas is
 * [hardwareAccelerated] and its [apiLevel] (`Build.VERSION.SDK_INT`).
 *
 * Returns [AndroidEffectPlan.RenderNode] iff
 * `hardwareAccelerated && apiLevel >= 31`; otherwise
 * [AndroidEffectPlan.OffscreenFallback]. Either way the returned plan carries
 * the resolved blur radii and, for a drop shadow, the offset and flood colour
 * that the platform actual will apply.
 *
 * Pure: no Android runtime types in or out.
 */
internal fun planAndroidEffect(
    effect: RenderEffectSpec,
    bounds: Rect,
    hardwareAccelerated: Boolean,
    apiLevel: Int,
): AndroidEffectPlan {
    val blurRadiusX: Float
    val blurRadiusY: Float
    val shadow: ShadowGeometry?
    when (effect) {
        is RenderEffectSpec.Blur -> {
            blurRadiusX = effect.radius
            blurRadiusY = effect.radius
            shadow = null
        }

        is RenderEffectSpec.DropShadow -> {
            blurRadiusX = effect.radius
            blurRadiusY = effect.radius
            shadow = ShadowGeometry(dx = effect.dx, dy = effect.dy, color = effect.color)
        }

        is RenderEffectSpec.Flood -> {
            // Generator: no blur radii / fallback tier — the actual fills the bounds
            // rect with the flood colour (a trivial filled rect; no RenderEffect).
            return AndroidEffectPlan.Flood(color = effect.color)
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Per-pixel colour transform: no blur radii / fallback tier — the
            // actual puts it into the paint of a layer.
            return AndroidEffectPlan.ColorMatrix(matrix = effect.matrix)
        }

        is RenderEffectSpec.ComponentTransfer -> {
            // Per-pixel, per-channel colour transform: no blur radii / fallback
            // tier — the actual applies the four LUTs directly.
            return AndroidEffectPlan.ComponentTransfer(
                tableR = effect.tableR,
                tableG = effect.tableG,
                tableB = effect.tableB,
                tableA = effect.tableA,
            )
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation: no blur radii / fallback tier — the actual
            // applies it via a RenderEffect.createOffsetEffect.
            return AndroidEffectPlan.Offset(dx = effect.dx, dy = effect.dy)
        }

        is RenderEffectSpec.Morphology -> {
            // Geometric erode/dilate: no blur radii / fallback tier — the actual
            // implements it on the CPU (Android has no morphology RenderEffect). A
            // kernel as wide as the layer already reaches every pixel of it, so a
            // larger radius from the file would only cost time.
            return AndroidEffectPlan.Morphology(
                operator = effect.operator,
                rx = min(effect.rx, bounds.width),
                ry = min(effect.ry, bounds.height),
            )
        }

        is RenderEffectSpec.ConvolveMatrix -> {
            // Spatial convolution: no blur radii / fallback tier — the actual
            // implements it on the CPU (Android has no convolution RenderEffect).
            return AndroidEffectPlan.ConvolveMatrix(
                orderX = effect.orderX,
                orderY = effect.orderY,
                kernel = effect.kernel,
                divisor = effect.divisor,
                bias = effect.bias,
                targetX = effect.targetX,
                targetY = effect.targetY,
                edgeMode = effect.edgeMode,
                preserveAlpha = effect.preserveAlpha,
                disabled = effect.disabled,
            )
        }

        // Two/N-input graph ops, lighting,
        // turbulence and feImage: not implemented on
        // Android — pass-through stub (documented degraded output).
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> {
            return AndroidEffectPlan.Unsupported
        }

        // `vk:effect` (ADR-0037): a pass-through of its input until the
        // effect registry lands, so the node draws WITHOUT the effect and no
        // degradation issue. Unreachable from the render seam — the final-node
        // guard draws a disabled pass-through unfiltered before planning —
        // but the `when` stays exhaustive.
        is RenderEffectSpec.Shader -> {
            return AndroidEffectPlan.Unsupported
        }
    }
    return if (hardwareAccelerated && apiLevel >= RENDER_EFFECT_MIN_API) {
        AndroidEffectPlan.RenderNode(
            blurRadiusX = blurRadiusX,
            blurRadiusY = blurRadiusY,
            shadow = shadow,
        )
    } else {
        AndroidEffectPlan.OffscreenFallback(
            blurRadiusX = blurRadiusX,
            blurRadiusY = blurRadiusY,
            shadow = shadow,
        )
    }
}
