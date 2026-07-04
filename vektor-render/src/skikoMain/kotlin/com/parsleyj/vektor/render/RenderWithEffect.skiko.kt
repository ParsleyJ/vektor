package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.BlendMode
import org.jetbrains.skia.ColorChannel
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ISize
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

/**
 * {@inheritDoc}
 *
 * Skiko path: opens a `saveLayer` with the graph's composed `ImageFilter`
 * chain (at full alpha), draws children, then restores — the filters are
 * applied at composite time. The element's group [opacity] is applied by a
 * separate ENCLOSING alpha-only layer, so it multiplies the FILTERED result
 * (SVG rendering model: filter, then clip/mask/group opacity; resvg-verified
 * by `filters/feComponentTransfer/type=table-on-alpha.svg`). Putting
 * `setAlphaf(opacity)` on the same layer paint as the `ImageFilter` is NOT
 * equivalent: Skia folds the paint alpha into the layer content BEFORE the
 * image filter runs, so alpha-sensitive primitives (a `feFuncA` table)
 * would read the multiplied alpha (issue #198 residual).
 *
 * **Graph lowering (issue #196):** nodes lower front-to-back into memoized
 * Skia `ImageFilter`s; each node's resolved [FilterInputSpec]s become the
 * `input` parameters of the corresponding `makeXxx` factory (`null` = the
 * layer source, i.e. SourceGraphic). The last node's filter lands on the
 * layer paint.
 *
 * **Single-node fast paths (zero-regression guarantees, pre-#196 parity):**
 * - [RenderEffectSpec.Flood] as the ONLY node paints the [bounds] rect
 *   directly with the flood colour and returns — no `saveLayer`, no
 *   `ImageFilter`. Inside a longer chain it becomes a colour-shader filter
 *   node instead.
 * - [RenderEffectSpec.Blur] with σ ≤ 0 and [RenderEffectSpec.Morphology] with
 *   any radius ≤ 0 lower to a PASS-THROUGH of their input (SVG disable
 *   semantics); a single-node graph then draws the children unfiltered.
 * - a [RenderEffectSpec.ConvolveMatrix] with `disabled` ANYWHERE in the graph
 *   suppresses the element entirely (SVG §15.18 in-error semantics — the
 *   filter as a whole is in error).
 * - [RenderEffectSpec.DropShadow] with σ ≤ 0 still draws an unblurred shadow
 *   (σ clamped to a small positive value to satisfy Skia).
 */
internal actual fun renderWithEffect(
    scope: DrawScope,
    bounds: Rect,
    effect: FilterGraphSpec,
    opacity: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
    drawChildren: DrawScope.() -> Unit,
) {
    val nodes = effect.nodes
    val skiaRect =
        SkiaRect.makeLTRB(
            l = bounds.x,
            t = bounds.y,
            r = bounds.x + bounds.width,
            b = bounds.y + bounds.height,
        )
    if (nodes.isEmpty()) {
        withGroupAlphaLayer(scope, skiaRect, opacity, drawChildren)
        return
    }

    // SVG §15.18: an in-error feConvolveMatrix anywhere in the filter makes the
    // whole filtered element fully transparent — nothing is drawn.
    if (nodes.any { (it.op as? RenderEffectSpec.ConvolveMatrix)?.disabled == true }) {
        return
    }

    // Single-node feFlood fast path (pre-#196 parity): a GENERATOR that paints
    // the bounds rect directly with the flood colour and returns, without a
    // saveLayer and without drawing the source.
    val soleNode = nodes.singleOrNull()
    val soleOp = soleNode?.op
    if (soleOp is RenderEffectSpec.Flood) {
        val skCanvas = scope.drawContext.canvas.skiaCanvas
        val c = soleOp.color
        // Element opacity multiplies the GENERATED flood directly — for a
        // uniform fill this is arithmetically identical to the post-filter
        // group-alpha layer the general path opens, without the layer cost.
        val floodPaint =
            SkiaPaint().apply {
                color = Color.Resolved(c.r, c.g, c.b, c.a * opacity).toArgb()
            }
        // An authored primitive subregion (F3, SVG §15.7.5) bounds the flood;
        // otherwise it fills the whole filter region ([bounds]).
        val floodBounds = soleNode.subregion ?: bounds
        val floodRect =
            SkiaRect.makeLTRB(
                l = floodBounds.x,
                t = floodBounds.y,
                r = floodBounds.x + floodBounds.width,
                b = floodBounds.y + floodBounds.height,
            )
        skCanvas.drawRect(floodRect, floodPaint)
        return
    }

    // Lower the graph: memoize each node's composed ImageFilter, front-to-back.
    // `null` means "the layer source" (SourceGraphic) — Skia's convention for
    // an absent input — so a disabled node whose input is SourceGraphic memoizes
    // to null and downstream consumers naturally read the source.
    // feImage fragments (issue #214) rasterize their projected content at the
    // canvas's CURRENT device scale so the offscreen stays crisp under the
    // root viewBox fit.
    val deviceScale =
        scope.drawContext.canvas.skiaCanvas
            .localToDeviceAsMatrix33
            .mat[0]
            .takeIf { it.isFinite() && it > 0f } ?: 1f
    val fragmentRasterizer =
        FragmentRasterizer { content, region, dx, dy ->
            rasterizeFragment(content, region, dx, dy, deviceScale, drawNodes)
        }
    val memo = arrayOfNulls<ImageFilter?>(nodes.size)
    for ((index, node) in nodes.withIndex()) {
        // linearRGB working space (issue #196 F5): colour-MIXING nodes
        // linearize their (sRGB-encoded) inputs and re-encode their output;
        // working-space GENERATORS (turbulence, lighting) produce linear
        // values directly and only encode. Pure-geometry ops and sRGB
        // content generators pass through untouched — later linear nodes
        // linearize them at their own inputs.
        // A DISABLED op (blur σ ≤ 0, morphology radius ≤ 0) is a pure
        // pass-through per SVG semantics: it must not pay the LUT round-trip
        // (and a whole-graph pass-through must stay null so the element
        // draws unfiltered, exactly as pre-F5).
        val disabled = isDisabledPassThrough(node.op)
        val mixes = effect.linearRgb && !disabled && opMixesColor(node.op)
        val generates = effect.linearRgb && !disabled && opGeneratesWorkingSpace(node.op)
        val rawInputs = node.inputs.map { lowerInput(it, memo) }
        val inputFilters = if (mixes) rawInputs.map { linearizeFilter(it) } else rawInputs
        // feTile (issue #215) needs its INPUT node's resolved subregion as the
        // source tile; every other op takes its own subregion as a crop.
        val tileSrc =
            if (node.op is RenderEffectSpec.Tile) {
                val producer = node.inputs.firstOrNull() as? FilterInputSpec.Node
                producer?.let { nodes[it.index].subregion } ?: effect.region ?: bounds
            } else {
                null
            }
        val lowered = skiaImageFilterFor(node.op, inputFilters, node.subregion, tileSrc, effect.region ?: bounds, fragmentRasterizer)
        memo[index] = if ((mixes || generates) && lowered != null) encodeFilter(lowered) else lowered
    }
    val composed = memo[nodes.size - 1]

    if (composed == null) {
        // The whole chain lowered to a pass-through (e.g. a single disabled
        // blur/morphology reading SourceGraphic): draw unfiltered, preserving
        // the pre-#196 disable-guard behaviour — but still honour the
        // element's group opacity, which is this seam's responsibility.
        withGroupAlphaLayer(scope, skiaRect, opacity, drawChildren)
        return
    }

    val skCanvas = scope.drawContext.canvas.skiaCanvas
    // The group-alpha layer is UNBOUNDED (null bounds): a colour filter that
    // affects transparent black (e.g. a feFuncA table mapping 0 → 1, or a
    // gamma with an offset) paints the whole clip at the filter layer's
    // restore, well beyond [bounds] — a bounds hint on the enclosing layer
    // would crop that halo away (caught by feComponentTransfer/mixed-types).
    withGroupAlphaLayer(scope, layerRect = null, opacity) {
        val filterPaint = SkiaPaint().apply { imageFilter = composed }
        skCanvas.saveLayer(skiaRect, filterPaint)
        try {
            scope.drawChildren()
        } finally {
            skCanvas.restore()
        }
    }
}

/**
 * Run [block] inside an alpha-only `saveLayer` carrying [opacity] as GROUP
 * alpha — the SVG rendering-model position for element `opacity` on a
 * filtered element: it multiplies the FILTERED RESULT (resvg-verified), so
 * the enclosing alpha layer must resolve AFTER any filter layer opened
 * inside [block]. Per-draw alpha would double-composite overlapping child
 * draws, and alpha on the filter layer's own paint is folded into the layer
 * content BEFORE the `ImageFilter` runs (issue #198 residual) — a separate
 * layer is the only ordering-safe placement. At full opacity [block] runs
 * directly, without the layer cost.
 *
 * [layerRect] is the layer-bounds hint; pass `null` (unbounded) when
 * [block] opens a filter layer whose `ImageFilter` output can exceed the
 * element bounds (affects-transparent-black colour filters fill the whole
 * clip) — a bounded group layer would crop it.
 */
private inline fun withGroupAlphaLayer(
    scope: DrawScope,
    layerRect: SkiaRect?,
    opacity: Float,
    block: DrawScope.() -> Unit,
) {
    if (opacity >= 1f) {
        scope.block()
        return
    }
    val skCanvas = scope.drawContext.canvas.skiaCanvas
    skCanvas.saveLayer(layerRect, SkiaPaint().apply { setAlphaf(opacity) })
    try {
        scope.block()
    } finally {
        skCanvas.restore()
    }
}

/**
 * Lower a resolved [FilterInputSpec] to the Skia `input` parameter of a
 * filter factory. `null` = the layer source (SourceGraphic in Skia terms).
 */
private fun lowerInput(
    input: FilterInputSpec,
    memo: Array<ImageFilter?>,
): ImageFilter? =
    when (input) {
        FilterInputSpec.SourceGraphic -> {
            null
        }

        // SourceAlpha: RGB forced to 0, alpha preserved — a colour matrix over
        // the layer source. Skia colour matrices operate on unpremultiplied
        // RGBA, so zeroing the RGB rows and keeping the A row yields
        // black-at-source-coverage, per SVG §15.7.3.
        FilterInputSpec.SourceAlpha -> {
            ImageFilter.makeColorFilter(ColorFilter.makeMatrix(ColorMatrix(SOURCE_ALPHA_MATRIX)), null, null)
        }

        is FilterInputSpec.Node -> {
            memo[input.index]
        }
    }

/** RGB rows zeroed, alpha preserved — the SourceAlpha lowering matrix. */
private val SOURCE_ALPHA_MATRIX =
    floatArrayOf(
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
    )

/**
 * Lower one graph node's op to a Skia `ImageFilter`, consuming [input] (`null`
 * = the layer source). Returns [input] itself (a PASS-THROUGH) for the SVG
 * disable cases: blur with σ ≤ 0 and morphology with any radius ≤ 0.
 */
private fun skiaImageFilterFor(
    spec: RenderEffectSpec,
    inputs: List<ImageFilter?>,
    subregion: Rect?,
    tileSrc: Rect?,
    region: Rect,
    fragments: FragmentRasterizer,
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
            val sigma = spec.radius.coerceAtLeast(0.001f)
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
            // feBlend (issue #207): blend in (fg) over in2 (bg) with the CSS
            // blend mode. Skia's makeBlend draws fg onto bg with the mode.
            ImageFilter.makeBlend(
                blendMode = skiaBlendModeFor(spec.mode),
                bg = inputs.getOrNull(1),
                fg = input,
                crop = crop,
            )
        }

        is RenderEffectSpec.Composite -> {
            // feComposite (issue #208): Porter-Duff via makeBlend; arithmetic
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
            // feMerge (issue #209): stack all inputs bottom-to-top with over.
            // Skia draws the array in order — first entry first — which is
            // exactly SVG's first-feMergeNode-at-the-bottom document order.
            ImageFilter.makeMerge(inputs.toTypedArray(), crop)
        }

        is RenderEffectSpec.DisplacementMap -> {
            // feDisplacementMap (issue #211): displacement = in2 drives the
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
            // feTile (issue #215): tile the input's subregion (src) across this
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
            // feDiffuseLighting (issue #212): the Skia lit-diffuse family maps
            // 1:1 onto the SVG Phong diffuse term.
            val color = spec.lightingColor.toArgb()
            when (val light = spec.light) {
                is LightSource.Distant -> {
                    val (dx, dy, dz) = distantDirection(light)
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
            // feSpecularLighting (issue #212): the specular family adds the
            // shininess exponent on top of the diffuse parameter set.
            val color = spec.lightingColor.toArgb()
            when (val light = spec.light) {
                is LightSource.Distant -> {
                    val (dx, dy, dz) = distantDirection(light)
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
            // feTurbulence (issue #213): Skia's Perlin noise shader implements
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
            // Raster feImage (issue #214): fit the decoded bitmap into the
            // RESOLVED placement rect (authored subregion components; unset
            // ones default to position 0 / natural size) per
            // preserveAspectRatio; the authored subregion also crops.
            val bitmap = (spec.image.key as? BitmapKey)?.bitmap
            if (bitmap == null) {
                // Foreign decoder key this renderer cannot draw: empty output.
                ImageFilter.makeShader(Shader.makeColor(0), crop = crop ?: region.toIRect())
            } else {
                val dst = subregion ?: region
                val imageRect = Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
                val fit =
                    Affine.translate(dst.x, dst.y) *
                        viewBoxFit(imageRect, Size(dst.width, dst.height), spec.fit)
                val p0 = fit.apply(Point(0f, 0f))
                val p1 = fit.apply(Point(imageRect.width, imageRect.height))
                val imageFilter =
                    ImageFilter.makeImage(
                        image = Image.makeFromBitmap(bitmap.asSkiaBitmap()),
                        src = SkiaRect.makeXYWH(0f, 0f, imageRect.width, imageRect.height),
                        dst = SkiaRect.makeLTRB(p0.x, p0.y, p1.x, p1.y),
                        mode = SamplingMode.LINEAR,
                    )
                // makeImage has no crop parameter: apply the subregion crop via
                // an identity offset wrapper when one is authored.
                if (crop != null) ImageFilter.makeOffset(0f, 0f, imageFilter, crop) else imageFilter
            }
        }

        is RenderEffectSpec.ImageFragment -> {
            // Fragment feImage (issue #214): the projected content rasterizes
            // into an offscreen over the filter region — translated by the
            // authored subregion origin (SVG §15.17) — which then acts as a
            // generator image for the graph.
            val rasterized = fragments.rasterize(spec.content, region, spec.dx, spec.dy)
            if (rasterized == null) {
                ImageFilter.makeShader(Shader.makeColor(0), crop = crop ?: region.toIRect())
            } else {
                val imageFilter =
                    ImageFilter.makeImage(
                        image = rasterized,
                        src = SkiaRect.makeXYWH(0f, 0f, rasterized.width.toFloat(), rasterized.height.toFloat()),
                        dst = SkiaRect.makeXYWH(region.x, region.y, region.width, region.height),
                        mode = SamplingMode.LINEAR,
                    )
                if (crop != null) ImageFilter.makeOffset(0f, 0f, imageFilter, crop) else imageFilter
            }
        }
    }
}

/** Rasterizes feImage fragment content into a Skia [Image], or `null` for degenerate regions. */
private fun interface FragmentRasterizer {
    /** Rasterize [content] over [region] (user space), translated by ([dx], [dy]), or `null`. */
    fun rasterize(
        content: List<Renderable>,
        region: Rect,
        dx: Float,
        dy: Float,
    ): Image?
}

/** feSpotLight without limitingConeAngle: no cutoff — 90 degrees covers the lit half-space. */
private const val SPOT_NO_CUTOFF_DEGREES = 90f

/** Offscreen cap so a runaway region cannot allocate an unbounded bitmap. */
private const val MAX_FRAGMENT_DIM = 4096

/**
 * The SVG §15.8.2 feDistantLight direction vector from azimuth/elevation
 * degrees: `(cos(az)·cos(el), sin(az)·cos(el), sin(el))`.
 */
private fun distantDirection(light: LightSource.Distant): Triple<Float, Float, Float> {
    val az = light.azimuth * (PI.toFloat() / 180f)
    val el = light.elevation * (PI.toFloat() / 180f)
    return Triple(cos(az) * cos(el), sin(az) * cos(el), sin(el))
}

/**
 * Rasterize feImage fragment [content] (issue #214) into an offscreen image
 * covering [region] at [deviceScale] pixels per user unit: the projected
 * nodes draw through [drawNodes] with the region's origin translated to the
 * bitmap origin. Returns `null` for degenerate regions.
 */
private fun rasterizeFragment(
    content: List<Renderable>,
    region: Rect,
    dx: Float,
    dy: Float,
    deviceScale: Float,
    drawNodes: DrawScope.(List<Renderable>) -> Unit,
): Image? {
    val w = ceil(region.width * deviceScale).toInt().coerceAtMost(MAX_FRAGMENT_DIM)
    val h = ceil(region.height * deviceScale).toInt().coerceAtMost(MAX_FRAGMENT_DIM)
    if (w <= 0 || h <= 0) return null
    val bitmap = ImageBitmap(w, h)
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size =
            androidx.compose.ui.geometry
                .Size(w.toFloat(), h.toFloat()),
    ) {
        withTransform(
            transformBlock = {
                scale(deviceScale, deviceScale, pivot = Offset.Zero)
                translate(dx - region.x, dy - region.y)
            },
        ) {
            drawNodes(content)
        }
    }
    // The offscreen is deviceScale x the user-space region: hand back an image
    // whose src rect the caller maps onto the region, undoing the scale.
    return Image.makeFromBitmap(bitmap.asSkiaBitmap())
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
private fun List<Int>.toByteLut(): ByteArray = ByteArray(256) { this[it].toByte() }

/** Ops that MIX colour values and therefore evaluate in the working space (F5). */
private fun opMixesColor(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        -> true

        // Morphology is per-channel min/max — monotone transfers commute with
        // it, so linear and sRGB evaluation agree; skip the LUT round-trip.
        // Offset/Tile move pixels without mixing. Flood/feImage emit sRGB
        // content that downstream linear nodes linearize at their inputs.
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.Offset,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        -> false
    }

/** Working-space GENERATORS: their computed values ARE working-space values (F5). */
private fun opGeneratesWorkingSpace(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        -> true

        else -> false
    }

/** Wrap [input] (`null` = SourceGraphic) with the sRGB→linear transfer LUT. */
private fun linearizeFilter(input: ImageFilter?): ImageFilter = ImageFilter.makeColorFilter(SRGB_TO_LINEAR_FILTER, input, null)

/** Wrap [filter] with the linear→sRGB encode LUT. */
private fun encodeFilter(filter: ImageFilter): ImageFilter = ImageFilter.makeColorFilter(LINEAR_TO_SRGB_FILTER, filter, null)

/** The exact sRGB EOTF (γ 2.4 piecewise), quantised to a 256-entry byte LUT. */
private val SRGB_TO_LINEAR_LUT: ByteArray =
    ByteArray(256) { v ->
        val c = v / 255f
        val lin = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        (lin * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

/** The inverse sRGB OETF, quantised to a 256-entry byte LUT. */
private val LINEAR_TO_SRGB_LUT: ByteArray =
    ByteArray(256) { v ->
        val c = v / 255f
        val enc = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
        (enc * 255f).roundToInt().coerceIn(0, 255).toByte()
    }

/** Identity LUT for the alpha channel (transfers apply to RGB only). */
private val IDENTITY_LUT: ByteArray = ByteArray(256) { it.toByte() }

private val SRGB_TO_LINEAR_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(IDENTITY_LUT, SRGB_TO_LINEAR_LUT, SRGB_TO_LINEAR_LUT, SRGB_TO_LINEAR_LUT)

private val LINEAR_TO_SRGB_FILTER: ColorFilter =
    ColorFilter.makeTableARGB(IDENTITY_LUT, LINEAR_TO_SRGB_LUT, LINEAR_TO_SRGB_LUT, LINEAR_TO_SRGB_LUT)

/** SVG disable semantics: the op passes its input through unchanged. */
private fun isDisabledPassThrough(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Blur -> op.radius <= 0f
        is RenderEffectSpec.Morphology -> op.rx <= 0f || op.ry <= 0f
        else -> false
    }
