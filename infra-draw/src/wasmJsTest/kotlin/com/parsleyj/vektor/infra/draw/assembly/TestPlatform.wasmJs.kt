package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.TextMeasurer
import org.jetbrains.skiko.wasm.onWasmReady
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal actual suspend fun awaitSkiaRuntime() {
    suspendCoroutine { continuation -> onWasmReady { continuation.resume(Unit) } }
}

internal actual fun testTextMeasurer(): TextMeasurer? = platformTextMeasurer()
