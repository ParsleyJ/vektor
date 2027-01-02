package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

private const val PREFIX_NODE_NAME: String = "vektor-backdrop-prefix"
private const val SNAPSHOT_NODE_NAME: String = "vektor-backdrop-snapshot"
private const val SNAPSHOT_THREAD_NAME: String = "vektor-backdrop"
private const val SNAPSHOT_TIMEOUT_SECONDS: Long = 1
private const val SNAPSHOT_MAX_IMAGES: Int = 2

internal actual fun platformBackdropRecorder(): BackdropRecorder? = AndroidBackdropRecorder

/** Re-draws a root's prefix on hardware so nested effects remain available. */
private object AndroidBackdropRecorder : BackdropRecorder {
    override fun recordBackdrop(
        outer: DrawScope,
        request: BackdropRequest,
        drawPrefix: DrawScope.() -> Unit,
    ): BackdropBinding? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            !outer.drawContext.canvas.nativeCanvas.isHardwareAccelerated
        ) {
            return null
        }
        return recordHardwareBackdrop(outer = outer, request = request, drawPrefix = drawPrefix)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun recordHardwareBackdrop(
    outer: DrawScope,
    request: BackdropRequest,
    drawPrefix: DrawScope.() -> Unit,
): BackdropBinding? {
    val bounds = backdropPixelBounds(bounds = request.deviceBounds)
    val originX = bounds.left
    val originY = bounds.top
    val width = bounds.width
    val height = bounds.height
    val prefix = RenderNode(PREFIX_NODE_NAME)
    prefix.setPosition(0, 0, ceil(x = outer.size.width).toInt(), ceil(x = outer.size.height).toInt())
    val clipPrefixToBounds = false
    prefix.setClipToBounds(clipPrefixToBounds)
    val prefixCanvas = prefix.beginRecording()
    try {
        prefixCanvas.setMatrix(request.baseTransform.toAndroidMatrix())
        CanvasDrawScope().draw(
            density = outer,
            layoutDirection = outer.layoutDirection,
            canvas = Canvas(c = prefixCanvas),
            size = outer.size,
        ) {
            drawPrefix(this)
        }
    } finally {
        prefix.endRecording()
    }
    val snapshot = RenderNode(SNAPSHOT_NODE_NAME)
    snapshot.setPosition(0, 0, width, height)
    val canvas = snapshot.beginRecording()
    try {
        val deviceToBitmap = Affine.translate(tx = -originX.toFloat(), ty = -originY.toFloat())
        canvas.setMatrix((deviceToBitmap * request.cropTransform).toAndroidMatrix())
        canvas.clipRect(request.crop.x, request.crop.y, request.crop.right, request.crop.bottom)
        canvas.setMatrix(deviceToBitmap.toAndroidMatrix())
        canvas.drawRenderNode(prefix)
    } finally {
        snapshot.endRecording()
    }
    val bitmap = renderSnapshot(node = snapshot, width = width, height = height)
    if (bitmap == null) {
        request.onIssue(
            SvgIssue(
                severity = Severity.Warning,
                message = "backdrop snapshot failed; it reads transparent",
                source = null,
            ),
        )
        return null
    }
    val bitmapToReader = request.pictureToReader * Affine.translate(tx = originX.toFloat(), ty = originY.toFloat())
    return BackdropBinding(bitmap = bitmap, bitmapToReader = bitmapToReader)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun renderSnapshot(
    node: RenderNode,
    width: Int,
    height: Int,
): Bitmap? {
    val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
    // ponytail: setup runs per reader per frame; one renderer per view removes that ceiling.
    val renderer = HardwareRenderer()
    val thread = HandlerThread(SNAPSHOT_THREAD_NAME)
    thread.start()
    try {
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, SNAPSHOT_MAX_IMAGES, usage).use { reader ->
            val ready = CountDownLatch(1)
            reader.setOnImageAvailableListener({ ready.countDown() }, Handler(thread.looper))
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().syncAndDraw()
            if (!ready.await(SNAPSHOT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return null
            }
            return snapshotBitmap(reader = reader)
        }
    } finally {
        renderer.destroy()
        thread.quitSafely()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun snapshotBitmap(reader: ImageReader): Bitmap? =
    reader.acquireNextImage()?.use { image ->
        image.hardwareBuffer?.use { buffer -> Bitmap.wrapHardwareBuffer(buffer, null) }
    }

private fun Affine.toAndroidMatrix(): Matrix =
    Matrix().apply {
        setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f))
    }

/** A reader's hardware bitmap and its shader. */
internal actual class BackdropBinding(
    private val bitmap: Bitmap,
    private val bitmapToReader: Affine,
) {
    /** Binds the bitmap in the shader layer's pixel coordinates. */
    internal fun shaderForLayer(userToLayer: Affine): BitmapShader =
        BitmapShader(bitmap, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply {
            setLocalMatrix((userToLayer * bitmapToReader).toAndroidMatrix())
        }

    public actual fun close() {
        bitmap.recycle()
    }
}
