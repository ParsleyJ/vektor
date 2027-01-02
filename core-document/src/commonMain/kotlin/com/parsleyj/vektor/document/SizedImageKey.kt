package com.parsleyj.vektor.document

/**
 * A decoded-image [ImageRef.CustomKey] that knows the raster it holds, so cache
 * size accounting can count the pixels actually kept instead of the declared size.
 */
@InternalVektorApi
public interface SizedImageKey : ImageRef.CustomKey {
    /** Width of the decoded raster, in pixels. */
    public val pixelWidth: Int

    /** Height of the decoded raster, in pixels. */
    public val pixelHeight: Int
}
