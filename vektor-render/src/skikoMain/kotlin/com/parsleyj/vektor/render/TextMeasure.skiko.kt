package com.parsleyj.vektor.render

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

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
