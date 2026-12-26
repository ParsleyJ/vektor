package com.parsleyj.vektor.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal const val HARDWARE_PICTURE_SIDE: Int = 200

/** What the GPU makes of [draw], as a square bitmap that can be read. */
internal fun hardwarePicture(draw: (Canvas) -> Unit): Bitmap {
    val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
    val renderer = HardwareRenderer()
    ImageReader.newInstance(HARDWARE_PICTURE_SIDE, HARDWARE_PICTURE_SIDE, PixelFormat.RGBA_8888, 2, usage).use { reader ->
        try {
            val frameReady = CountDownLatch(1)
            reader.setOnImageAvailableListener({ frameReady.countDown() }, Handler(Looper.getMainLooper()))
            val node = RenderNode("picture")
            node.setPosition(0, 0, HARDWARE_PICTURE_SIDE, HARDWARE_PICTURE_SIDE)
            draw(node.beginRecording())
            node.endRecording()
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().syncAndDraw()
            assertTrue(frameReady.await(10, TimeUnit.SECONDS), "no frame")
            reader.acquireNextImage().let(::assertNotNull).use { image ->
                val buffer = image.hardwareBuffer.let(::assertNotNull)
                val picture = Bitmap.wrapHardwareBuffer(buffer, null).let(::assertNotNull)
                val isMutable = false
                return picture.copy(Bitmap.Config.ARGB_8888, isMutable)
            }
        } finally {
            renderer.destroy()
        }
    }
}
