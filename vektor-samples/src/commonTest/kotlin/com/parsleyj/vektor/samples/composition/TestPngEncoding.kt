package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.graphics.ImageBitmap

/** Encodes [bitmap] as PNG bytes for parity fixtures in the samples tests. */
internal expect fun encodePng(bitmap: ImageBitmap): ByteArray
