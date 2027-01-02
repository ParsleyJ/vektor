package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.parsleyj.vektor.compose.internal.domain.pointerToDocument
import com.parsleyj.vektor.compose.internal.inbound.SlotHostState
import com.parsleyj.vektor.compose.internal.inbound.SlotPose
import com.parsleyj.vektor.compose.internal.inbound.slotPose
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect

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
    public var viewTransform: Affine by mutableStateOf(value = Affine.identity())

    /** The content fit of the last layout; `null` before it. */
    internal var fit: Affine? by mutableStateOf(value = null)

    /** The slot splice the template draws, and the declared slots the queries look up. */
    internal val slotHost: SlotHostState = SlotHostState()

    /** Template to screen: [viewTransform] after the content fit. `null` before the first layout. */
    public val templateToScreen: Affine?
        get() = fit?.let { contentFit -> viewTransform * contentFit }

    /** [point] in template units mapped to screen pixels; `null` before the first layout. */
    public fun templateToScreen(point: Point): Point? = templateToScreen?.apply(p = point)

    /**
     * [point] in screen pixels mapped to template units; `null` before the first layout or while
     * the transform is singular.
     */
    public fun screenToTemplate(point: Point): Point? =
        templateToScreen?.let { transform -> pointerToDocument(pixel = point, fit = transform) }

    /**
     * Slot box space (`0..box.width × 0..box.height`, user units) to screen, in floats with no
     * rounding: every ancestor transform, the fit and [viewTransform], then the box position,
     * rotation and scale of the slot declared with [key]. `null` if that slot was not placed by
     * the last layout (never declared, its anchor is missing, it is under a transform without an
     * inverse, or it has no box).
     */
    public fun slotTransform(key: Any): Affine? = pose(key = key)?.boxToScreen

    /**
     * The axis-aligned screen bounds of the box of the slot declared with [key]; the exact quad is
     * [slotTransform] applied to the box corners. `null` when [slotTransform] is.
     */
    public fun slotBounds(key: Any): Rect? =
        pose(key = key)?.let { pose ->
            pose.boxToScreen.apply(
                r = Rect(x = 0f, y = 0f, width = pose.geometry.box.width, height = pose.geometry.box.height),
            )
        }

    private fun pose(key: Any): SlotPose? {
        val screen = templateToScreen ?: return null
        val spliced = slotHost.published?.spliced ?: return null
        return slotHost.declared[key]?.let { entry ->
            slotPose(entry = entry, spliced = spliced, templateToScreen = screen)
        }
    }
}

/** A [VektorViewState] remembered across recompositions, with no zoom or pan. */
@Composable
public fun rememberVektorViewState(): VektorViewState = remember { VektorViewState() }
