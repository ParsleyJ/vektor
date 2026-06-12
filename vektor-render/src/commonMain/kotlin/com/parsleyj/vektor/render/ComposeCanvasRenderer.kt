package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.withTransform
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.FillRule
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.ResolvedPaint

/**
 * The default [TreeRenderer]: walk a projected [Renderable] tree and
 * emit the corresponding Compose draw calls on a [DrawScope].
 *
 * Each [Renderable.ctm] is the *node-local* transform (per the
 * issue-04 Q7-A choice); the renderer composes it onto the existing
 * draw-scope transform via [withTransform], so nested groups
 * accumulate naturally without an explicit CTM stack.
 *
 * No per-canvas state lives here; the structural-equality
 * [PathTranslator] cache (injected, container-owned single) holds
 * shared compiled paths.
 */
internal class ComposeCanvasRenderer(
    private val paths: PathTranslator,
) : TreeRenderer {

    override fun draw(scope: DrawScope, tree: List<Renderable>) {
        for (node in tree) drawNode(scope, node)
    }

    private fun drawNode(scope: DrawScope, node: Renderable) {
        when (node) {
            is PathLike -> drawPath(scope, node)
            is Container -> drawContainer(scope, node)
        }
    }

    private fun drawContainer(scope: DrawScope, container: Container) {
        scope.applyCtm(container.ctm) {
            for (child in container.children) drawNode(this, child)
        }
    }

    /**
     * Draws [node]'s fill onto [scope], then skips the stroke.
     *
     * The [PathLike.fillRule] is applied to the compiled Compose path
     * via [PathFillType] before drawing — Compose evaluates the winding
     * rule at draw time against the [PathFillType] set on the path
     * object, not as a per-draw-call parameter, so the assignment is
     * required here rather than at path-compilation time.
     *
     * Stroke rendering is deferred to issue 09 phase 6; no stroke call
     * is emitted regardless of [PathLike.stroke].
     */
    private fun drawPath(scope: DrawScope, node: PathLike) {
        val fillColor = node.fill.toComposeColorOrNull()
        if (fillColor != null) {
            val composePath = paths.translate(node.path).apply {
                fillType = node.fillRule.toPathFillType()
            }
            scope.applyCtm(node.ctm) {
                drawPath(
                    path = composePath,
                    color = fillColor,
                    style = Fill,
                )
            }
        }
    }

    /**
     * Apply [transform] to [this] draw scope for the duration of
     * [block]. Identity transforms are short-circuited so flat docs
     * (every node at the root, identity local CTM) do not pay for
     * matrix push/pop.
     */
    private inline fun DrawScope.applyCtm(transform: Affine, block: DrawScope.() -> Unit) {
        if (transform == Affine.identity()) {
            block()
        } else {
            // The Compose draw scope expects a 4x4 column-major matrix.
            // We populate the upper-left 2x2, the X/Y translation, and
            // leave the Z and W rows as identity.
            withTransform(transformBlock = {
                transform(
                    androidx.compose.ui.graphics.Matrix().apply {
                        // Matrix.values is row-major in Compose; set the
                        // affine components directly.
                        val v = values
                        v[0] = transform.a; v[1] = transform.b
                        v[4] = transform.c; v[5] = transform.d
                        v[12] = transform.e; v[13] = transform.f
                    },
                )
            }) { block() }
        }
    }

    /**
     * Returns the Compose [ComposeColor] for this paint, or `null` when
     * the primitive must not be painted.
     *
     * - [ResolvedPaint.Solid]: alpha is already composed into
     *   [com.parsleyj.vektor.core.Color.Resolved.a]; forwarded directly.
     * - [ResolvedPaint.None]: paint is explicitly `none` — not painted.
     * - [ResolvedPaint.Ref]: the paint server is unresolved (gradient/
     *   pattern support lands in issue 11). Per the SVG spec an
     *   unresolved paint-server reference paints nothing — returns `null`.
     */
    private fun ResolvedPaint.toComposeColorOrNull(): ComposeColor? = when (this) {
        is ResolvedPaint.Solid -> ComposeColor(color.r, color.g, color.b, color.a)
        ResolvedPaint.None -> null
        is ResolvedPaint.Ref -> null
    }

    /** Map the winding rule onto Compose's [PathFillType]. */
    private fun FillRule.toPathFillType(): PathFillType = when (this) {
        FillRule.NonZero -> PathFillType.NonZero
        FillRule.EvenOdd -> PathFillType.EvenOdd
    }
}
