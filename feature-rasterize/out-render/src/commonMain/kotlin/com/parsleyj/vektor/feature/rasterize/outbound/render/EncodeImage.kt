package com.parsleyj.vektor.feature.rasterize.outbound.render

import androidx.compose.ui.graphics.ImageBitmap

/** Highest encoder quality for lossy formats; the default for lossy encoding. */
public const val MAX_QUALITY: Int = 100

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
 */
public expect fun encodeImage(
    bitmap: ImageBitmap,
    format: RasterFormat,
    quality: Int,
): ByteArray
