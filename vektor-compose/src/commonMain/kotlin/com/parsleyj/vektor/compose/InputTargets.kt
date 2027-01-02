package com.parsleyj.vektor.compose

import androidx.compose.runtime.Immutable
import com.parsleyj.vektor.document.geometry.Point

/**
 * A tap on a template element listed in `Vektor`'s `inputTargets`.
 *
 * @property id the SVG id of the tapped element, as listed.
 * @property position where the tap went down, in template units (the document's user space).
 */
@Immutable
public data class InputTargetTap(
    val id: String,
    val position: Point,
)
