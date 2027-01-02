package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect

/** The zoom level a viewer starts at and returns to: the whole square viewBox. */
internal const val PAN_ZOOM_MIN_ZOOM: Float = 1f

/** The deepest zoom the viewer allows, so the viewBox never shrinks below a readable region. */
internal const val PAN_ZOOM_MAX_ZOOM: Float = 8f

/** Most pointers tracked at once; a third pointer is ignored until one of the first two lifts. */
internal const val PAN_ZOOM_MAX_POINTERS: Int = 2

/** A wheel delta of one unit multiplies the zoom by `1 - delta * this`, before the clamp below. */
internal const val WHEEL_ZOOM_PER_UNIT: Float = 0.002f

/** Smallest factor one wheel event may apply, so a single large scroll cannot jump the zoom. */
internal const val WHEEL_FACTOR_MIN: Float = 0.5f

/** Largest factor one wheel event may apply. */
internal const val WHEEL_FACTOR_MAX: Float = 2f

/**
 * The viewer's state: the root viewBox the render shows and the last known position of each
 * pressed pointer. Every position in [pointers] is in the coordinates of [viewBox], so a change of
 * viewBox carries them across with [moveView] and the next event's deltas stay correct.
 */
internal data class PanZoomState(
    val viewBox: Rect,
    val pointers: Map<Long, Point>,
)

/** The unzoomed state: the full square viewBox and no pressed pointers. */
internal fun initialPanZoomState(): PanZoomState = PanZoomState(viewBox = fullViewBox(), pointers = emptyMap())

/** The square viewBox that shows the whole document. */
internal fun fullViewBox(): Rect = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE)

/** Zoom of [viewBox] relative to the full document: 1 when it is the full square, 2 when half as wide. */
internal fun zoomOf(viewBox: Rect): Float = REACTIVE_VIEWBOX_SIZE / viewBox.width

/**
 * The same document point seen in another viewBox: [point] keeps its place on the screen, so it is
 * scaled and offset from [from] onto [to]. Both viewBoxes are square, so one scale serves both axes.
 */
internal fun remapPoint(
    point: Point,
    from: Rect,
    to: Rect,
): Point {
    val scale = to.width / from.width
    return Point(x = to.x + (point.x - from.x) * scale, y = to.y + (point.y - from.y) * scale)
}

/**
 * [view] moved by [delta] in document units. Content follows the pointer, so the origin moves
 * against the delta: a pointer that moves right by 5 pulls the content right by 5.
 */
internal fun panView(
    view: Rect,
    delta: Point,
): Rect = view.copy(x = view.x - delta.x, y = view.y - delta.y)

/**
 * [view] scaled by `1 / factor` about [pivot]. The document point under [pivot] is the same before
 * and after, so the spot a user zooms around stays put.
 */
internal fun zoomView(
    view: Rect,
    pivot: Point,
    factor: Float,
): Rect =
    Rect(
        x = pivot.x - (pivot.x - view.x) / factor,
        y = pivot.y - (pivot.y - view.y) / factor,
        width = view.width / factor,
        height = view.height / factor,
    )

/** The state with its viewBox replaced by [view], carrying the stored pointer positions across. */
internal fun PanZoomState.moveView(view: Rect): PanZoomState =
    copy(
        viewBox = view,
        pointers =
            pointers.mapValues { entry ->
                remapPoint(point = entry.value, from = viewBox, to = view)
            },
    )

/**
 * Zooms by [factor] about [pivot] (a document point), clamped to the zoom limits. A factor that would
 * cross a limit is cut down to the limit, so repeated wheel events stop at it.
 */
internal fun PanZoomState.zoomAround(
    pivot: Point,
    factor: Float,
): PanZoomState {
    val current = zoomOf(viewBox = viewBox)
    val target = (current * factor).coerceIn(minimumValue = PAN_ZOOM_MIN_ZOOM, maximumValue = PAN_ZOOM_MAX_ZOOM)
    return moveView(view = zoomView(view = viewBox, pivot = pivot, factor = target / current))
}
