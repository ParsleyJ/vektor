package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.document.style.FontStyle as VektorFontStyle
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.fontFamilyOf

/** Adapts the public Compose-side [FontResolver] to the drawing module's [FontLookup]. */
internal fun FontResolver.asFontLookup(): FontLookup =
    FontLookup { family, weight, style -> resolve(family = family, weight = weight, style = style) }

/** Adapts the public Compose-free [RasterFontResolver] to the Compose-side [FontResolver]. */
internal fun RasterFontResolver.asComposeFontResolver(): FontResolver =
    FontResolver { family, weight, style ->
        val data =
            resolve(
                family = family,
                weight = com.parsleyj.vektor.FontWeight(weight = weight.weight),
                style = style.toVektorFontStyle(),
            )
        data?.let {
            fontFamilyOf(
                identity = it.identity,
                bytes = it.toByteArray(),
                weight = weight,
                style = style,
            )
        }
    }

/** Lower Compose's font slant to core's SVG `font-style` for the raster font resolver. */
internal fun FontStyle.toVektorFontStyle(): VektorFontStyle =
    if (this == FontStyle.Italic) {
        VektorFontStyle.ITALIC
    } else {
        VektorFontStyle.NORMAL
    }
