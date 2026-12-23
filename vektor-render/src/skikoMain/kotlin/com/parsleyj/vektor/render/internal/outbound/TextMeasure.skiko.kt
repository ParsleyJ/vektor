package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

// One for the process: creating the fonts behind a measurer costs milliseconds.
// Threads may share it only because ComposeCanvasRenderer draws one text at a time.
private val sharedMeasurer: TextMeasurer? by lazy {
    runCatching {
        TextMeasurer(
            defaultFontFamilyResolver = createFontFamilyResolver(),
            defaultDensity = Density(1f),
            defaultLayoutDirection = LayoutDirection.Ltr,
        )
    }.getOrNull()
}

internal actual fun platformTextMeasurer(): TextMeasurer? = sharedMeasurer
