package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.render.internal.di.RenderKoin

internal actual suspend fun awaitSkiaRuntime() {
    // Linked into the test binary: nothing to wait for.
}

internal actual fun testTextMeasurer(): TextMeasurer? = RenderKoin.headlessTextMeasurement.measurer()
