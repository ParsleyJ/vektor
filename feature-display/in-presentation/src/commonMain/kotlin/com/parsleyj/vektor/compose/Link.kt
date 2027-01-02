package com.parsleyj.vektor.compose

import androidx.compose.runtime.Immutable
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.TextLike

/**
 * One activatable `<a>` region resolved from the projected tree
 * (the hyperlink [href] plus the placement needed to lay a
 * click-catching overlay over it).
 *
 * [bounds] is the node-local AABB the region occupies — exact geometry for
 * a container anchor ([Container.href]), or the enclosing `<text>`
 * element's generous, glyph-less estimate ([TextLike.localBounds]) for an
 * inline anchor ([com.parsleyj.vektor.scene.projection.ResolvedTextRun.href]).
 * Text hit-testing is therefore coarser than shape hit-testing today: core
 * cannot measure glyphs, so a `<text>` with only PART of its content
 * wrapped in an inline `<a>` reports the WHOLE element's bounds as the
 * activatable region, not just the linked run's glyphs. Inside [bounds] a
 * tap activates the link only on the estimated box of the text's letters,
 * where the text is hit
 * ([hitTest][com.parsleyj.vektor.feature.display.domain.hitTest]). Per-run/per-glyph
 * precision is a known follow-up (a render-side re-measurement, mirroring
 * how [TextLike]'s own bounds are documented as re-measurable at draw
 * time), not addressed here.
 *
 * [ctm] is the ABSOLUTE transform (fit · ancestors · node-local) mapping
 * [bounds] into canvas pixels.
 *
 * @property href the hyperlink target, after `xlink:href` fallback.
 * @property bounds the node-local AABB that holds the activation region.
 * @property ctm the absolute transform placing [bounds] in canvas space.
 */
@Immutable
public data class LinkActivation(
    val href: String,
    val bounds: Rect,
    val ctm: Affine,
)
