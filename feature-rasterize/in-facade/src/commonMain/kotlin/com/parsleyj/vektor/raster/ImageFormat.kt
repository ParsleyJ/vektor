package com.parsleyj.vektor.raster

/**
 * Output container for [encode] and the rasterize-to-bytes entries
 * ([VektorRasterizer.rasterizeTo], [VektorRasterizer.rasterizeToPng]).
 *
 * - [PNG] is lossless; the `quality` parameter is ignored.
 * - [WEBP] and [JPEG] are lossy; `quality` (0..100, default 100) trades
 *   output size for fidelity.
 *
 * Branched only by an exhaustive `when` in the per-platform `encodeImage`
 * `actual`s — adding a format breaks both branch sites at compile time.
 */
public enum class ImageFormat {
    /** Lossless PNG; the `quality` parameter is ignored. */
    PNG,

    /** Lossy WebP; `quality` (0..100) trades output size for fidelity. */
    WEBP,

    /** Lossy JPEG; `quality` (0..100) trades output size for fidelity. */
    JPEG,
}
