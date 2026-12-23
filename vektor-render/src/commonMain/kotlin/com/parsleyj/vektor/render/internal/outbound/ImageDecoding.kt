package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.render.ComposeCanvasRenderer
import com.parsleyj.vektor.render.DefaultImageDecoder

/**
 * The built-in renderer's own [ImageRef.CustomKey], minted by
 * [DefaultImageDecoder] (D18): the decoded bitmap rides inside it, and
 * [ComposeCanvasRenderer] pulls it back out at draw time — it is the one
 * `CustomKey` the renderer recognises and draws. Core never sees the type.
 */
internal class BitmapKey(
    internal val bitmap: ImageBitmap,
) : ImageRef.CustomKey

/** Platform codec hook for [DefaultImageDecoder]; `null` = undecodable. */
internal expect fun decodeImageBytes(bytes: ByteArray): ImageBitmap?
