package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType

/**
 * Draw [drawMaskedContent] modulated by the per-pixel coverage produced by
 * [drawMaskContent], clipped to [region].
 *
 * Coverage semantics per [maskType]:
 * - [MaskType.LUMINANCE]: coverage = `luma(color) × alpha` of the mask
 *   layer (SVG §16.6.3, ITU-R BT.709 coefficients). The masked element's
 *   alpha is multiplied by this value per pixel.
 * - [MaskType.ALPHA]: coverage = raw alpha of the mask layer; the mask
 *   content's color channels are ignored.
 *
 * Content drawn outside [region] contributes no coverage; [region] is in
 * the masked element's local coordinate space. A `null` region inherits the canvas clip.
 *
 * **Gotcha:** both [drawMaskContent] and [drawMaskedContent] MUST be
 * supplied as lambdas — the platform implementations record each into a
 * separate offscreen surface. Drawing to the scope directly before calling
 * this function produces incorrect output: the content would appear twice
 * (once unmasked, once masked).
 *
 * @see MaskSpec
 */
internal expect fun renderWithMask(
    scope: DrawScope,
    region: Rect?,
    maskType: MaskType,
    drawMaskContent: DrawScope.() -> Unit,
    drawMaskedContent: DrawScope.() -> Unit,
)
