package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

/**
 * Skia decode: `Image.makeFromEncoded` THROWS on undecodable bytes
 * (instead of returning null), so the failure path is exception-based
 * here and lowered to the `null` contract.
 */
internal actual fun decodeImageBytes(bytes: ByteArray): ImageBitmap? =
    try {
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    } catch (_: Exception) {
        null
    }
