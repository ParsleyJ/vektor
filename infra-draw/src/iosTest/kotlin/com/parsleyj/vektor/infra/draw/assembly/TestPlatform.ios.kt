package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.TextMeasurer

internal actual suspend fun awaitSkiaRuntime() {
    // Linked into the test binary: nothing to wait for.
}

internal actual fun testTextMeasurer(): TextMeasurer? = platformTextMeasurer()
