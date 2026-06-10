package com.parsleyj.vektor.compose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.renderTree
import com.parsleyj.vektor.render.SvgRenderer

/**
 * Compose entry point — draw [document] into a [Canvas].
 *
 * The projected `Renderable` tree is memoized against the document's
 * reference (`remember(document)`) so unchanged sub-trees do no work
 * across recompositions: when the consumer calls
 * `doc.set(id, attr, value)`, only the path from the mutated node to
 * the root is rebuilt; every other sub-tree is reference-equal and
 * (in future phases) re-uses its previously-projected `Renderable`.
 *
 * Slot dispatch, `ContentScale`, and other parameters from PRD R8
 * land in their own slices; the issue-04 surface is intentionally
 * minimal: document + modifier.
 */
@Composable
fun Vektor(
    document: SvgDocument,
    modifier: Modifier = Modifier,
) {
    val tree = remember(document) { document.renderTree() }
    Canvas(modifier = modifier) {
        SvgRenderer.draw(this, tree)
    }
}
