package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.InternalVektorApi
import com.parsleyj.vektor.core.SvgIssue

/** Heap bytes of one element, measured on a 64-bit JVM: 480 to 790. */
private const val BYTES_PER_ELEMENT: Long = 600L

/** Heap bytes of one path command, point, gradient stop or letter position, measured on a 64-bit JVM: 24 to 60. */
private const val BYTES_PER_POINT: Long = 40L

/** Heap bytes of one issue without the characters of its message: four objects. */
private const val BYTES_PER_ISSUE: Long = 120L

/**
 * About how many bytes this element and all beneath it take, for the caches that limit what they keep.
 *
 * - Elements and points count by averages measured on the JVM; Native, JS and Wasm differ somewhat.
 * - A decoded picture counts what [pictureBytes] says, once however often it is shown.
 * - Ids, `data-*` attributes and the text of a picture embedded as a `data:` URI are not counted.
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

/** Adds up elements, points, characters and pictures. */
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
            is SvgGradient -> addPoints(node.stops.size)
            is SvgText -> addText(node)
            is SvgTitle -> addCharacters(node.text)
            is SvgDesc -> addCharacters(node.text)
            is SvgMetadata -> addCharacters(node.rawXml)
            is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine, is SvgUse, is SvgSolidColor, is SvgView -> Unit
        }
    }

    private fun addText(text: SvgText) {
        addPoints(text.xList.size + text.yList.size + text.dxList.size + text.dyList.size + text.rotate.size)
        text.runs.forEach(::addRun)
    }

    private fun addRun(run: SvgTextRun) {
        when (run) {
            is SvgTextRun.Text -> {
                addCharacters(run.content)
            }

            is SvgTextRun.Tspan -> {
                bytes += BYTES_PER_ELEMENT
                addPoints(run.xList.size + run.yList.size + run.dxList.size + run.dyList.size + run.rotate.size)
                run.runs.forEach(::addRun)
            }

            is SvgTextRun.TextPath -> {
                bytes += BYTES_PER_ELEMENT
                run.runs.forEach(::addRun)
            }

            is SvgTextRun.Tref -> {
                bytes += BYTES_PER_ELEMENT
            }
        }
    }

    private fun addCharacters(text: String) {
        bytes += text.length.toLong() * Char.SIZE_BYTES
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
