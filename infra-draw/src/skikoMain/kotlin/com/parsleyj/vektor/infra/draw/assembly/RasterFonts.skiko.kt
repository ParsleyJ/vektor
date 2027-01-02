package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * Build the family with the face's own (upright, normal) weight and slant: Compose compares the
 * requested text weight/slant with those and synthesizes the missing bold or italic.
 */
public actual fun fontFamilyOf(
    identity: String,
    bytes: ByteArray,
    weight: FontWeight,
    style: FontStyle,
): FontFamily =
    FontFamily(
        Font(
            identity = identity,
            data = bytes,
        ),
    )
