package com.parsleyj.vektor.samples

import androidx.compose.runtime.Composable

/**
 * One browsable entry in the SVG-feature catalog: a [title] and a short
 * [description], plus a payload that the detail screen renders.
 *
 * Two kinds of entry, branched exhaustively in
 * [com.parsleyj.vektor.samples.DetailScreen]:
 *  - [SvgExample] carries inline SVG source rendered via the string
 *    [com.parsleyj.vektor.compose.Vektor] overload, with its raw source
 *    viewable;
 *  - [CustomExample] carries an arbitrary `@Composable` body, used to fold
 *    the interactive demos (content-scale, slot dispatch, slider mutation,
 *    dash-reveal, debug overlay) that need live Compose state.
 */
internal sealed interface Example {
    public val title: String
    public val description: String
}

/**
 * A catalog entry backed by inline SVG source. [svg] is the document text
 * itself (a constant from one of the per-group `*Svgs.kt` files, e.g.
 * [WELCOME_SVG]); the detail screen
 * renders it directly with the string [com.parsleyj.vektor.compose.Vektor]
 * overload and shows the same text in the raw-source panel.
 */
internal data class SvgExample(
    override val title: String,
    override val description: String,
    val svg: String,
) : Example

/**
 * A catalog entry whose body is an arbitrary [content] composable. Used for
 * the interactive demos that own live Compose state (sliders, animations,
 * slot buttons) and so cannot be expressed as a static `.svg`.
 *
 * A plain `class` (not `data class`) because a composable-lambda field has no
 * meaningful structural equality.
 */
internal class CustomExample(
    override val title: String,
    override val description: String,
    public val content: @Composable () -> Unit,
) : Example
