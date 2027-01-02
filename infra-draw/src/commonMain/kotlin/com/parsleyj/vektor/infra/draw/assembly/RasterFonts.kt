package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * Build the Compose [FontFamily] of one font face with [identity] and [bytes] for [weight] and
 * [style].
 *
 * Skiko targets construct Compose's byte-backed font directly. Android uses a `ByteBuffer`
 * font on API 29 and above and a temporary file below it.
 */
public expect fun fontFamilyOf(
    identity: String,
    bytes: ByteArray,
    weight: FontWeight,
    style: FontStyle,
): FontFamily
