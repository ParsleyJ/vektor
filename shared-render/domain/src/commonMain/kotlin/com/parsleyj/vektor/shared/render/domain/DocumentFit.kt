package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.geometry.Affine

/** Undo a canvas fit where possible; singular fits cannot carry visible area. */
public fun inverseFit(fit: Affine): Affine =
    try {
        fit.inverse()
    } catch (_: ArithmeticException) {
        Affine.identity()
    }
