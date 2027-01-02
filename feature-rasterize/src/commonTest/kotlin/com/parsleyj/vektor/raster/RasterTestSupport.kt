package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.feature.rasterize.outbound.render.MAX_QUALITY
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterFormat
import com.parsleyj.vektor.feature.rasterize.outbound.render.encodeImage
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter as InfraSlotPainter

/** A Compose [PixelMap] view of this raster, for pixel assertions in tests. */
internal fun RasterImage.toRasterPixelMap(): PixelMap {
    val pixels = readPixels()
    return PixelMap(
        buffer = pixels.toIntArray(),
        width = pixels.size.width,
        height = pixels.size.height,
        bufferOffset = 0,
        stride = pixels.size.width,
    )
}

/** A Compose [PixelMap] view of an [ImageBitmap], matching [toRasterPixelMap] for raster assertions. */
internal fun ImageBitmap.toRasterPixelMap(): PixelMap = toPixelMap()

/** A Compose [PixelMap] view of this raster, for tests that name the variable `bitmap`. */
internal fun RasterImage.toPixelMap(): PixelMap = toRasterPixelMap()

internal val RasterImage.width: Int get() = size.width

internal val RasterImage.height: Int get() = size.height

internal fun RasterImage.readPixels(buffer: IntArray) {
    val pixels = readPixels().toIntArray()
    pixels.copyInto(destination = buffer, endIndex = minOf(a = buffer.size, b = pixels.size))
}

internal fun RasterImage.toComposeBitmap(): ImageBitmap = (this as RasterImageAdapter).backing.asImageBitmap()

private fun ImageFormat.toRasterFormat(): RasterFormat =
    when (this) {
        ImageFormat.PNG -> RasterFormat.PNG
        ImageFormat.WEBP -> RasterFormat.WEBP
        ImageFormat.JPEG -> RasterFormat.JPEG
    }

/** The old `VektorRasterizer.draw` delegation, kept for tests that draw a raw tree. */
internal fun drawTree(
    scope: DrawScope,
    tree: List<Renderable>,
    textMeasurer: TextMeasurer? = platformTextMeasurer(),
    fontResolver: FontResolver? = null,
    slotPainter: SlotPainter? = null,
    initialAmbientScale: Float = 1f,
    effects: ShaderEffects = shaderEffectsOf(),
    onIssue: (SvgIssue) -> Unit = {},
    canvasToDocument: Affine = Affine.identity(),
    timeSeconds: Float = 0f,
) {
    VektorRasterizer.Default.treeRenderer.draw(
        scope = scope,
        tree = tree,
        textMeasurer = textMeasurer,
        fontResolver = fontResolver?.asFontLookup(),
        slotPainter =
            slotPainter?.let { painter ->
                InfraSlotPainter { slotScope, marker -> painter.paint(scope = slotScope, marker = marker) }
            },
        initialAmbientScale = initialAmbientScale,
        effects = effects,
        onIssue = onIssue,
        canvasToDocument = canvasToDocument,
        timeSeconds = timeSeconds,
    )
}

/** Test helper: encode a Compose bitmap to [format] bytes through the renderer's encoder. */
internal fun ImageBitmap.encode(
    format: ImageFormat,
    quality: Int = MAX_QUALITY,
): ByteArray = encodeImage(bitmap = this, format = format.toRasterFormat(), quality = quality)
