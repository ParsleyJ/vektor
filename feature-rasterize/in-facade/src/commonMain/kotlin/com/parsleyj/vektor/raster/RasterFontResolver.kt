package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.style.FontStyle

/**
 * Supplies blocking fonts to headless rasterization by `font-family` name.
 *
 * Names (including generics) are offered in declared order. Resolution runs at prepare time and
 * per run at draw time: implementations must be cheap, pure, thread-agnostic and non-throwing, and
 * should return stable font data.
 *
 * This is the Compose-free counterpart of [FontResolver]; the Compose side ([FontResolver],
 * `PreparedSvg` and the composables) keeps using [FontResolver].
 */
public fun interface RasterFontResolver {
    /**
     * Return the font data for [family] at [weight] and [style], or null on a miss.
     * Leading and trailing whitespace inside quoted names is trimmed; internal spacing is preserved.
     */
    public fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontData?
}

/** Match trimmed family names case-insensitively. */
public fun rasterFontResolverOf(families: Map<String, FontData>): RasterFontResolver {
    val byName = families.mapKeys { (name, _) -> name.trim().lowercase() }
    return RasterFontResolver { family, _, _ -> byName[family.trim().lowercase()] }
}
