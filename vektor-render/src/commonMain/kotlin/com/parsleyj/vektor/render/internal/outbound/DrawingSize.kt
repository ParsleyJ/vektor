package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.sizeInBytes
import com.parsleyj.vektor.core.projection.forEachNode
import com.parsleyj.vektor.render.internal.domain.KeptProjection

/** Heap bytes of one drawn node, measured on a 64-bit JVM: 150 to 570. */
private const val BYTES_PER_DRAWN_NODE: Long = 400L

/**
 * About how many bytes a kept drawing takes: the tree and the issues of [projection], and the elements
 * and pictures of [drawn], the document with its pictures loaded.
 *
 * - A picture counts 4 bytes for each decoded pixel, which is exact on every platform. On Android
 *   and Skiko these bytes are outside the Kotlin heap.
 * - Elements and drawn nodes count by averages (see [sizeInBytes]).
 * - Not counted: the text of embedded pictures in the original document, shorter than their pixels
 *   as a rule; the smaller copies that a picture gets when it is drawn at half its size or less, up
 *   to a third more; copies of elements inside a pattern tile.
 */
internal fun drawingSizeInBytes(
    drawn: SvgDocument,
    projection: KeptProjection,
): Long {
    var drawnNodes = 0L
    projection.tree.forEachNode(descendMaskContent = true) { drawnNodes++ }
    val issueBytes = projection.issues.sumOf { it.sizeInBytes() }
    return drawn.root.sizeInBytes(::pictureBytes) + drawnNodes * BYTES_PER_DRAWN_NODE + issueBytes
}

/** The bytes of a decoded picture, which has fewer pixels than it declares when it was reduced. */
private fun pictureBytes(image: ImageRef.Resolved): Long =
    when (val key = image.key) {
        is BitmapKey -> key.bitmap.width.toLong() * key.bitmap.height * BYTES_PER_PIXEL
        is ImageRef.CustomKey -> image.width.toLong() * image.height * BYTES_PER_PIXEL
    }
