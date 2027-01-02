package com.parsleyj.vektor.raster

/**
 * Insets around the rendered content, in pixels.
 *
 * @property left distance from the left edge.
 * @property top distance from the top edge.
 * @property right distance from the right edge.
 * @property bottom distance from the bottom edge.
 */
public data class Insets(
    public val left: Float = 0f,
    public val top: Float = 0f,
    public val right: Float = 0f,
    public val bottom: Float = 0f,
) {
    /** Common insets. */
    public companion object {
        /** No inset on any edge. */
        public val ZERO: Insets = Insets()
    }
}
