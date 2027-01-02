package com.parsleyj.vektor.raster

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry

private const val TEST_DENSITY = 1f

internal actual suspend fun awaitSkiaRuntime() {
    // Android draws on the platform canvas: nothing to wait for.
}

internal actual fun testTextMeasurer(): TextMeasurer? =
    TextMeasurer(
        defaultFontFamilyResolver =
            createFontFamilyResolver(
                InstrumentationRegistry.getInstrumentation().targetContext,
            ),
        defaultDensity = Density(TEST_DENSITY),
        defaultLayoutDirection = LayoutDirection.Ltr,
    )
