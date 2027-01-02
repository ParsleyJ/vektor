package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import org.jetbrains.skiko.wasm.onWasmReady
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal actual suspend fun awaitSkiaRuntime() {
    suspendCoroutine { continuation -> onWasmReady { continuation.resume(Unit) } }
}

internal actual fun testTextMeasurer(): TextMeasurer? = platformTextMeasurer()
