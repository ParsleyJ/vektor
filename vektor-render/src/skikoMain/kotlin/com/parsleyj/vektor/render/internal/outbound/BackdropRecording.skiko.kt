package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use
import kotlin.math.ceil
import kotlin.math.floor
import org.jetbrains.skia.Rect as SkiaRect

// Skiko backdrop snapshots (ADR-0037, Decision 4): a reader's backdrop is a
// prefix re-draw of its nearest root, recorded into a PictureRecorder and
// rasterized at device resolution. The live walk never records — it draws
// straight onto the caller's canvas — so the re-draw pre-applies the root's
// base transform and every draw inside it sees the same device matrix as live
// (patterns, feImage fragments and text rasterize identically). The raster
// covers the crop's device bounds; an image shader maps it into the reader's
// layer space. Skiko 0.150's Picture.makeShader samples nothing, so the
// snapshot goes through a raster image, the way PatternBrush tiles do; the
// raster is at device resolution, so any reader transform maps back into it
// 1:1 and only fractional offsets resample.

/** Farther from the origin than any drawing reaches; the cull rect of a backdrop recording. */
private const val FAR_CULL: Float = 1e9f

/** The cull rect given to every backdrop recording: unbounded, the crop is applied at raster time. */
private val UNBOUNDED_CULL: SkiaRect = SkiaRect.makeLTRB(l = -FAR_CULL, t = -FAR_CULL, r = FAR_CULL, b = FAR_CULL)

internal actual fun platformBackdropRecorder(): BackdropRecorder? = SkikoBackdropRecorder

/** The Skiko backdrop recorder: one prefix raster per reader, cropped in the root's local space. */
private object SkikoBackdropRecorder : BackdropRecorder {
    override fun recordBackdrop(
        outer: DrawScope,
        request: BackdropRequest,
        drawPrefix: DrawScope.() -> Unit,
    ): BackdropBinding {
        // Re-draw the root's prefix into a picture, pre-applying the root's
        // base transform so the re-draw's device matrices match the live walk
        // exactly. Finishing the recording closes any layer still open at the
        // cutoff, so the picture holds exactly what the root drew before the
        // reader.
        val recorder = PictureRecorder()
        val canvas = recorder.beginRecording(bounds = UNBOUNDED_CULL)
        canvas.setMatrix(matrix = request.baseTransform.toMatrix33())
        CanvasDrawScope().draw(
            density = outer,
            layoutDirection = outer.layoutDirection,
            canvas = canvas.asComposeCanvas(),
            size = outer.size,
        ) {
            drawPrefix(this)
        }
        val picture = recorder.finishRecordingAsPicture()
        try {
            return rasterizeBackdrop(picture = picture, request = request)
        } finally {
            picture.close()
        }
    }
}

/**
 * Rasterize [picture] (device space) into an image covering [BackdropRequest.deviceBounds]
 * (the crop's device bounds, already clamped to the drawing surface and the pixel budget by
 * the walk), clipped to the crop, and bind it as a shader that maps image pixels into the
 * reader's layer space, so `backdrop.eval(p)` samples the same place `content.eval(p)` does.
 * Clipping at raster time (not during the re-draw) keeps filter bleed from outside the crop
 * reaching into it, as live rendering does. DECAL keeps everything outside the raster
 * transparent.
 */
private fun rasterizeBackdrop(
    picture: Picture,
    request: BackdropRequest,
): BackdropBinding {
    val deviceCrop = request.deviceBounds
    val originX = floor(x = deviceCrop.x).toInt()
    val originY = floor(x = deviceCrop.y).toInt()
    val width = ceil(x = deviceCrop.right).toInt() - originX
    val height = ceil(x = deviceCrop.bottom).toInt() - originY
    // Bitmap pixel (0, 0) is device (originX, originY).
    val deviceToBitmap = Affine.translate(tx = -originX.toFloat(), ty = -originY.toFloat())
    val bitmap = ImageBitmap(width = width, height = height, config = ImageBitmapConfig.Argb8888)
    val canvas = Canvas(image = bitmap)
    try {
        val raster = canvas.skiaCanvas
        raster.setMatrix(matrix = (deviceToBitmap * request.cropTransform).toMatrix33())
        raster.clipRect(r = request.crop.toSkiaRect())
        raster.setMatrix(matrix = deviceToBitmap.toMatrix33())
        raster.drawPicture(picture = picture)
    } finally {
        canvas.release()
    }
    // Immutable: the image shares the pixels instead of copying them.
    val image = bitmap.asSkiaBitmap().setImmutable().use { Image.makeFromBitmap(bitmap = it) }
    // Image pixel (i, j) is device (originX + i, originY + j), so the matrix
    // into the reader's layer space first moves by the raster origin.
    val localMatrix = request.pictureToReader * Affine.translate(tx = originX.toFloat(), ty = originY.toFloat())
    val shader =
        image.use {
            it.makeShader(
                tmx = FilterTileMode.DECAL,
                tmy = FilterTileMode.DECAL,
                sampling = SamplingMode.LINEAR,
                localMatrix = localMatrix.toMatrix33(),
            )
        }
    // The filter's output crop is the crop region re-expressed in the reader's
    // layer space, the space the runtime shader evaluates its children in.
    val outputCrop = request.pictureToReader.apply(r = deviceCrop)
    val cropIRect =
        IRect.makeLTRB(
            l = floor(x = outputCrop.x).toInt(),
            t = floor(x = outputCrop.y).toInt(),
            r = ceil(x = outputCrop.right).toInt(),
            b = ceil(x = outputCrop.bottom).toInt(),
        )
    // Each factory keeps its own reference to its input, so this side's
    // references close as soon as the next filter holds them.
    return shader.use { bound ->
        BackdropBinding(filter = ImageFilter.makeShader(shader = bound, crop = cropIRect))
    }
}

/** The Skiko backdrop binding: the image filter a reader binds as its `backdrop` child. */
internal actual class BackdropBinding(
    internal val filter: ImageFilter,
) {
    public actual fun close() {
        filter.close()
    }
}

/** This rect as a Skia rect. */
private fun Rect.toSkiaRect(): SkiaRect = SkiaRect.makeLTRB(l = x, t = y, r = x + width, b = y + height)
