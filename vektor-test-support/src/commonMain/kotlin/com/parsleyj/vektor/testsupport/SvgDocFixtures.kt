package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.toPersistentList
import com.parsleyj.vektor.build.document

/**
 * Build a one-root fixture [SvgDocument] in a single call.
 *
 * The whole-document idiom that every test set repeats is
 * `Build.document { svg(viewBox = null) { ... } }` — three lines and two
 * imports (`Build`, `build.svg`) for what is conceptually one fixture. This
 * collapses it to `svgDoc { ... }`, defaulting `viewBox` to `null` (the
 * dominant case: most projection/cascade tests do not want a canvas fit
 * folded into the CTMs they assert on).
 *
 * ```
 * val doc =
 *     svgDoc {
 *         clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 5f) }
 *         rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r")
 *     }
 * ```
 *
 * Everything inside [block] is the ordinary `vektor-build` [ContainerScope]
 * DSL — this adds no node builders of its own, so anything expressible with
 * `Build.document { svg { ... } }` is expressible here.
 *
 * @param viewBox the root `viewBox`; `null` (the default) declares none.
 * @param style presentation attributes on the root `<svg>`.
 * @param transform node-local affine on the root, applied before canvas fit.
 * @param preserveAspectRatio fit policy used when [viewBox] is non-null.
 * @param id the root's SVG `id` attribute, for `getElementById` lookups.
 * @param block populates the root's children via the `vektor-build` DSL.
 * @return a fully indexed document wrapping the built root.
 */
public fun svgDoc(
    viewBox: Rect? = null,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    id: String? = null,
    block: context(ContainerScope) () -> Unit = {},
): SvgDocument =
    Build.document {
        svg(
            viewBox = viewBox,
            style = style,
            transform = transform,
            preserveAspectRatio = preserveAspectRatio,
            id = id,
            block = block,
        )
    }

/**
 * Build a fixture [SvgDocument] whose root children are [children], already
 * constructed.
 *
 * The counterpart to [svgDoc] for the other repeated idiom —
 * `SvgDocument.fromRoot(Build.svg(viewBox = ..., children = persistentListOf(a, b)))`
 * — which shows up wherever a test builds nodes eagerly (to keep a handle on
 * them) rather than inside a DSL block.
 *
 * ```
 * val pattern = Build.pattern(id = "pat", tile = tile)
 * val probe = Build.rect(x = 10f, y = 20f, width = 40f, height = 30f)
 * val doc = svgDocOf(pattern, probe, viewBox = Rect(0f, 0f, 200f, 100f))
 * ```
 *
 * @param children the root's direct children, in document order.
 * @param viewBox the root `viewBox`; `null` (the default) declares none.
 * @param style presentation attributes on the root `<svg>`.
 * @param transform node-local affine on the root, applied before canvas fit.
 * @param preserveAspectRatio fit policy used when [viewBox] is non-null.
 * @param id the root's SVG `id` attribute, for `getElementById` lookups.
 * @param width the root's `width` attribute, or `null` to leave it unset.
 * @param height the root's `height` attribute, or `null` to leave it unset.
 * @return a fully indexed document wrapping the built root.
 */
public fun svgDocOf(
    vararg children: SvgNode,
    viewBox: Rect? = null,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    id: String? = null,
    width: Length? = null,
    height: Length? = null,
): SvgDocument =
    Build.document(
        root =
            Build.svg(
                viewBox = viewBox,
                children = children.asList().toPersistentList(),
                preserveAspectRatio = preserveAspectRatio,
                style = style,
                transform = transform,
                id = id,
                width = width,
                height = height,
            ),
    )
