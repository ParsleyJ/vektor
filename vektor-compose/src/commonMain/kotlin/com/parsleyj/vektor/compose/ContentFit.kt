package com.parsleyj.vektor.compose

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect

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
): Affine =
    composeContentFit(
        viewBox = viewBox,
        canvasSize = canvasSize,
        contentScale = contentScale,
        alignment = alignment,
        layoutDirection = layoutDirection,
    )
