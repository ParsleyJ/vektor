package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.render.internal.domain.HALF_TURN_DEGREES
import org.jetbrains.skia.ColorChannel
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ISize
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.impl.use
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import org.jetbrains.skia.Rect as SkiaRect

/** Smallest drop-shadow sigma: Skia rejects zero, and a zero-blur shadow still draws unblurred. */
private const val MIN_SHADOW_SIGMA: Float = 0.001f

// Per-node Skia lowering: one
// RenderEffectSpec to one Skia ImageFilter, plus the enum/rect boundary
// conversions that lowering needs.

/**
 * Lower one graph node's op to a Skia `ImageFilter`, consuming [input] (`null`
 * = the layer source). Returns [input] itself (a PASS-THROUGH) for the SVG
 * disable cases: blur with σ ≤ 0 and morphology with any radius ≤ 0.
 */
internal fun skiaImageFilterFor(
    spec: RenderEffectSpec,
    inputs: List<ImageFilter?>,
    subregion: Rect?,
    tileSrc: Rect?,
    region: Rect,
    fragments: FragmentRasterizer,
    localToDevice: Matrix33,
): ImageFilter? {
    // Every current single-input op reads the first resolved input; the
    // multi-input arms below index further entries. An absent entry means
    // the layer source (Skia's null-input convention).
    val input = inputs.firstOrNull()
    // The primitive subregion (F3, SVG §15.7.5) becomes the factory's crop
    // rect: Skia crops both the op's sampling and its output to it.
    val crop = subregion?.toIRect()
    return when (spec) {
        is RenderEffectSpec.Blur -> {
            // SVG spec: feGaussianBlur with σ ≤ 0 disables the filter — pass
            // the input through unchanged. Guard before handing to Skia, which
            // rejects σ ≤ 0 with a native nullptr crash.
            if (spec.radius <= 0f) {
                input
            } else {
                ImageFilter.makeBlur(
                    sigmaX = spec.radius,
                    sigmaY = spec.radius,
                    mode = FilterTileMode.DECAL,
                    input = input,
                    crop = crop,
                )
            }
        }

        is RenderEffectSpec.DropShadow -> {
            // Clamp sigma to a small positive value: Skia rejects σ ≤ 0 but
            // feDropShadow with stdDeviation=0 should still render an unblurred shadow.
            val sigma = spec.radius.coerceAtLeast(MIN_SHADOW_SIGMA)
            ImageFilter.makeDropShadow(
                dx = spec.dx,
                dy = spec.dy,
                sigmaX = sigma,
                sigmaY = sigma,
                color = spec.color.toArgb(),
                input = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Flood -> {
            // Inside a chain (the single-node case is fast-pathed in
            // renderWithEffect), feFlood becomes a constant-colour shader node.
            // The primitive subregion (F3) bounds the flood; without one the
            // shader fills the whole layer clip (the filter region).
            ImageFilter.makeShader(Shader.makeColor(spec.color.toArgb()), crop = crop)
        }

        is RenderEffectSpec.ColorMatrix -> {
            // Apply the expanded 20-float RGBA matrix as a Skia color filter.
            // org.jetbrains.skia.ColorMatrix has no vararg constructor; build
            // it from the FloatArray (its primary constructor), not via spread.
            ImageFilter.makeColorFilter(
                ColorFilter.makeMatrix(ColorMatrix(spec.matrix.toFloatArray())),
                input,
                crop,
            )
        }

        is RenderEffectSpec.ComponentTransfer -> {
            // Apply the four per-channel 256-entry LUTs as a Skia table color
            // filter. NOTE the makeTableARGB argument order is A, R, G, B.
            ImageFilter.makeColorFilter(
                ColorFilter.makeTableARGB(
                    spec.tableA.toByteLut(),
                    spec.tableR.toByteLut(),
                    spec.tableG.toByteLut(),
                    spec.tableB.toByteLut(),
                ),
                input,
                crop,
            )
        }

        is RenderEffectSpec.Offset -> {
            // Pure translation: shift the input by (dx, dy).
            ImageFilter.makeOffset(spec.dx, spec.dy, input, crop)
        }

        is RenderEffectSpec.Morphology -> {
            // SVG spec §15.21: a non-positive radius disables the filter — pass
            // the input through unchanged (mirrors the Blur σ ≤ 0 guard).
            if (spec.rx <= 0f || spec.ry <= 0f) {
                input
            } else {
                // Geometric erode/dilate by the kernel radius. Branch the
                // operator exhaustively (no `else`).
                when (spec.operator) {
                    is MorphologyOperator.Erode -> ImageFilter.makeErode(spec.rx, spec.ry, input, crop)
                    is MorphologyOperator.Dilate -> ImageFilter.makeDilate(spec.rx, spec.ry, input, crop)
                }
            }
        }

        is RenderEffectSpec.ConvolveMatrix -> {
            // Spatial convolution by the kernel. The `disabled` (in-error) case
            // never reaches here — renderWithEffect suppresses the whole
            // element first (SVG §15.18 in-error semantics).
            // gain = 1 / divisor (Skia's gain is the post-convolution normalisation
            // factor — the reciprocal of SVG's divisor).
            // convolveAlpha = !preserveAlpha: Skia's convolveAlpha=true means the
            // kernel IS applied to alpha; SVG's preserveAlpha=true means it is NOT.
            // NOTE (known limitation): Skia applies the bias on the premultiplied surface;
            // SVG §15.18 defines it on unpremultiplied values → non-zero bias
            // diverges from resvg (see RenderEffectSpec limitations).
            // Branch edgeMode exhaustively (no `else`).
            ImageFilter.makeMatrixConvolution(
                kernelW = spec.orderX,
                kernelH = spec.orderY,
                kernel = spec.kernel.toFloatArray(),
                gain = 1f / spec.divisor,
                bias = spec.bias,
                offsetX = spec.targetX,
                offsetY = spec.targetY,
                tileMode =
                    when (spec.edgeMode) {
                        is ConvolveEdgeMode.Duplicate -> FilterTileMode.CLAMP
                        is ConvolveEdgeMode.Wrap -> FilterTileMode.REPEAT
                        is ConvolveEdgeMode.None -> FilterTileMode.DECAL
                    },
                convolveAlpha = !spec.preserveAlpha,
                input = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Blend -> {
            // feBlend: blend in (fg) over in2 (bg) with the CSS
            // blend mode. Skia's makeBlend draws fg onto bg with the mode.
            ImageFilter.makeBlend(
                blendMode = skiaBlendModeFor(spec.mode),
                bg = inputs.getOrNull(1),
                fg = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Composite -> {
            // feComposite: Porter-Duff via makeBlend; arithmetic
            // via makeArithmetic. Skia's arithmetic formula
            // k1·fg·bg + k2·fg + k3·bg + k4 matches SVG §15.13 with fg = in
            // (i1) and bg = in2 (i2); enforcePMColor applies the spec's
            // premultiplied [0, 1] clamp.
            when (spec.operator) {
                CompositeOperator.Arithmetic -> {
                    ImageFilter.makeArithmetic(
                        k1 = spec.k1,
                        k2 = spec.k2,
                        k3 = spec.k3,
                        k4 = spec.k4,
                        enforcePMColor = true,
                        bg = inputs.getOrNull(1),
                        fg = input,
                        crop = crop,
                    )
                }

                CompositeOperator.Over,
                CompositeOperator.In,
                CompositeOperator.Out,
                CompositeOperator.Atop,
                CompositeOperator.Xor,
                -> {
                    ImageFilter.makeBlend(
                        blendMode = skiaPorterDuffFor(spec.operator),
                        bg = inputs.getOrNull(1),
                        fg = input,
                        crop = crop,
                    )
                }
            }
        }

        RenderEffectSpec.Merge -> {
            // feMerge: stack all inputs bottom-to-top with over.
            // Skia draws the array in order — first entry first — which is
            // exactly SVG's first-feMergeNode-at-the-bottom document order.
            ImageFilter.makeMerge(inputs.toTypedArray(), crop)
        }

        is RenderEffectSpec.DisplacementMap -> {
            // feDisplacementMap: displacement = in2 drives the
            // per-pixel offset of color = in.
            ImageFilter.makeDisplacementMap(
                x = skiaColorChannelFor(spec.xChannelSelector),
                y = skiaColorChannelFor(spec.yChannelSelector),
                scale = spec.scale,
                displacement = inputs.getOrNull(1),
                color = input,
                crop = crop,
            )
        }

        RenderEffectSpec.Tile -> {
            // feTile: tile the input's subregion (src) across this
            // node's own subregion (dst), each falling back to the filter region.
            val src = tileSrc ?: region
            val dst = subregion ?: region
            ImageFilter.makeTile(
                src = SkiaRect.makeXYWH(src.x, src.y, src.width, src.height),
                dst = SkiaRect.makeXYWH(dst.x, dst.y, dst.width, dst.height),
                input = input,
            )
        }

        is RenderEffectSpec.DiffuseLighting -> {
            // feDiffuseLighting: the Skia lit-diffuse family maps
            // 1:1 onto the SVG Phong diffuse term.
            val color = spec.lightingColor.toArgb()
            when (val light = spec.light) {
                is LightSource.Distant -> {
                    val direction = distantDirection(light)
                    val dx = direction.first
                    val dy = direction.second
                    val dz = direction.third
                    ImageFilter.makeDistantLitDiffuse(
                        x = dx,
                        y = dy,
                        z = dz,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        kd = spec.diffuseConstant,
                        input = input,
                        crop = crop,
                    )
                }

                is LightSource.Point -> {
                    ImageFilter.makePointLitDiffuse(
                        x = light.x,
                        y = light.y,
                        z = light.z,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        kd = spec.diffuseConstant,
                        input = input,
                        crop = crop,
                    )
                }

                is LightSource.Spot -> {
                    ImageFilter.makeSpotLitDiffuse(
                        x0 = light.x,
                        y0 = light.y,
                        z0 = light.z,
                        x1 = light.pointsAtX,
                        y1 = light.pointsAtY,
                        z1 = light.pointsAtZ,
                        falloffExponent = light.specularExponent,
                        cutoffAngle = light.limitingConeAngle ?: SPOT_NO_CUTOFF_DEGREES,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        kd = spec.diffuseConstant,
                        input = input,
                        crop = crop,
                    )
                }
            }
        }

        is RenderEffectSpec.SpecularLighting -> {
            // feSpecularLighting: the specular family adds the
            // shininess exponent on top of the diffuse parameter set.
            val color = spec.lightingColor.toArgb()
            when (val light = spec.light) {
                is LightSource.Distant -> {
                    val direction = distantDirection(light)
                    val dx = direction.first
                    val dy = direction.second
                    val dz = direction.third
                    ImageFilter.makeDistantLitSpecular(
                        x = dx,
                        y = dy,
                        z = dz,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        ks = spec.specularConstant,
                        shininess = spec.specularExponent,
                        input = input,
                        crop = crop,
                    )
                }

                is LightSource.Point -> {
                    ImageFilter.makePointLitSpecular(
                        x = light.x,
                        y = light.y,
                        z = light.z,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        ks = spec.specularConstant,
                        shininess = spec.specularExponent,
                        input = input,
                        crop = crop,
                    )
                }

                is LightSource.Spot -> {
                    ImageFilter.makeSpotLitSpecular(
                        x0 = light.x,
                        y0 = light.y,
                        z0 = light.z,
                        x1 = light.pointsAtX,
                        y1 = light.pointsAtY,
                        z1 = light.pointsAtZ,
                        falloffExponent = light.specularExponent,
                        cutoffAngle = light.limitingConeAngle ?: SPOT_NO_CUTOFF_DEGREES,
                        lightColor = color,
                        surfaceScale = spec.surfaceScale,
                        ks = spec.specularConstant,
                        shininess = spec.specularExponent,
                        input = input,
                        crop = crop,
                    )
                }
            }
        }

        is RenderEffectSpec.Turbulence -> {
            // feTurbulence: Skia's Perlin noise shader implements
            // the SVG §15.24 reference algorithm. stitchTiles supplies the
            // subregion (or region) as the stitch tile size.
            val tile =
                if (spec.stitchTiles) {
                    val r = subregion ?: region
                    ISize.make(ceil(r.width).toInt().coerceAtLeast(1), ceil(r.height).toInt().coerceAtLeast(1))
                } else {
                    null
                }
            val tileSize = tile ?: ISize.make(0, 0)
            val shader =
                if (spec.fractalNoise) {
                    Shader.makeFractalNoise(spec.baseFrequencyX, spec.baseFrequencyY, spec.numOctaves, spec.seed, tileSize)
                } else {
                    Shader.makeTurbulence(spec.baseFrequencyX, spec.baseFrequencyY, spec.numOctaves, spec.seed, tileSize)
                }
            ImageFilter.makeShader(shader, crop = crop ?: region.toIRect())
        }

        is RenderEffectSpec.ImageRaster -> {
            // Raster feImage: fit the decoded bitmap into the
            // RESOLVED placement rect (authored subregion components; unset
            // ones default to position 0 / natural size) per
            // preserveAspectRatio; the authored subregion also crops.
            val bitmapKey = spec.image.key as? BitmapKey
            if (bitmapKey == null) {
                // Foreign decoder key this renderer cannot draw: empty output.
                ImageFilter.makeShader(Shader.makeColor(0), crop = crop ?: region.toIRect())
            } else {
                val bitmap = bitmapKey.bitmap
                val dst = subregion ?: region
                val original = bitmapKey.reducedFrom
                val width = (original?.width ?: bitmap.width).toFloat()
                val height = (original?.height ?: bitmap.height).toFloat()
                val imageRect = Rect(0f, 0f, width, height)
                val fit =
                    Affine.translate(dst.x, dst.y) *
                        viewBoxFit(imageRect, Size(dst.width, dst.height), spec.fit)
                val p0 = fit.apply(Point(0f, 0f))
                val p1 = fit.apply(Point(imageRect.width, imageRect.height))
                val imageFilter = bitmapKey.sampling.filter(localToDevice, SkiaRect.makeLTRB(p0.x, p0.y, p1.x, p1.y))
                // Apply the authored subregion crop to either generator via
                // an identity offset wrapper when one is authored.
                if (crop != null) {
                    ImageFilter.makeOffset(0f, 0f, imageFilter, crop)
                } else {
                    imageFilter
                }
            }
        }

        is RenderEffectSpec.ImageFragment -> {
            // Fragment feImage: the projected content rasterizes
            // into an offscreen over the filter region — translated by the
            // authored subregion origin (SVG §15.17) — which then acts as a
            // generator image for the graph.
            val rasterized = fragments.rasterize(spec.content, region, spec.dx, spec.dy)
            if (rasterized == null) {
                ImageFilter.makeShader(Shader.makeColor(0), crop = crop ?: region.toIRect())
            } else {
                rasterized.use { generatorOf(it, region, crop) }
            }
        }

        is RenderEffectSpec.Shader -> {
            // `vk:effect` (ADR-0037): no effect registry yet, so the step
            // draws the node WITHOUT the effect — a pass-through of its
            // input, like the SVG disable cases above. The later registry
            // step replaces this arm with the RuntimeEffect lowering.
            input
        }
    }
}

/** A filter that draws [image] over [region], cut to [crop]. */
private fun generatorOf(
    image: Image,
    region: Rect,
    crop: IRect?,
): ImageFilter {
    val imageFilter =
        ImageFilter.makeImage(
            image = image,
            src = SkiaRect.makeXYWH(0f, 0f, image.width.toFloat(), image.height.toFloat()),
            dst = SkiaRect.makeXYWH(region.x, region.y, region.width, region.height),
            mode = SamplingMode.LINEAR,
        )
    return if (crop != null) {
        imageFilter.use { ImageFilter.makeOffset(0f, 0f, it, crop) }
    } else {
        imageFilter
    }
}

/** feSpotLight without limitingConeAngle: no cutoff — 90 degrees covers the lit half-space. */
private const val SPOT_NO_CUTOFF_DEGREES = 90f

/**
 * The SVG §15.8.2 feDistantLight direction vector from azimuth/elevation
 * degrees: `(cos(az)·cos(el), sin(az)·cos(el), sin(el))`.
 */
private fun distantDirection(light: LightSource.Distant): Triple<Float, Float, Float> {
    val az = light.azimuth * (PI.toFloat() / HALF_TURN_DEGREES)
    val el = light.elevation * (PI.toFloat() / HALF_TURN_DEGREES)
    return Triple(cos(az) * cos(el), sin(az) * cos(el), sin(el))
}

/** Round a user-space rect outward to the integer crop rect Skia's factories take. */
private fun Rect.toIRect(): IRect =
    IRect.makeLTRB(
        kotlin.math.floor(x).toInt(),
        kotlin.math.floor(y).toInt(),
        kotlin.math.ceil(x + width).toInt(),
        kotlin.math.ceil(y + height).toInt(),
    )

/** Map the shared core [BlendMode] to Skia's blend-mode enum for feBlend. */
private fun skiaBlendModeFor(mode: BlendMode): org.jetbrains.skia.BlendMode =
    when (mode) {
        BlendMode.Normal -> org.jetbrains.skia.BlendMode.SRC_OVER
        BlendMode.Multiply -> org.jetbrains.skia.BlendMode.MULTIPLY
        BlendMode.Screen -> org.jetbrains.skia.BlendMode.SCREEN
        BlendMode.Overlay -> org.jetbrains.skia.BlendMode.OVERLAY
        BlendMode.Darken -> org.jetbrains.skia.BlendMode.DARKEN
        BlendMode.Lighten -> org.jetbrains.skia.BlendMode.LIGHTEN
        BlendMode.ColorDodge -> org.jetbrains.skia.BlendMode.COLOR_DODGE
        BlendMode.ColorBurn -> org.jetbrains.skia.BlendMode.COLOR_BURN
        BlendMode.HardLight -> org.jetbrains.skia.BlendMode.HARD_LIGHT
        BlendMode.SoftLight -> org.jetbrains.skia.BlendMode.SOFT_LIGHT
        BlendMode.Difference -> org.jetbrains.skia.BlendMode.DIFFERENCE
        BlendMode.Exclusion -> org.jetbrains.skia.BlendMode.EXCLUSION
        BlendMode.Hue -> org.jetbrains.skia.BlendMode.HUE
        BlendMode.Saturation -> org.jetbrains.skia.BlendMode.SATURATION
        BlendMode.Color -> org.jetbrains.skia.BlendMode.COLOR
        BlendMode.Luminosity -> org.jetbrains.skia.BlendMode.LUMINOSITY
    }

/** Map a Porter-Duff [CompositeOperator] to Skia's blend-mode enum (feComposite). */
private fun skiaPorterDuffFor(operator: CompositeOperator): org.jetbrains.skia.BlendMode =
    when (operator) {
        CompositeOperator.Over -> org.jetbrains.skia.BlendMode.SRC_OVER
        CompositeOperator.In -> org.jetbrains.skia.BlendMode.SRC_IN
        CompositeOperator.Out -> org.jetbrains.skia.BlendMode.SRC_OUT
        CompositeOperator.Atop -> org.jetbrains.skia.BlendMode.SRC_ATOP
        CompositeOperator.Xor -> org.jetbrains.skia.BlendMode.XOR
        CompositeOperator.Arithmetic -> error("arithmetic lowers via makeArithmetic, not a blend mode")
    }

/** Map a [DisplacementChannel] to Skia's [ColorChannel] (feDisplacementMap). */
private fun skiaColorChannelFor(channel: DisplacementChannel): ColorChannel =
    when (channel) {
        DisplacementChannel.R -> ColorChannel.R
        DisplacementChannel.G -> ColorChannel.G
        DisplacementChannel.B -> ColorChannel.B
        DisplacementChannel.A -> ColorChannel.A
    }

/**
 * Boundary conversion: pack a 256-entry 0..255 [RenderEffectSpec.ComponentTransfer]
 * LUT into the `ByteArray` that `ColorFilter.makeTableARGB` expects. The `Int`
 * LUT lives in core (value-comparable, platform-neutral); the `ByteArray` is a
 * Skia-only representation, so the conversion stays at this render boundary.
 */
private fun List<Int>.toByteLut(): ByteArray = ByteArray(LUT_SIZE) { this[it].toByte() }
