package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.roundToInt

/**
 * Computes the viewBox-to-canvas fit affine for the Compose adapter, mapping
 * viewBox user-space coordinates into [canvasSize] pixel coordinates.
 *
 * Unlike its headless sibling (`headlessContentFit` in the render module's
 * `VektorRasterizer.kt`, which honours the document's own `preserveAspectRatio` via
 * `viewBoxFit`), the Compose adapter does **not** consult
 * `preserveAspectRatio`: fit is
 * driven entirely by the caller-supplied [contentScale] and [alignment], for
 * API parity with `androidx.compose.foundation.Image`. There is intentionally
 * no `ContentScale` → `PreserveAspectRatio` mapping table — the scale factor is
 * taken verbatim from [ContentScale.computeScaleFactor], which expresses the
 * three otherwise-inexpressible fits (`FillWidth` / `FillHeight` / `Inside`)
 * exactly.
 *
 * - A `null` [viewBox] returns [Affine.identity] — the renderable tree is already
 *   in the only meaningful coordinate space, so no fit is applied.
 * - Otherwise the returned affine is equivalent to:
 *   ```
 *   sf      = contentScale.computeScaleFactor(
 *                 srcSize = Size(viewBox.width, viewBox.height),
 *                 dstSize = canvasSize)
 *   scaled  = IntSize(viewBox.width * sf.scaleX, viewBox.height * sf.scaleY)   // rounded
 *   canvas  = IntSize(canvasSize.width, canvasSize.height)                     // rounded
 *   offset  = alignment.align(scaled, canvas, layoutDirection)
 *   fit     = translate(offset.x, offset.y)
 *               * scale(sf.scaleX, sf.scaleY)
 *               * translate(-viewBox.x, -viewBox.y)
 *   ```
 *   [ContentScale.computeScaleFactor] returns an independent `(scaleX, scaleY)`
 *   pair; non-uniform scales (`FillBounds`) are honoured by applying each axis
 *   separately.
 *
 * Pure function — no Compose state, no side effects. Recomputed per frame inside
 * the `Canvas` draw lambda; the cost is O(roots) affine math, so it is
 * deliberately not state-plumbed (resize triggers a redraw, not a
 * recomposition). The expensive projection is memoized upstream via
 * `remember(document) { ProjectAssembly.pipeline().renderTree(document) }`.
 *
 * @param viewBox The `viewBox` rect of the `<svg>` root in user space, or `null`
 *   when the document declares none.
 * @param canvasSize The target draw size in pixels (`DrawScope.size`).
 * @param contentScale Caller-chosen scaling policy (parity with `Image`).
 * @param alignment Caller-chosen anchor for the scaled content within the canvas.
 * @param layoutDirection The ambient layout direction, forwarded to
 *   [Alignment.align] so RTL anchoring resolves correctly.
 * @return An [Affine] mapping viewBox user-space points to canvas pixels.
 */
@InternalVektorApi
public fun composeContentFit(
    viewBox: Rect?,
    canvasSize: Size,
    contentScale: ContentScale,
    alignment: Alignment,
    layoutDirection: LayoutDirection,
): Affine {
    if (viewBox == null) {
        return Affine.identity()
    }
    val sf =
        contentScale.computeScaleFactor(
            srcSize = Size(width = viewBox.width, height = viewBox.height),
            dstSize = canvasSize,
        )
    val scaledIntSize =
        IntSize(
            width = (viewBox.width * sf.scaleX).roundToInt(),
            height = (viewBox.height * sf.scaleY).roundToInt(),
        )
    val canvasIntSize =
        IntSize(
            width = canvasSize.width.roundToInt(),
            height = canvasSize.height.roundToInt(),
        )
    val offset = alignment.align(size = scaledIntSize, space = canvasIntSize, layoutDirection = layoutDirection)
    return Affine.translate(tx = offset.x.toFloat(), ty = offset.y.toFloat()) *
        Affine.scale(sx = sf.scaleX, sy = sf.scaleY) *
        Affine.translate(tx = -viewBox.x, ty = -viewBox.y)
}
