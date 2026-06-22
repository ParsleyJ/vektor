package com.parsleyj.vektor.render.internal

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.ImageFormat

/**
 * Encode [bitmap] to [format] bytes. [quality] (0..100) applies to the
 * lossy formats (WEBP, JPEG) and is ignored for PNG (lossless).
 *
 * `actual`s live in the per-target source sets:
 * * `skikoMain` (shared by JVM, iOS, JS, WASM) goes through Skiko's
 *   `Image.makeFromBitmap(...).encodeToData(format, quality)`.
 * * `androidMain` uses `Bitmap.compress(format, quality, ...)` to avoid the
 *   Bitmap → Skia round-trip Compose MP itself warns against.
 *
 * On a target that cannot produce bytes for a format the `actual` fails
 * loud with an actionable message rather than silently falling back to PNG.
 *
 * Internal to `:vektor-render` — consumers reach this only through the
 * public [com.parsleyj.vektor.encode] / [com.parsleyj.vektor.rasterizeTo] /
 * [com.parsleyj.vektor.rasterizeToPng] entries, which validate `quality`.
 */
internal expect fun encodeImage(
    bitmap: ImageBitmap,
    format: ImageFormat,
    quality: Int,
): ByteArray
