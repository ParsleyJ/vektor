package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.TextMeasurer

/**
 * Suspends until the Skia runtime can back an offscreen `ImageBitmap`. JS and Wasm load it
 * asynchronously into the test page; JVM and iOS have it from the start.
 */
internal expect suspend fun awaitSkiaRuntime()

/**
 * The measurer a headless test draws text with. Skiko targets return the rasterizer's own
 * default, so their draws match an omitted argument.
 */
internal expect fun testTextMeasurer(): TextMeasurer?
