package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.drawableCoordinate
import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.core.paint.internal.domain.resolveColor
import com.parsleyj.vektor.scene.projection.RenderEffectSpec

/** Upper bound of SVG's feSpecularLighting specularExponent. */
private const val MAX_SPECULAR_EXPONENT: Float = 128f

/**
 * Each octave adds half the amplitude of the one before, so further ones no
 * longer show in 8-bit channels. Skia draws only part of the noise at 128
 * octaves and refuses 256.
 */
private const val MAX_TURBULENCE_OCTAVES: Int = 20

/** How many numbers the kernel of a convolution may have in Skia. */
private const val MAX_KERNEL_SIZE: Int = 256

// Primitive lowering (split from FilterProjection.kt): one
// FilterPrimitive to one RenderEffectSpec, including the feImage raster /
// fragment split and the objectBoundingBox light-source scaling.

/**
 * Map a [FilterPrimitive] to a [RenderEffectSpec].
 * - [FilterPrimitive.GaussianBlur] → [RenderEffectSpec.Blur]: radius = stdDeviation (σ).
 * - [FilterPrimitive.DropShadow] → [RenderEffectSpec.DropShadow]: color is
 *   flood-color pre-multiplied by flood-opacity.
 * - [FilterPrimitive.Flood] → [RenderEffectSpec.Flood]: color is flood-color
 *   pre-multiplied by flood-opacity (mirrors DropShadow); a generator, so
 *   [spreadPadding] contributes no outset.
 * - [FilterPrimitive.ColorMatrix] → [RenderEffectSpec.ColorMatrix]: the
 *   source `type` is lowered to a single expanded 20-float matrix (see
 *   [colorMatrixFor]).
 * - [FilterPrimitive.ComponentTransfer] → [RenderEffectSpec.ComponentTransfer]:
 *   each channel's [TransferFunction] is lowered to a 256-entry 0..255 LUT
 *   (see [lutFor]).
 * - [FilterPrimitive.Offset] → [RenderEffectSpec.Offset]: dx/dy scaled and bounded;
 *   [spreadPadding] accounts for the geometric outset.
 * - [FilterPrimitive.Morphology] → [RenderEffectSpec.Morphology]: operator
 *   preserved and radii scaled and bounded; [spreadPadding] accounts for the
 *   dilate outset.
 * - [FilterPrimitive.ConvolveMatrix] → [RenderEffectSpec.ConvolveMatrix]: all
 *   kernel fields passed through unchanged; the model's `inError` flag and numbers
 *   that a reader would flag map to `disabled`; [spreadPadding] accounts for the
 *   kernel-extent outset. A kernel that Skia refuses for its size does nothing.
 */
internal fun primitiveToSpec(
    primitive: FilterPrimitive,
    ctx: UnitsContext,
    onIssue: IssueSink,
    scope: ProjectionScope,
): RenderEffectSpec {
    // primitiveUnits=objectBoundingBox: length-valued
    // primitive attributes scale by the subject bbox — X lengths by its
    // width, Y lengths by its height, non-axis lengths (blur σ,
    // displacement scale) by the spec diagonal √((w²+h²)/2) (SVG §7.10).
    val obb = ctx.primitiveUnits == FilterUnits.OBJECT_BOUNDING_BOX
    val fx =
        if (obb) {
            ctx.bbox.width
        } else {
            1f
        }
    val fy =
        if (obb) {
            ctx.bbox.height
        } else {
            1f
        }
    val origin =
        if (obb) {
            Point(x = ctx.bbox.x, y = ctx.bbox.y)
        } else {
            Point(x = 0f, y = 0f)
        }
    val fDiag =
        if (obb) {
            kotlin.math.sqrt(x = (ctx.bbox.width * ctx.bbox.width + ctx.bbox.height * ctx.bbox.height) / 2f)
        } else {
            1f
        }
    return when (primitive) {
        is FilterPrimitive.GaussianBlur -> {
            RenderEffectSpec.Blur(radius = (primitive.stdDeviation * fDiag).drawableCoordinate())
        }

        is FilterPrimitive.DropShadow -> {
            // Pre-multiply flood-color by flood-opacity into the alpha channel.
            val c = resolveColor(color = primitive.floodColor, currentColor = ctx.currentColor)
            val alpha = c.a * primitive.floodOpacity
            RenderEffectSpec.DropShadow(
                dx = (primitive.dx * fx).drawableCoordinate(),
                dy = (primitive.dy * fy).drawableCoordinate(),
                radius = (primitive.stdDeviation * fDiag).drawableCoordinate(),
                color = Color.Resolved(r = c.r, g = c.g, b = c.b, a = alpha),
            )
        }

        is FilterPrimitive.Flood -> {
            // Pre-multiply flood-color by flood-opacity into the alpha channel
            // (mirror DropShadow) so the render seam receives a single
            // pre-multiplied colour.
            val c = resolveColor(color = primitive.floodColor, currentColor = ctx.currentColor)
            RenderEffectSpec.Flood(
                color = Color.Resolved(r = c.r, g = c.g, b = c.b, a = c.a * primitive.floodOpacity),
            )
        }

        is FilterPrimitive.ColorMatrix -> {
            RenderEffectSpec.ColorMatrix(matrix = colorMatrixFor(type = primitive.type))
        }

        is FilterPrimitive.ComponentTransfer -> {
            RenderEffectSpec.ComponentTransfer(
                tableR = lutFor(fn = primitive.r),
                tableG = lutFor(fn = primitive.g),
                tableB = lutFor(fn = primitive.b),
                tableA = lutFor(fn = primitive.a),
            )
        }

        is FilterPrimitive.Offset -> {
            RenderEffectSpec.Offset(
                dx = (primitive.dx * fx).drawableCoordinate(),
                dy = (primitive.dy * fy).drawableCoordinate(),
            )
        }

        is FilterPrimitive.Morphology -> {
            RenderEffectSpec.Morphology(
                operator = primitive.operator,
                rx = (primitive.radiusX * fx).drawableCoordinate(),
                ry = (primitive.radiusY * fy).drawableCoordinate(),
            )
        }

        is FilterPrimitive.ConvolveMatrix -> {
            convolutionSpec(primitive = primitive, onIssue = onIssue)
        }

        is FilterPrimitive.Blend -> {
            RenderEffectSpec.Blend(mode = primitive.mode)
        }

        is FilterPrimitive.Composite -> {
            RenderEffectSpec.Composite(
                operator = primitive.operator,
                k1 = primitive.k1,
                k2 = primitive.k2,
                k3 = primitive.k3,
                k4 = primitive.k4,
            )
        }

        is FilterPrimitive.Merge -> {
            RenderEffectSpec.Merge
        }

        is FilterPrimitive.DisplacementMap -> {
            RenderEffectSpec.DisplacementMap(
                scale = (primitive.scale * fDiag).drawableCoordinate(),
                xChannelSelector = primitive.xChannelSelector,
                yChannelSelector = primitive.yChannelSelector,
            )
        }

        is FilterPrimitive.Tile -> {
            RenderEffectSpec.Tile
        }

        is FilterPrimitive.DiffuseLighting -> {
            val light = primitive.light
            if (light == null) {
                onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "feDiffuseLighting has no light-source child; primitive disabled",
                            source = null,
                        ),
                )
                DISABLED_GENERATOR
            } else if (primitive.diffuseConstant < 0f) {
                // Negative kd is an error (SVG 15.14): the primitive renders
                // nothing (Skia rejects it with a native crash).
                DISABLED_GENERATOR
            } else {
                RenderEffectSpec.DiffuseLighting(
                    surfaceScale = primitive.surfaceScale,
                    diffuseConstant = primitive.diffuseConstant,
                    lightingColor = resolveColor(color = primitive.lightingColor, currentColor = ctx.currentColor),
                    light = scaleLight(light = light, origin = origin, fx = fx, fy = fy, fDiag = fDiag),
                )
            }
        }

        is FilterPrimitive.SpecularLighting -> {
            val light = primitive.light
            if (light == null) {
                onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "feSpecularLighting has no light-source child; primitive disabled",
                            source = null,
                        ),
                )
                DISABLED_GENERATOR
            } else if (primitive.specularConstant < 0f || primitive.specularExponent < 1f) {
                // ks < 0 and exponent outside [1, 128] are errors (SVG 15.22):
                // render nothing. Values ABOVE 128 clamp instead (resvg parity).
                DISABLED_GENERATOR
            } else {
                RenderEffectSpec.SpecularLighting(
                    surfaceScale = primitive.surfaceScale,
                    specularConstant = primitive.specularConstant,
                    specularExponent = primitive.specularExponent.coerceAtMost(maximumValue = MAX_SPECULAR_EXPONENT),
                    lightingColor = resolveColor(color = primitive.lightingColor, currentColor = ctx.currentColor),
                    light = scaleLight(light = light, origin = origin, fx = fx, fy = fy, fDiag = fDiag),
                )
            }
        }

        is FilterPrimitive.Turbulence -> {
            RenderEffectSpec.Turbulence(
                baseFrequencyX = primitive.baseFrequencyX,
                baseFrequencyY = primitive.baseFrequencyY,
                // Skia rejects negative octave counts with a native crash;
                // 0 renders the same empty noise as resvg.
                numOctaves = primitive.numOctaves.coerceIn(minimumValue = 0, maximumValue = MAX_TURBULENCE_OCTAVES),
                seed = primitive.seed,
                stitchTiles = primitive.stitchTiles,
                fractalNoise = primitive.fractalNoise,
            )
        }

        is FilterPrimitive.Image -> {
            imageToSpec(primitive = primitive, ctx = ctx, onIssue = onIssue, scope = scope)
        }
    }
}

private fun convolutionSpec(
    primitive: FilterPrimitive.ConvolveMatrix,
    onIssue: IssueSink,
): RenderEffectSpec {
    val isError =
        primitive.inError ||
            primitive.kernel.size != primitive.orderX * primitive.orderY ||
            primitive.divisor == 0f ||
            primitive.targetX !in 0 until primitive.orderX ||
            primitive.targetY !in 0 until primitive.orderY
    if (!isError && primitive.kernel.size > MAX_KERNEL_SIZE) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "feConvolveMatrix has more than $MAX_KERNEL_SIZE numbers in its kernel; it changes nothing",
                    source = null,
                ),
        )
        return UNCHANGED
    }
    return RenderEffectSpec.ConvolveMatrix(
        orderX = primitive.orderX,
        orderY = primitive.orderY,
        kernel = primitive.kernel,
        divisor = primitive.divisor,
        bias = primitive.bias,
        targetX = primitive.targetX,
        targetY = primitive.targetY,
        edgeMode = primitive.edgeMode,
        preserveAlpha = primitive.preserveAlpha,
        disabled = isError,
    )
}

/** Every renderer passes the input of such a blur on. */
private val UNCHANGED = RenderEffectSpec.Blur(radius = 0f)

/**
 * A primitive that must render NOTHING (missing light source, unresolvable
 * feImage href): a fully transparent flood, which composes as empty output
 * anywhere in the graph — matching resvg's disabled-primitive behaviour.
 */
private val DISABLED_GENERATOR = RenderEffectSpec.Flood(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0f))

/**
 * Resolve one `feImage` to its spec: a fragment reference
 * (`#id`) lowers the referenced element through [projectFragment] (recursion-
 * guarded there — a cycle or unknown id returns `null`); any other
 * href expects the asset pass to have populated [FilterPrimitive.Image.image].
 * Unresolvable either way -> warn + [DISABLED_GENERATOR].
 */
private fun imageToSpec(
    primitive: FilterPrimitive.Image,
    ctx: UnitsContext,
    onIssue: IssueSink,
    scope: ProjectionScope,
): RenderEffectSpec {
    val href = primitive.href
    if (href.startsWith(prefix = FRAGMENT_PREFIX)) {
        val content = projectFragment(scope = scope, id = href.removePrefix(prefix = FRAGMENT_PREFIX))
        return if (content == null || content.isEmpty()) {
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "feImage href '${href.issueValue()}' does not reference a renderable element; primitive disabled",
                        source = null,
                    ),
            )
            DISABLED_GENERATOR
        } else {
            RenderEffectSpec.ImageFragment(
                content = content,
                dx = subComponent(length = primitive.subregion?.x, ctx = ctx, horizontal = true) ?: 0f,
                dy = subComponent(length = primitive.subregion?.y, ctx = ctx, horizontal = false) ?: 0f,
            )
        }
    }
    return when (val ref = primitive.image) {
        is ImageRef.Resolved -> {
            // feImage places its raster like <image>: AUTHORED subregion
            // components win; unset ones default to position 0 and the
            // image's NATURAL size (not the filter region - resvg parity).
            RenderEffectSpec.ImageRaster(
                image = ref,
                dst =
                    Rect(
                        x = subComponent(length = primitive.subregion?.x, ctx = ctx, horizontal = true) ?: 0f,
                        y = subComponent(length = primitive.subregion?.y, ctx = ctx, horizontal = false) ?: 0f,
                        width =
                            subComponent(length = primitive.subregion?.width, ctx = ctx, horizontal = true)
                                ?: ref.width.toFloat(),
                        height =
                            subComponent(length = primitive.subregion?.height, ctx = ctx, horizontal = false)
                                ?: ref.height.toFloat(),
                    ),
                fit = primitive.preserveAspectRatio,
            )
        }

        is ImageRef.Unresolved -> {
            onIssue.report(
                issue =
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "feImage href '${href.issueValue()}' is not a loaded image; primitive disabled",
                        source = null,
                    ),
            )
            DISABLED_GENERATOR
        }
    }
}

/**
 * The position of a light source in user space for
 * `primitiveUnits="objectBoundingBox"`: x and y are fractions of the bounding
 * box, from its corner; z is a length, scaled by the spec diagonal.
 * [LightSource.Distant] is angles-only and passes through.
 */
private fun scaleLight(
    light: LightSource,
    origin: Point,
    fx: Float,
    fy: Float,
    fDiag: Float,
): LightSource =
    when (light) {
        is LightSource.Distant -> {
            light
        }

        is LightSource.Point -> {
            LightSource.Point(
                x = (origin.x + light.x * fx).drawableCoordinate(),
                y = (origin.y + light.y * fy).drawableCoordinate(),
                z = (light.z * fDiag).drawableCoordinate(),
            )
        }

        is LightSource.Spot -> {
            light.copy(
                x = (origin.x + light.x * fx).drawableCoordinate(),
                y = (origin.y + light.y * fy).drawableCoordinate(),
                z = (light.z * fDiag).drawableCoordinate(),
                pointsAtX = (origin.x + light.pointsAtX * fx).drawableCoordinate(),
                pointsAtY = (origin.y + light.pointsAtY * fy).drawableCoordinate(),
                pointsAtZ = (light.pointsAtZ * fDiag).drawableCoordinate(),
            )
        }
    }
