package com.parsleyj.vektor.render.internal.domain

private const val QUARTER_TURN: Int = 90
private const val HALF_TURN: Int = 180
private const val THREE_QUARTER_TURN: Int = 270

/** The first EXIF orientation that turns the picture; 1 is upright. */
private const val FIRST_TURNED_ORIENTATION: Int = 2

/** The turns of the EXIF orientations 2 to 8, in order. */
private val orientationTurns: List<ImageTurn> =
    listOf(
        ImageTurn(isMirrored = true, clockwiseDegrees = 0),
        ImageTurn(isMirrored = false, clockwiseDegrees = HALF_TURN),
        ImageTurn(isMirrored = true, clockwiseDegrees = HALF_TURN),
        ImageTurn(isMirrored = true, clockwiseDegrees = THREE_QUARTER_TURN),
        ImageTurn(isMirrored = false, clockwiseDegrees = QUARTER_TURN),
        ImageTurn(isMirrored = true, clockwiseDegrees = QUARTER_TURN),
        ImageTurn(isMirrored = false, clockwiseDegrees = THREE_QUARTER_TURN),
    )

/**
 * How a stored picture must be turned before it is shown: mirrored left to right first, when
 * [isMirrored], then rotated by [clockwiseDegrees].
 */
internal data class ImageTurn(
    val isMirrored: Boolean,
    val clockwiseDegrees: Int,
) {
    internal val swapsWidthAndHeight: Boolean
        get() = clockwiseDegrees == QUARTER_TURN || clockwiseDegrees == THREE_QUARTER_TURN
}

/**
 * The turn that the EXIF [orientation] of a picture asks for, or `null` when it is shown as
 * stored: for orientation 1 and for any value that EXIF does not define.
 */
internal fun imageTurnFor(orientation: Int): ImageTurn? =
    orientationTurns.getOrNull(
        index =
            orientation - FIRST_TURNED_ORIENTATION,
    )
