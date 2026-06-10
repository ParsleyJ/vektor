package com.parsleyj.vektor.internal

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Encode [bitmap] as PNG bytes.
 *
 * `actual`s live in the per-target source sets:
 * * `skikoMain` (shared by JVM, iOS, JS, WASM) goes through Skiko's
 *   `Image.makeFromBitmap(...).encodeToData(PNG)`.
 * * `androidMain` uses `Bitmap.compress(PNG, 100, ...)` to avoid the
 *   Bitmap → Skia round-trip Compose MP itself warns against.
 *
 * Internal to `:vektor-render` — consumers reach this only through
 * the public `rasterizeToPng` entry.
 */
internal expect fun encodePng(bitmap: ImageBitmap): ByteArray
