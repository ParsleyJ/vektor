package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.geometry.Affine

/** Undo a canvas fit where possible; singular fits cannot carry visible area. */
internal fun inverseFit(fit: Affine): Affine =
    try {
        fit.inverse()
    } catch (_: ArithmeticException) {
        Affine.identity()
    }
