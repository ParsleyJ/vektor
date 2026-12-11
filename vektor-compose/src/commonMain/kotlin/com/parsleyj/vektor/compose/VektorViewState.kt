package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The zoom and pan of one [Vektor], and the host's geometry queries for its template and slots.
 *
 * "Screen" means the [Vektor] composable's local pixels; convert to root or window coordinates
 * with your own `LayoutCoordinates`. "Template" means the document's root user space.
 *
 * Every query is computed on demand from snapshot state, so chrome that calls it in its own draw
 * or layout block stays in step with the slots frame for frame. A state serves one [Vektor] at a
 * time.
 */
@Stable
public class VektorViewState internal constructor() {
    /**
     * Zoom and pan applied after the content fit, in screen pixels; the identity by default.
     * [Vektor] reads it only in layout and draw, so changing it neither recomposes nor
     * re-projects the template.
     */
    public var viewTransform: Affine by mutableStateOf(Affine.identity())

    /** The content fit of the last layout; `null` before it. */
    internal var fit: Affine? by mutableStateOf(null)

    /** The slot splice the template draws, and the declared slots the queries look up. */
    internal val slotHost: SlotHostState = SlotHostState()

    /** Template to screen: [viewTransform] after the content fit. `null` before the first layout. */
    public val templateToScreen: Affine?
        get() = fit?.let { contentFit -> viewTransform * contentFit }

    /** [point] in template units mapped to screen pixels; `null` before the first layout. */
    public fun templateToScreen(point: Point): Point? = templateToScreen?.apply(point)

    /**
     * [point] in screen pixels mapped to template units; `null` before the first layout or while
     * the transform is singular.
     */
    public fun screenToTemplate(point: Point): Point? = templateToScreen?.let { transform -> pointerToDocument(point, transform) }

    /**
     * Slot box space (`0..box.width × 0..box.height`, user units) to screen, in floats with no
     * rounding: every ancestor transform, the fit and [viewTransform], then the box position,
     * rotation and scale of the slot declared with [key]. `null` if that slot was not placed by
     * the last layout (never declared, its anchor is missing, or it has no box).
     */
    public fun slotTransform(key: Any): Affine? = pose(key)?.boxToScreen

    /**
     * The axis-aligned screen bounds of the box of the slot declared with [key]; the exact quad is
     * [slotTransform] applied to the box corners. `null` when [slotTransform] is.
     */
    public fun slotBounds(key: Any): Rect? =
        pose(key)?.let { pose -> pose.boxToScreen.apply(Rect(0f, 0f, pose.geometry.box.width, pose.geometry.box.height)) }

    private fun pose(key: Any): SlotPose? {
        val screen = templateToScreen ?: return null
        val spliced = slotHost.published?.spliced ?: return null
        return slotHost.declared[key]?.let { entry -> slotPose(entry, spliced, screen) }
    }
}

/** A [VektorViewState] remembered across recompositions, with no zoom or pan. */
@Composable
public fun rememberVektorViewState(): VektorViewState = remember { VektorViewState() }

/** The zoom of [view]: the square root of its area scale, as the renderer measures a CTM's scale. */
internal fun viewZoom(view: Affine): Float = sqrt(abs(view.a * view.d - view.b * view.c))

/** Runs [block] with [view] applied on top of the current transform. */
internal inline fun DrawScope.withView(
    view: Affine,
    block: DrawScope.() -> Unit,
) {
    withTransform({ transform(view.toComposeMatrix()) }, block)
}

/** [this] as a Compose [Matrix]. */
internal fun Affine.toComposeMatrix(): Matrix =
    Matrix().apply {
        values[Matrix.ScaleX] = a
        values[Matrix.SkewY] = b
        values[Matrix.SkewX] = c
        values[Matrix.ScaleY] = d
        values[Matrix.TranslateX] = e
        values[Matrix.TranslateY] = f
    }

/**
 * Publishes into [viewState] the content fit of the size this node is measured at, so the
 * geometry queries know it before the first draw.
 */
internal fun Modifier.publishFit(
    viewState: VektorViewState,
    viewBox: Rect?,
    contentScale: ContentScale,
    alignment: Alignment,
): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        viewState.fit =
            composeContentFit(
                viewBox = viewBox,
                canvasSize = Size(placeable.width.toFloat(), placeable.height.toFloat()),
                contentScale = contentScale,
                alignment = alignment,
                layoutDirection = layoutDirection,
            )
        layout(placeable.width, placeable.height) {
            placeable.place(0, 0)
        }
    }
