package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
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
            cacheSize = KEPT_TEXT_LAYOUTS,
        )
    }.getOrNull()
}

internal actual fun platformTextMeasurer(): TextMeasurer? = sharedMeasurer

// The engine rounds a line's height to a whole unit and moves the reported baseline and the boxes of
// the letters by the difference, but not the glyphs.
internal actual fun lineTop(selection: Rect): Float = selection.top

// The reported baseline has the whole line gap above it, but the glyphs are painted with half of it
// above. An empty text's cursor is as high as the font, so it begins below the other half. A
// negative line gap has no effect on a line with letters.
internal actual fun halfLineGap(emptyText: () -> TextLayoutResult): Float = emptyText().getCursorRect(0).top.coerceAtLeast(0f)

internal actual fun baselineMetricDensity(style: TextStyle): Density? = null

internal actual val spacingPlace: SpacingPlace = SpacingPlace.AFTER_LETTERS

// Compose hints more on macOS, iOS and Windows. In a browser on those systems that rounds every
// glyph's advance to a whole unit. These are its settings for Linux, where advances are exact.
@OptIn(ExperimentalTextApi::class)
internal actual val platformTextStyle: PlatformTextStyle? =
    PlatformTextStyle(
        spanStyle = null,
        paragraphStyle =
            PlatformParagraphStyle(
                FontRasterizationSettings(
                    smoothing = FontSmoothing.AntiAlias,
                    hinting = FontHinting.Slight,
                    subpixelPositioning = true,
                    autoHintingForced = false,
                ),
            ),
    )
