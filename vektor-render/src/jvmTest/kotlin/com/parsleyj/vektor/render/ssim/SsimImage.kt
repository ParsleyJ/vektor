package com.parsleyj.vektor.render.ssim

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap

/**
 * SSIM between two color [ImageBitmap]s of the same dimensions.
 *
 * Converts both bitmaps to a single luma channel via Rec. 601
 * (Y = 0.299R + 0.587G + 0.114B), premultiplied by alpha so transparent
 * pixels contribute zero luma, then delegates to the [FloatArray] overload.
 *
 * Lives in `jvmTest` because [ImageBitmap] requires compose-ui-graphics,
 * which on JS/Wasm pulls in skiko at bundle time. The pure-Kotlin core in
 * commonTest stays JS/Wasm-portable.
 *
 * @throws IllegalArgumentException if the bitmaps differ in size or are
 * smaller than the SSIM window.
 */
fun ssim(
    a: ImageBitmap,
    b: ImageBitmap,
): Float {
    require(value = a.width == b.width && a.height == b.height) {
        "bitmap sizes differ: ${a.width}x${a.height} vs ${b.width}x${b.height}"
    }
    return ssim(lumaA = a.toLumaArray(), lumaB = b.toLumaArray(), width = a.width, height = a.height)
}

private fun ImageBitmap.toLumaArray(): FloatArray {
    val pixels = toPixelMap()
    val luma = FloatArray(size = width * height)
    var idx = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            val color = pixels[x, y]
            // Rec. 601 luma, premultiplied by alpha so transparent pixels contribute zero.
            luma[idx++] = (0.299f * color.red + 0.587f * color.green + 0.114f * color.blue) * color.alpha
        }
    }
    return luma
}
