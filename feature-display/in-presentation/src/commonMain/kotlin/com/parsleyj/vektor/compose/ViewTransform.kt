package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect

/** Runs [block] with [view] applied on top of the current transform. */
@InternalVektorApi
public inline fun DrawScope.withView(
    view: Affine,
    block: DrawScope.() -> Unit,
) {
    withTransform(transformBlock = { transform(matrix = view.toComposeMatrix()) }, drawBlock = block)
}

/** [this] as a Compose [Matrix]. */
@InternalVektorApi
public fun Affine.toComposeMatrix(): Matrix =
    Matrix().apply {
        values[Matrix.ScaleX] = a
        values[Matrix.SkewY] = b
        values[Matrix.SkewX] = c
        values[Matrix.ScaleY] = d
        values[Matrix.TranslateX] = e
        values[Matrix.TranslateY] = f
    }

/**
 * Publishes into [viewState] the content fit of the size this node is measured at, so the
 * geometry queries know it before the first draw.
 */
@InternalVektorApi
public fun Modifier.publishFit(
    viewState: VektorViewState,
    viewBox: Rect?,
    contentScale: ContentScale,
    alignment: Alignment,
): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints = constraints)
        viewState.fit =
            composeContentFit(
                viewBox = viewBox,
                canvasSize = Size(width = placeable.width.toFloat(), height = placeable.height.toFloat()),
                contentScale = contentScale,
                alignment = alignment,
                layoutDirection = layoutDirection,
            )
        layout(width = placeable.width, height = placeable.height) {
            placeable.place(x = 0, y = 0)
        }
    }
