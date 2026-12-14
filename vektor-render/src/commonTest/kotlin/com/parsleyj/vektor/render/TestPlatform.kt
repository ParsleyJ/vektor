package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer

/**
 * Suspends until the Skia runtime can back an offscreen `ImageBitmap`. JS and Wasm load it
 * asynchronously into the test page; JVM, iOS and Android have it from the start.
 */
internal expect suspend fun awaitSkiaRuntime()

/**
 * The measurer a headless test draws text with. Skiko targets return the rasterizer's own
 * default, so their draws match an omitted argument. Android's default is `null` (headless
 * draws skip text there), so its device tests build one from the instrumentation context.
 */
internal expect fun testTextMeasurer(): TextMeasurer?
