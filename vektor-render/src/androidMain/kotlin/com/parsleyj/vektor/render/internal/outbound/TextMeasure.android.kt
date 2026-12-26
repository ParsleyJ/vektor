package com.parsleyj.vektor.render.internal.outbound

import android.os.Build
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer

// Android's font-family resolver needs a Context; a headless library
// entry point has none. The Vektor composable supplies
// rememberTextMeasurer() instead, so only headless rasterize skips
// text on this target (with an issue reported).
internal actual fun platformTextMeasurer(): TextMeasurer? = null

internal actual val platformTextStyle: PlatformTextStyle? = null

// Font heights are whole pixels here, and the glyphs are painted on the baseline the layout reports.
internal actual fun lineTop(selection: Rect): Float = 0f

internal actual fun halfLineGap(emptyText: () -> TextLayoutResult): Float = 0f

internal actual val spacingPlace: SpacingPlace =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        SpacingPlace.INSIDE_LINE
    } else {
        SpacingPlace.AROUND_LETTERS
    }
