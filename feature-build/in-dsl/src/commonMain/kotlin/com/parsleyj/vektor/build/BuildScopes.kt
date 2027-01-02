package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.internal.domain.DslTwin
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.style.Style

/**
 * Mint a fresh [SvgPath] via the [PathScope] command DSL:
 * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
 */
@DslTwin public fun Build.path(
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
    effect: String? = null,
    block: context(PathScope) () -> Unit,
): SvgPath {
    val scope = PathScope()
    with(receiver = scope) { block() }
    return path(
        d = scope.toPathData(),
        style = style,
        transform = transform,
        id = id,
        effect = effect,
    )
}

/**
 * Build a document via a DSL block. The block must call exactly
 * one [svg] to declare the root.
 *
 * ```
 * Build.document {
 *     svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
 *         circle(cx = 50f, cy = 50f, r = 25f, style = Style(fill = Paint.Solid(...)))
 *     }
 * }
 * ```
 */
public fun Build.document(block: context(DocumentScope) () -> Unit): SvgDocument {
    val ds = DocumentScope()
    with(receiver = ds) { block() }
    val root =
        requireNotNull(value = ds.root) {
            "Build.document { ... } block must declare a root <svg>"
        }
    return SvgDocument.fromRoot(root = root)
}
