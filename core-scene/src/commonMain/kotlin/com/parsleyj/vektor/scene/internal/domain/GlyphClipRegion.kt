package com.parsleyj.vektor.scene.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Rect

/** There is no authored mask region: compositing takes place within the current canvas clip. */
@InternalVektorApi
public val GLYPH_CLIP_REGION: Rect =
    Rect(
        x = Float.NEGATIVE_INFINITY,
        y = Float.NEGATIVE_INFINITY,
        width = Float.POSITIVE_INFINITY,
        height = Float.POSITIVE_INFINITY,
    )
