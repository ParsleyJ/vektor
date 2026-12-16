package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.render.internal.di.RenderKoin
import org.jetbrains.skiko.wasm.onWasmReady
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal actual suspend fun awaitSkiaRuntime() {
    suspendCoroutine { continuation -> onWasmReady { continuation.resume(Unit) } }
}

internal actual fun testTextMeasurer(): TextMeasurer? = RenderKoin.headlessTextMeasurement.measurer()
