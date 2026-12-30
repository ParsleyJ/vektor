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
import com.parsleyj.vektor.core.geometry.Affine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

private const val PREFIX_NODE_NAME: String = "vektor-backdrop-prefix"
private const val SNAPSHOT_NODE_NAME: String = "vektor-backdrop-snapshot"
private const val SNAPSHOT_THREAD_NAME: String = "vektor-backdrop"
private const val SNAPSHOT_TIMEOUT_SECONDS: Long = 10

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
        return recordHardwareBackdrop(outer, request, drawPrefix)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun recordHardwareBackdrop(
    outer: DrawScope,
    request: BackdropRequest,
    drawPrefix: DrawScope.() -> Unit,
): BackdropBinding? {
    val bounds = backdropPixelBounds(request.deviceBounds)
    val originX = bounds.left
    val originY = bounds.top
    val width = bounds.width
    val height = bounds.height
    val prefix = RenderNode(PREFIX_NODE_NAME)
    prefix.setPosition(0, 0, ceil(outer.size.width).toInt(), ceil(outer.size.height).toInt())
    val clipPrefixToBounds = false
    prefix.setClipToBounds(clipPrefixToBounds)
    val prefixCanvas = prefix.beginRecording()
    try {
        prefixCanvas.setMatrix(request.baseTransform.toAndroidMatrix())
        CanvasDrawScope().draw(outer, outer.layoutDirection, Canvas(prefixCanvas), outer.size) {
            drawPrefix(this)
        }
    } finally {
        prefix.endRecording()
    }
    val snapshot = RenderNode(SNAPSHOT_NODE_NAME)
    snapshot.setPosition(0, 0, width, height)
    val canvas = snapshot.beginRecording()
    try {
        val deviceToBitmap = Affine.translate(-originX.toFloat(), -originY.toFloat())
        canvas.setMatrix((deviceToBitmap * request.cropTransform).toAndroidMatrix())
        canvas.clipRect(request.crop.x, request.crop.y, request.crop.right, request.crop.bottom)
        canvas.setMatrix(deviceToBitmap.toAndroidMatrix())
        canvas.drawRenderNode(prefix)
    } finally {
        snapshot.endRecording()
    }
    val bitmap = renderSnapshot(snapshot, width, height) ?: return null
    val shader = BitmapShader(bitmap, Shader.TileMode.DECAL, Shader.TileMode.DECAL)
    shader.setLocalMatrix(
        (request.pictureToReader * Affine.translate(originX.toFloat(), originY.toFloat())).toAndroidMatrix(),
    )
    return BackdropBinding(shader, bitmap)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun renderSnapshot(node: RenderNode, width: Int, height: Int): Bitmap? {
    val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
    val renderer = HardwareRenderer()
    val thread = HandlerThread(SNAPSHOT_THREAD_NAME)
    thread.start()
    try {
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2, usage).use { reader ->
            val ready = CountDownLatch(1)
            reader.setOnImageAvailableListener({ ready.countDown() }, Handler(thread.looper))
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().syncAndDraw()
            if (!ready.await(SNAPSHOT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return null
            }
            val image = reader.acquireNextImage() ?: return null
            image.use {
                val buffer = image.hardwareBuffer ?: return null
                buffer.use {
                    return Bitmap.wrapHardwareBuffer(buffer, null)
                }
            }
        }
    } finally {
        renderer.destroy()
        thread.quitSafely()
    }
}

private fun Affine.toAndroidMatrix(): Matrix =
    Matrix().apply {
        setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f))
    }

/** A reader's hardware bitmap and its shader. */
internal actual class BackdropBinding(
    internal val shader: BitmapShader,
    private val bitmap: Bitmap,
) {
    public actual fun close() {
        bitmap.recycle()
    }
}
