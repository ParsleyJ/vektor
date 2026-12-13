package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgDocument

/** Parses the markup of an SVG payload referenced by `<image>`. */
internal fun interface NestedSvgParser {
    /** Parse [text], reporting any parser failure as [NestedParse.Unparseable]. */
    public suspend fun parse(text: String): NestedParse
}

/** The outcome of one [NestedSvgParser.parse]. */
internal sealed class NestedParse {
    /** The markup parsed into [doc]. */
    internal class Parsed(
        internal val doc: SvgDocument,
    ) : NestedParse()

    /** The parser rejected the markup. */
    internal data object Unparseable : NestedParse()
}

/** Pixel dimensions of an off-screen raster, each at least one pixel. */
internal data class PixelSize(
    public val width: Int,
    public val height: Int,
)

/** Rasterizes a nested SVG document off-screen. The returned key stays owned by the backend that minted it. */
internal fun interface NestedSvgRasterizer {
    /**
     * Rasterize [doc] at [size]. Images inside [doc] decode with [seen] as
     * their recursion guard: the content hashes of every SVG payload being
     * decoded up the chain, this one included.
     */
    public suspend fun rasterize(
        doc: SvgDocument,
        size: PixelSize,
        seen: Set<Int>,
    ): ImageRef.Key
}
