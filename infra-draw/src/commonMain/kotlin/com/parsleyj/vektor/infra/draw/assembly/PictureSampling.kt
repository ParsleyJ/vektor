package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope

/** Use mipmaps once both drawn axes are at most half-size. */
internal const val MIPMAP_SCALE_LIMIT: Float = 0.5f

/** Holds the platform sampling resources for one decoded picture. */
internal expect class PictureSampling(
    bitmap: ImageBitmap,
) {
    internal fun draw(scope: DrawScope)
}
