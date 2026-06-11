package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.withTransform
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Renderable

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

    private fun drawPath(scope: DrawScope, node: PathLike) {
        val fillColor = node.paint.toComposeColorOrNull() ?: return
        val composePath = paths.translate(node.path)
        scope.applyCtm(node.ctm) {
            drawPath(
                path = composePath,
                color = fillColor,
                style = Fill,
            )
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
     * The drawable color of this paint, or `null` when the primitive
     * is not painted at all.
     */
    private fun Paint.toComposeColorOrNull(): ComposeColor? = when (this) {
        is Paint.Solid -> color.toComposeColor()
        // "none": the primitive is simply not painted.
        Paint.None -> null
        // Unresolved currentColor means the cascade (issue 09) hasn't
        // landed; the spec initial value of `color` is opaque black.
        Paint.CurrentColor -> ComposeColor(0f, 0f, 0f, 1f)
        // A paint-server reference that nothing resolved (gradients
        // land in issue 11) paints nothing, per spec.
        is Paint.Ref -> null
    }

    private fun Color.toComposeColor(): ComposeColor = when (this) {
        is Color.Resolved -> ComposeColor(r, g, b, a)
        // CurrentColor cannot be drawn directly — fall back to opaque
        // black. The cascade stage will resolve CurrentColor before
        // projection once it lands.
        Color.CurrentColor -> ComposeColor(0f, 0f, 0f, 1f)
    }
}
