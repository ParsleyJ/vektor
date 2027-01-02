package com.parsleyj.vektor.raster

import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.infra.draw.assembly.platformTextMeasurer
import org.jetbrains.skiko.wasm.onWasmReady
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal actual suspend fun awaitSkiaRuntime() {
    suspendCoroutine { continuation -> onWasmReady { continuation.resume(Unit) } }
}

internal actual fun testTextMeasurer(): TextMeasurer? = platformTextMeasurer()
