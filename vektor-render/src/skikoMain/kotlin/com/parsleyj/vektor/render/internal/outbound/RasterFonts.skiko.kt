package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.FontData

/**
 * Build the family with the face's own (upright, normal) weight and slant: Compose compares the
 * requested text weight/slant with those and synthesizes the missing bold or italic.
 */
internal actual fun fontFamilyOf(
    data: FontData,
    weight: FontWeight,
    style: FontStyle,
): FontFamily =
    FontFamily(
        Font(
            identity = data.identity,
            data = data.toByteArray(),
        ),
    )
