package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.RasterImage
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.di.RenderKoin
import com.parsleyj.vektor.render.internal.outbound.MAX_QUALITY
import com.parsleyj.vektor.render.internal.outbound.RasterImageImpl
import com.parsleyj.vektor.render.internal.outbound.encodeImage
import com.parsleyj.vektor.render.internal.outbound.composeBitmap

/** A Compose [PixelMap] view of this raster, for pixel assertions in tests. */
internal fun RasterImage.toRasterPixelMap(): PixelMap {
    val pixels = readPixels()
    return PixelMap(pixels.toIntArray(), pixels.size.width, pixels.size.height, 0, pixels.size.width)
}

/** A Compose [PixelMap] view of an [ImageBitmap], matching [toRasterPixelMap] for raster assertions. */
internal fun ImageBitmap.toRasterPixelMap(): PixelMap = toPixelMap()

/** A Compose [PixelMap] view of this raster, for tests that name the variable `bitmap`. */
internal fun RasterImage.toPixelMap(): PixelMap = toRasterPixelMap()

internal val RasterImage.width: Int get() = size.width

internal val RasterImage.height: Int get() = size.height

internal fun RasterImage.readPixels(buffer: IntArray) {
    val pixels = readPixels().toIntArray()
    pixels.copyInto(buffer, endIndex = minOf(buffer.size, pixels.size))
}

internal fun RasterImage.toComposeBitmap(): ImageBitmap = (this as RasterImageImpl).composeBitmap

/** The old `VektorRasterizer.draw` delegation, kept for tests that draw a raw tree. */
internal fun drawTree(
    scope: DrawScope,
    tree: List<Renderable>,
    textMeasurer: TextMeasurer? = RenderKoin.headlessTextMeasurement.measurer(),
    fontResolver: FontResolver? = null,
    slotPainter: SlotPainter? = null,
    initialAmbientScale: Float = 1f,
    effects: ShaderEffects = shaderEffectsOf(),
    onIssue: (SvgIssue) -> Unit = {},
    canvasToDocument: Affine = Affine.identity(),
    timeSeconds: Float = 0f,
) {
    VektorRasterizer.Default.treeRenderer.draw(
        scope,
        tree,
        textMeasurer,
        fontResolver,
        slotPainter,
        initialAmbientScale,
        effects,
        onIssue,
        canvasToDocument,
        timeSeconds,
    )
}

/** Test helper: encode a Compose bitmap to [format] bytes through the renderer's encoder. */
internal fun ImageBitmap.encode(
    format: ImageFormat,
    quality: Int = MAX_QUALITY,
): ByteArray = encodeImage(this, format, quality)
