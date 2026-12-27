package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.InternalVektorApi
import com.parsleyj.vektor.core.SvgIssue

/** Heap bytes of one element, measured on a 64-bit JVM: 480 to 790. */
private const val BYTES_PER_ELEMENT: Long = 600L

/** Heap bytes of one path command or point, measured on a 64-bit JVM: 29 to 45. */
private const val BYTES_PER_POINT: Long = 40L

/** Heap bytes of one issue without the characters of its message: four objects. */
private const val BYTES_PER_ISSUE: Long = 120L

/**
 * About how many bytes this element and all beneath it take, for the caches that limit what they keep.
 *
 * - Elements and points count by averages measured on the JVM; Native, JS and Wasm differ somewhat.
 * - A decoded picture counts what [pictureBytes] says, once however often it is shown.
 * - Text is not counted, nor is the text of a picture embedded as a `data:` URI.
 */
@InternalVektorApi
public fun SvgNode.sizeInBytes(pictureBytes: (ImageRef.Resolved) -> Long): Long {
    val size = NodeSize(pictureBytes)
    size.add(this)
    return size.bytes
}

/** About how many bytes this issue takes, for the same caches. */
@InternalVektorApi
public fun SvgIssue.sizeInBytes(): Long = BYTES_PER_ISSUE + message.length * Char.SIZE_BYTES

/** Adds up elements, points and pictures. */
private class NodeSize(
    private val pictureBytes: (ImageRef.Resolved) -> Long,
) {
    private val pictures: MutableSet<ImageRef.Key> = mutableSetOf()

    var bytes: Long = 0L
        private set

    fun add(node: SvgNode) {
        bytes += BYTES_PER_ELEMENT
        when (node) {
            is SvgContainer -> node.children.forEach(::add)

            is SvgPattern -> node.tile.forEach(::add)

            is SvgImage -> addPicture(node.href)

            is SvgFilter -> node.primitives.forEach(::addPrimitive)

            is SvgPath -> addPoints(node.d.commands.size)

            is SvgPolygon -> addPoints(node.points.size)

            is SvgPolyline -> addPoints(node.points.size)

            is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine, is SvgText, is SvgUse, is SvgGradient,
            is SvgSolidColor, is SvgView, is SvgTitle, is SvgDesc, is SvgMetadata,
            -> Unit
        }
    }

    private fun addPoints(count: Int) {
        bytes += count * BYTES_PER_POINT
    }

    private fun addPrimitive(primitive: FilterPrimitive) {
        if (primitive is FilterPrimitive.Image) {
            addPicture(primitive.image)
        }
    }

    private fun addPicture(image: ImageRef) {
        when (image) {
            is ImageRef.Resolved -> {
                if (pictures.add(image.key)) {
                    bytes += pictureBytes(image)
                }
            }

            is ImageRef.Unresolved -> {
                Unit
            }
        }
    }
}
