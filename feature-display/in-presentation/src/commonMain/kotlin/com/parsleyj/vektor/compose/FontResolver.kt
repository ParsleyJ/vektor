package com.parsleyj.vektor.compose

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * Supplies blocking fonts for SVG text. Names (including generics) are offered in declared
 * order. Resolution runs at prepare time and per run at draw time: implementations must be
 * cheap, pure, thread-agnostic and non-throwing, and should return stable family instances.
 * Never wait for another thread: no other SVG text can draw meanwhile.
 * Async fonts are not awaited. On Skiko, use a distinct font identity for each font file.
 */
public fun interface FontResolver {
    /**
     * Return a face or multi-face family for [family] at [weight] and [style], or null on a miss.
     * Leading and trailing whitespace inside quoted names is trimmed; internal spacing is preserved.
     */
    public fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily?
}

/** Match trimmed family names case-insensitively; Compose selects weight and style within each family. */
public fun fontResolverOf(families: Map<String, FontFamily>): FontResolver {
    val byName = families.mapKeys { (name, _) -> name.trim().lowercase() }
    return FontResolver { family, _, _ -> byName[family.trim().lowercase()] }
}
