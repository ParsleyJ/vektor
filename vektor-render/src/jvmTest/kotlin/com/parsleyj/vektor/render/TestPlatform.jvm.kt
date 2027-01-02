package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer

internal actual suspend fun awaitSkiaRuntime() {
    // Linked into the test binary: nothing to wait for.
}

internal actual fun testTextMeasurer(): TextMeasurer? = platformTextMeasurer()
