package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.TransformOrigin

private const val ORIGIN_COMPONENTS_WITH_Z = 3

/**
 * Parse a CSS/SVG `transform-origin` value string into a [TransformOrigin],
 * or return `null` for any invalid input.
 *
 * Implements the CSS Transforms Level 1 two-dimensional grammar. Accepts 1,
 * 2, or 3 whitespace-separated tokens; a 3-token form's z-component is
 * accepted and silently ignored.
 *
 * **Keyword↔axis rules:**
 * - `left` / `right` fix to the x axis; `top` / `bottom` fix to the y axis;
 *   `center` and bare lengths/percentages are axis-open.
 * - 1-token: `top`/`bottom` set the y axis (x defaults to `Percent(0.5f)`);
 *   all other tokens set the x axis (y defaults to `Percent(0.5f)`).
 * - 2-token: axis-keyword tokens are assigned to their canonical axis
 *   regardless of order (`top left` == `left top`). Two tokens for the same
 *   axis (e.g. `left right`) → `null`. Two open-axis tokens → positional
 *   (first = x, second = y).
 *
 * **Gotcha:** any invalid token or illegal combination returns `null` (lenient
 * parse). The caller treats `null` as unset, which maps to the SVG initial
 * value `0 0` via [Style.transformOrigin]'s null-is-initial convention. There
 * is no distinction between "absent attribute" and "malformed value" at
 * this layer.
 */
internal fun parseSvgTransformOrigin(raw: String): TransformOrigin? {
    val tokens = raw.trim().split(regex = WHITESPACE_RUN).filter { it.isNotEmpty() }
    return when (tokens.size) {
        0 -> null

        1 -> parseSingleToken(token = tokens[0])

        2 -> parseTwoTokens(first = tokens[0], second = tokens[1])

        ORIGIN_COMPONENTS_WITH_Z -> parseTwoTokens(first = tokens[0], second = tokens[1])

        // z token ignored
        else -> null
    }
}

/**
 * Tagged result of classifying a single `transform-origin` token.
 *
 * [XKeyword] and [YKeyword] carry an axis-fixed [OriginComponent].
 * [OpenComponent] carries a component without a fixed axis (bare lengths,
 * percentages, and `center`).
 */
private sealed interface TokenResult {
    data class XKeyword(
        val component: OriginComponent,
    ) : TokenResult

    data class YKeyword(
        val component: OriginComponent,
    ) : TokenResult

    data class OpenComponent(
        val component: OriginComponent,
    ) : TokenResult
}

/**
 * Classify a single token into a [TokenResult], or return `null` when the
 * token is not a valid `transform-origin` component.
 */
private fun classifyToken(token: String): TokenResult? {
    val lower = token.trim().lowercase()
    return when (lower) {
        "left" -> {
            TokenResult.XKeyword(component = OriginComponent.Percent(fraction = 0f))
        }

        "right" -> {
            TokenResult.XKeyword(component = OriginComponent.Percent(fraction = 1f))
        }

        "top" -> {
            TokenResult.YKeyword(component = OriginComponent.Percent(fraction = 0f))
        }

        "bottom" -> {
            TokenResult.YKeyword(component = OriginComponent.Percent(fraction = 1f))
        }

        "center" -> {
            TokenResult.OpenComponent(component = OriginComponent.Percent(fraction = 0.5f))
        }

        else -> {
            val length = parseSvgLength(raw = token) ?: return null
            val component =
                if (length.unit == LengthUnit.PERCENT) {
                    OriginComponent.Percent(fraction = length.value / PERCENT_SCALE)
                } else {
                    OriginComponent.Len(length = length)
                }
            TokenResult.OpenComponent(component = component)
        }
    }
}

/**
 * Parse the single-token form of `transform-origin`.
 *
 * A `top`/`bottom` keyword sets the y axis; everything else sets the x axis.
 * The other axis always defaults to `Percent(0.5)` (center).
 */
private fun parseSingleToken(token: String): TransformOrigin? {
    val center = OriginComponent.Percent(fraction = 0.5f)
    return when (val result = classifyToken(token = token) ?: return null) {
        is TokenResult.YKeyword -> TransformOrigin(x = center, y = result.component)
        is TokenResult.XKeyword -> TransformOrigin(x = result.component, y = center)
        is TokenResult.OpenComponent -> TransformOrigin(x = result.component, y = center)
    }
}

/**
 * Parse the two-token form of `transform-origin`.
 *
 * Axis-keyword tokens are assigned to their canonical axis; `center` and
 * bare values fill the open axis. Two tokens for the same axis → `null`.
 *
 * Non-keyword values in 2-token form: first token → x, second token → y
 * (both are [TokenResult.OpenComponent]).
 */
private fun parseTwoTokens(
    first: String,
    second: String,
): TransformOrigin? {
    val r1 = classifyToken(token = first) ?: return null
    val r2 = classifyToken(token = second) ?: return null

    // Nested exhaustive when over both sealed results: each r1 arm covers
    // all three r2 cases, making the 3×3 matrix structurally visible and
    // compile-time complete (no else branch needed or allowed).
    return when (r1) {
        is TokenResult.XKeyword -> {
            when (r2) {
                // x + y → straightforward canonical assignment.
                is TokenResult.YKeyword -> TransformOrigin(x = r1.component, y = r2.component)

                // x + open → open fills the y axis.
                is TokenResult.OpenComponent -> TransformOrigin(x = r1.component, y = r2.component)

                // Two x-axis keywords → invalid.
                is TokenResult.XKeyword -> null
            }
        }

        is TokenResult.YKeyword -> {
            when (r2) {
                // y + x → canonical assignment (order-insensitive).
                is TokenResult.XKeyword -> TransformOrigin(x = r2.component, y = r1.component)

                // y + open → open fills the x axis.
                is TokenResult.OpenComponent -> TransformOrigin(x = r2.component, y = r1.component)

                // Two y-axis keywords → invalid.
                is TokenResult.YKeyword -> null
            }
        }

        is TokenResult.OpenComponent -> {
            when (r2) {
                // open + x → open fills y.
                is TokenResult.XKeyword -> TransformOrigin(x = r2.component, y = r1.component)

                // open + y → open fills x.
                is TokenResult.YKeyword -> TransformOrigin(x = r1.component, y = r2.component)

                // Two open values → positional: first=x, second=y.
                is TokenResult.OpenComponent -> TransformOrigin(x = r1.component, y = r2.component)
            }
        }
    }
}
