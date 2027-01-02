package com.parsleyj.vektor.infra.draw.assembly

import androidx.compose.ui.graphics.Canvas
import com.parsleyj.vektor.document.geometry.Affine

/** The user space of this canvas at the moment to its pixels, as far as the canvas knows it. */
internal expect fun Canvas.deviceMatrix(): Affine

/** Whether effect layers record their content on a separate coordinate system. */
internal expect fun effectLayersChangeCoordinates(): Boolean
