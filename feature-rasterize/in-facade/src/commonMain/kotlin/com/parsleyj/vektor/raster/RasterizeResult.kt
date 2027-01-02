package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.SvgIssue

/**
 * The outcome of a rasterization call: the produced image and every diagnostic emitted while
 * making it.
 *
 * @property bitmap the rendered raster.
 * @property issues an immutable snapshot of the diagnostics emitted during the
 *   render, in emission order.
 */
public data class RasterizeResult(
    public val bitmap: RasterImage,
    public val issues: List<SvgIssue>,
)
