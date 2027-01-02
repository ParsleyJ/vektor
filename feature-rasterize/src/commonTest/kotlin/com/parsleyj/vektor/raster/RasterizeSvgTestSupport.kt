package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.shaderEffectsOf

private const val DEFAULT_QUALITY: Int = 100

internal suspend fun VektorRasterizer.rasterizeSvg(
    xml: String,
    size: PixelSize,
    density: Density = Density(density = 1f),
    background: ArgbColor = ArgbColor.TRANSPARENT,
    padding: Insets = Insets.ZERO,
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: RasterFontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    timeSeconds: Float = 0f,
    onIssue: (SvgIssue) -> Unit = {},
): RasterizeResult {
    val parsed = VektorParser.parse(xml = xml, strict = strict, unknown = unknown)
    parsed.issues.forEach(action = onIssue)
    val rendered =
        rasterize(
            document = parsed.doc,
            size = size,
            density = density,
            background = background,
            padding = padding,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = onIssue,
            imageDecoder = imageDecoder,
            effects = effects,
            timeSeconds = timeSeconds,
        )
    return RasterizeResult(bitmap = rendered.bitmap, issues = parsed.issues + rendered.issues)
}

internal suspend fun VektorRasterizer.rasterizeSvgTo(
    xml: String,
    size: PixelSize,
    format: ImageFormat,
    quality: Int = DEFAULT_QUALITY,
    density: Density = Density(density = 1f),
    background: ArgbColor = ArgbColor.TRANSPARENT,
    padding: Insets = Insets.ZERO,
    assetResolver: AssetResolver = DataUriAssetResolver(),
    fontResolver: RasterFontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    timeSeconds: Float = 0f,
    onIssue: (SvgIssue) -> Unit = {},
): ByteArray =
    rasterizeSvg(
        xml = xml,
        size = size,
        density = density,
        background = background,
        padding = padding,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        strict = strict,
        unknown = unknown,
        maxCreatedElements = maxCreatedElements,
        onIssue = onIssue,
        imageDecoder = imageDecoder,
        effects = effects,
        timeSeconds = timeSeconds,
    ).bitmap.encode(format = format, quality = quality).toByteArray()
