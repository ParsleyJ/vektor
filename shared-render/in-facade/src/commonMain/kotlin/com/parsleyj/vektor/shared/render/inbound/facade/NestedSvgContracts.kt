package com.parsleyj.vektor.shared.render.inbound.facade

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.SvgDocument

/** Parses the markup of an SVG payload referenced by `<image>`. */
public fun interface NestedSvgParser {
    /** Parse [text], reporting any parser failure as [NestedParse.Unparseable]. */
    public suspend fun parse(text: String): NestedParse
}

/** The outcome of one [NestedSvgParser.parse]. */
public sealed class NestedParse {
    /** The markup parsed into [doc]. */
    public class Parsed(
        public val doc: SvgDocument,
    ) : NestedParse()

    /** The parser rejected the markup. */
    public data object Unparseable : NestedParse()
}

/** Rasterizes a nested SVG document off-screen. The returned key stays owned by the backend that minted it. */
public fun interface NestedSvgRasterizer {
    /**
     * Rasterize [doc] at [width] by [height] pixels, each at least one. Images inside [doc]
     * stand inside [depth] SVG pictures, this one included.
     */
    public suspend fun rasterize(
        doc: SvgDocument,
        width: Int,
        height: Int,
        depth: Int,
    ): ImageRef.Key
}
