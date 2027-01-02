package com.parsleyj.vektor.compose.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import kotlin.math.abs
import kotlin.math.sqrt

/** The zoom of [view]: the square root of its area scale, as the renderer measures a CTM's scale. */
internal fun viewZoom(view: Affine): Float = sqrt(x = abs(x = view.a * view.d - view.b * view.c))
