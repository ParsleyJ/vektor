package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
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
 * `remember(document) { VektorPipeline.renderTree(document) }`.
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
internal fun composeContentFit(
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
            srcSize = Size(viewBox.width, viewBox.height),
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
    val offset = alignment.align(scaledIntSize, canvasIntSize, layoutDirection)
    return Affine.translate(offset.x.toFloat(), offset.y.toFloat()) *
        Affine.scale(sf.scaleX, sf.scaleY) *
        Affine.translate(-viewBox.x, -viewBox.y)
}

/**
 * The affine that maps document user space into the pixels of a [Vektor] canvas of [canvasSize]: the same
 * fit [Vektor] draws with and inverts for [SvgPointerEvent.position], so an overlay drawn on top of the
 * canvas (selection boxes, handles, guides) lines up with the rendered document.
 *
 * Map a document point to canvas pixels with `documentToCanvas(...).apply(point)`; map a canvas pixel back
 * with `.inverse().apply(pixel)`. Pass the same [contentScale], [alignment] and layout direction the
 * [Vektor] uses, and the canvas size in pixels (for example from `DrawScope.size` or `onSizeChanged`).
 *
 * This is [VektorViewState.templateToScreen] without the view transform; with a zoom or pan, query the
 * view state instead.
 *
 * Gotchas:
 * - The fit follows [contentScale] and [alignment] only; the document's `preserveAspectRatio` is not
 *   consulted, exactly as [Vektor] does.
 * - A `null` [viewBox] (a document without one) gives the identity: one user unit per pixel.
 * - A zero-sized canvas gives a singular affine whose `inverse()` throws; check the size first.
 *
 * @param viewBox the root `viewBox` of the document, or `null` when it declares none.
 * @param canvasSize the canvas size in pixels.
 * @param contentScale how the viewBox is scaled into the canvas; [Vektor]'s default is [ContentScale.Fit].
 * @param alignment where the scaled viewBox sits in the canvas; [Vektor]'s default is [Alignment.Center].
 * @param layoutDirection the layout direction [alignment] resolves against.
 * @return the document-to-canvas affine.
 */
public fun documentToCanvas(
    viewBox: Rect?,
    canvasSize: Size,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): Affine = composeContentFit(viewBox, canvasSize, contentScale, alignment, layoutDirection)
