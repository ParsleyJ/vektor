package com.parsleyj.vektor.shared.render.outbound.cache

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.sizeInBytes
import com.parsleyj.vektor.document.SizedImageKey
import com.parsleyj.vektor.shared.render.domain.KeptProjection
import com.parsleyj.vektor.scene.internal.domain.forEachDrawnNode

/** Heap bytes of one drawn node, measured on a 64-bit JVM: 150 to 570. */
private const val BYTES_PER_DRAWN_NODE: Long = 400L

/** Every platform decodes to four channels of one byte. */
private const val BYTES_PER_PIXEL: Int = 4

/**
 * About how many bytes a kept drawing takes: the tree and the issues of [projection], and the elements
 * and pictures of [drawn], the document with its pictures loaded.
 *
 * - A picture counts 4 bytes for each decoded pixel, which is exact on every platform. On Android
 *   and Skiko these bytes are outside the Kotlin heap.
 * - Elements and drawn nodes count by averages (see [sizeInBytes]).
 * - Not counted: the text of embedded pictures in the original document, shorter than their pixels
 *   as a rule; the smaller copies that a picture gets when it is drawn at half its size or less, up
 *   to a third more.
 */
internal fun drawingSizeInBytes(
    drawn: SvgDocument,
    projection: KeptProjection,
): Long {
    var drawnNodes = 0L
    projection.tree.forEachDrawnNode { drawnNodes++ }
    val issueBytes = projection.issues.sumOf { it.sizeInBytes() }
    return drawn.root.sizeInBytes(pictureBytes = ::pictureBytes) + drawnNodes * BYTES_PER_DRAWN_NODE + issueBytes
}

/** The bytes of a decoded picture, which has fewer pixels than it declares when it was reduced. */
private fun pictureBytes(image: ImageRef.Resolved): Long =
    when (val key = image.key) {
        is SizedImageKey -> key.pixelWidth.toLong() * key.pixelHeight * BYTES_PER_PIXEL
        is ImageRef.CustomKey -> image.width.toLong() * image.height * BYTES_PER_PIXEL
    }
