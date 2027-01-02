package com.parsleyj.vektor.shared.render.inbound.facade

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.shared.render.domain.inverseFit as domainInverseFit

/** Undo a canvas fit where possible; singular fits cannot carry visible area. */
public fun inverseFit(fit: Affine): Affine = domainInverseFit(fit = fit)
