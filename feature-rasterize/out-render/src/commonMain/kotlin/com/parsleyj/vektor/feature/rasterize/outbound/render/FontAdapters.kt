package com.parsleyj.vektor.feature.rasterize.outbound.render

import androidx.compose.ui.text.font.FontStyle
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.fontFamilyOf

/** One font face returned by a caller's resolver. */
public class FontFaceData(
    public val identity: String,
    public val bytes: ByteArray,
)

/**
 * Adapt a Compose-free resolver callback to the drawing module's [FontLookup].
 * The callback receives the family, the numeric weight and whether the face is italic.
 */
public fun fontLookupOf(
    resolve: (family: String, weight: Int, italic: Boolean) -> FontFaceData?,
): FontLookup =
    FontLookup { family, weight, style ->
        resolve(family, weight.weight, style == FontStyle.Italic)?.let { face ->
            fontFamilyOf(
                identity = face.identity,
                bytes = face.bytes,
                weight = weight,
                style = style,
            )
        }
    }
