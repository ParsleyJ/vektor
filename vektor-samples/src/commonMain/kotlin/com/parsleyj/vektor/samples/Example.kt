package com.parsleyj.vektor.samples

import androidx.compose.runtime.Composable

/**
 * One browsable entry in the SVG-feature catalog: a [title] and a short
 * [description], plus a payload that the detail screen renders.
 *
 * Two kinds of entry, branched exhaustively in
 * [com.parsleyj.vektor.samples.DetailScreen]:
 *  - [FileExample] points at an `.svg` resource loaded through Compose
 *    resources and rendered via the string [com.parsleyj.vektor.compose.Vektor]
 *    overload, with its raw source viewable;
 *  - [CustomExample] carries an arbitrary `@Composable` body, used to fold
 *    the interactive demos (content-scale, slot dispatch, slider mutation,
 *    dash-reveal, debug overlay) that need live Compose state.
 */
sealed interface Example {
    val title: String
    val description: String
}

/**
 * A catalog entry backed by an `.svg` file under
 * `commonMain/composeResources`. [path] is a Compose-resources path such as
 * `"files/examples/welcome.svg"`; the detail screen reads its bytes with
 * [com.parsleyj.vektor.samples.loadExampleSvg] and renders them.
 */
data class FileExample(
    override val title: String,
    override val description: String,
    val path: String,
) : Example

/**
 * A catalog entry whose body is an arbitrary [content] composable. Used for
 * the interactive demos that own live Compose state (sliders, animations,
 * slot buttons) and so cannot be expressed as a static `.svg`.
 *
 * A plain `class` (not `data class`) because a composable-lambda field has no
 * meaningful structural equality.
 */
class CustomExample(
    override val title: String,
    override val description: String,
    val content: @Composable () -> Unit,
) : Example
