package com.parsleyj.vektor.render.internal.outbound

import android.os.Build
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density

// Android's font-family resolver needs a Context; a headless library
// entry point has none. The Vektor composable supplies
// rememberTextMeasurer() instead, so only headless rasterize skips
// text on this target (with an issue reported).
internal actual fun platformTextMeasurer(): TextMeasurer? = null

internal actual val platformTextStyle: PlatformTextStyle? = null

// Font heights are whole pixels here, and the glyphs are painted on the baseline the layout reports.
internal actual fun lineTop(selection: Rect): Float = 0f

internal actual fun halfLineGap(emptyText: () -> TextLayoutResult): Float = 0f

private const val METRIC_FONT_SIZE = 300f
private const val MAX_METRIC_DENSITY = 100f

internal actual fun baselineMetricDensity(style: TextStyle): Density? {
    val size = style.fontSize.value
    return if (style.fontSize.isSp && size > 0f && size < METRIC_FONT_SIZE) {
        Density(density = (METRIC_FONT_SIZE / size).coerceAtMost(maximumValue = MAX_METRIC_DENSITY))
    } else {
        null
    }
}

internal actual val spacingPlace: SpacingPlace =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        SpacingPlace.INSIDE_LINE
    } else {
        SpacingPlace.AROUND_LETTERS
    }
