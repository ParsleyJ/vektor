package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.document.style.FontStyle as VektorFontStyle

/**
 * Build the Compose [FontFamily] of one [FontData] face for [weight] and [style].
 *
 * Skiko targets construct Compose's byte-backed font directly. Android uses a `ByteBuffer`
 * font on API 29 and above and a temporary file below it.
 */
internal expect fun fontFamilyOf(
    data: FontData,
    weight: FontWeight,
    style: FontStyle,
): FontFamily

/** Adapt a [RasterFontResolver] to the Compose-side [FontResolver] used by the drawing code. */
internal fun RasterFontResolver.asComposeFontResolver(): FontResolver =
    FontResolver { family, weight, style ->
        val data =
            resolve(
                family = family,
                weight = com.parsleyj.vektor.FontWeight(weight = weight.weight),
                style = style.toVektorFontStyle(),
            )
        data?.let { fontFamilyOf(data = it, weight = weight, style = style) }
    }

/** Lower Compose's font slant to core's SVG `font-style` for the raster font resolver. */
internal fun FontStyle.toVektorFontStyle(): VektorFontStyle =
    if (this == FontStyle.Italic) {
        VektorFontStyle.ITALIC
    } else {
        VektorFontStyle.NORMAL
    }
