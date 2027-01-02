package com.parsleyj.vektor.consumer

import com.parsleyj.vektor.compose.SvgPreparer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.feature.display.domain.SlotSplice
import com.parsleyj.vektor.feature.display.domain.SpliceAnchor
import com.parsleyj.vektor.feature.display.domain.hitTest
import com.parsleyj.vektor.feature.display.domain.hitTestAll
import com.parsleyj.vektor.feature.display.domain.spliceSlots
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size as VektorSize
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.parse.unsupportedFeatures
import com.parsleyj.vektor.compose.SlotPainter
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import java.nio.ByteBuffer
import java.util.zip.CRC32

private const val CANVAS_PX: Int = 64
private const val CANVAS_SIZE: Float = 64f
private const val TILE_PX: Int = 8
private const val TILE_HREF: String = "probe://tile.png"
private const val TILE_ORIGIN: Float = 4f
private const val TILE_SIZE: Float = 16f
private const val KNOB_CENTER: Float = 40f
private const val KNOB_RADIUS: Float = 12f
private const val EDITED_RADIUS: Float = 16f
private const val PNG_SIGNATURE_BYTES: Int = 4
private const val BYTES_PER_PIXEL: Int = 4
private const val OUTSIDE: Float = 200f

private const val HEX_BYTE_FORMAT: String = "%02x"
private const val SIZE_SEPARATOR: String = "x"
private const val KNOB: String = "knob"
private const val BG: String = "bg"
private const val TILE: String = "tile"
private const val BUILT: String = "built"
private const val TRI: String = "tri"
private const val NONE: String = "none"
private const val MISSING: String = "missing"
private const val ANONYMOUS: String = "anonymous"
private const val BG_FILL: String = "#336699"
private const val KNOB_FILL: String = "#ffcc00"

private const val PARSE_ELEMENTS: String = "parse.elements"
private const val PARSE_VIEWBOX: String = "parse.viewBox"
private const val PARSE_ISSUES: String = "parse.issues"
private const val PARSE_ISSUE: String = "parse.issue"
private const val PARSE_UNSUPPORTED: String = "parse.unsupported"
private const val PARSE_TRI: String = "parse.tri"
private const val TILE_PNG_SIGNATURE: String = "tile.pngSignature"
private const val TILE_CRC: String = "tile.crc"
private const val TILE_JPEG_SIGNATURE: String = "tile.jpegSignature"
private const val BUILD_ELEMENTS: String = "build.elements"
private const val BUILD_KNOB_R: String = "build.knobR"
private const val WRITE_LENGTH: String = "write.length"
private const val WRITE_CRC: String = "write.crc"
private const val WRITE_ISSUES: String = "write.issues"
private const val PIPELINE_INTRINSIC_BOUNDS: String = "pipeline.intrinsicBounds"
private const val PIPELINE_KINDS: String = "pipeline.kinds"
private const val PIPELINE_ISSUES: String = "pipeline.issues"
private const val HIT_KNOB: String = "hit.knob"
private const val HIT_TILE: String = "hit.tile"
private const val HIT_CORNER: String = "hit.corner"
private const val HIT_OUTSIDE: String = "hit.outside"
private const val HIT_ALL_AT_KNOB: String = "hit.allAtKnob"
private const val RASTER_SIZE: String = "raster.size"
private const val RASTER_ISSUES: String = "raster.issues"
private const val RASTER_ASSET_REQUESTS: String = "raster.assetRequests"
private const val RASTER_CRC: String = "raster.crc"
private const val SLOTS_KINDS: String = "slots.kinds"
private const val SLOTS_FRAMES: String = "slots.frames"
private const val SLOTS_ELEMENT_BOXES: String = "slots.elementBoxes"
private const val SLOTS_MISSING_ANCHORS: String = "slots.missingAnchors"
private const val SLOTS_UNLIFTABLE: String = "slots.unliftable"
private const val SLOTS_PAINTED: String = "slots.painted"
private const val SLOTS_CRC: String = "slots.crc"

private const val CONTAINER_KIND: String = "Container"
private const val IMAGE_LIKE_KIND: String = "ImageLike"
private const val PATH_LIKE_KIND: String = "PathLike"
private const val SLOT_MARKER_KIND: String = "SlotMarker"
private const val TEXT_LIKE_KIND: String = "TextLike"

private val SLOT_COLOR: ComposeColor = ComposeColor(red = 1f, green = 0f, blue = 1f, alpha = 1f)

private const val PARSED_SVG_TEXT: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
      <style>.warm { fill: #cc3300; }</style>
      <defs>
        <linearGradient id="fade"><stop offset="0" stop-color="#000"/><stop offset="1" stop-color="#fff"/></linearGradient>
        <circle id="dot" r="4"/>
      </defs>
      <rect id="bg" width="64" height="64" fill="url(#fade)"/>
      <path id="tri" class="warm" d="M8 56 L32 8 L56 56 Z"/>
      <use href="#dot" x="32" y="40"/>
      <blink id="unknown"/>
      <circle id="bad" cx="10" cy="10" r="-3"/>
    </svg>
    """

private val PARSED_SVG: String = PARSED_SVG_TEXT.trimIndent()

private const val TILE_SVG: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8"><rect width="8" height="8" fill="#ff8800"/></svg>"""

/** Runs the probe scenario and returns its deterministic text summary. */
public suspend fun probeSummary(): String {
    val out = StringBuilder()
    probeParser(out)
    val tilePng = probeTile(out)
    val built = probeBuild(out)
    probePipeline(out, built)
    probeRaster(out, built, tilePng)
    probeSlots(out, built, tilePng)
    return out.toString()
}

private suspend fun probeParser(out: StringBuilder) {
    val parsed = VektorParser.parse(PARSED_SVG, css = CssPolicy.Inline)
    out.line(PARSE_ELEMENTS, countNodes(parsed.doc))
    out.line(
        PARSE_VIEWBOX,
        parsed.doc.root.viewBox
            ?.let(::formatRect) ?: NONE,
    )
    out.line(PARSE_ISSUES, parsed.issues.size)
    parsed.issues
        .map(::formatIssue)
        .sorted()
        .forEach { issue -> out.line(PARSE_ISSUE, issue) }
    out.line(PARSE_UNSUPPORTED, parsed.unsupportedFeatures().map { feature -> feature.toString() }.sorted())
    out.line(PARSE_TRI, parsed.doc.getElementById(TRI)?.id ?: MISSING)
}

private suspend fun probeTile(out: StringBuilder): ByteArray {
    val tileDoc = VektorParser.parse(TILE_SVG).doc
    val png = VektorRasterizer.rasterizeToPng(tileDoc, PixelSize(TILE_PX, TILE_PX))
    out.line(TILE_PNG_SIGNATURE, png.take(PNG_SIGNATURE_BYTES).joinToString("") { byte -> HEX_BYTE_FORMAT.format(byte) })
    val bitmap = VektorRasterizer.rasterize(tileDoc, PixelSize(TILE_PX, TILE_PX)).bitmap
    out.line(TILE_CRC, pixelCrc(bitmap))
    out.line(TILE_JPEG_SIGNATURE, bitmap.encode(ImageFormat.JPEG).toByteArray().take(2).joinToString("") { byte -> HEX_BYTE_FORMAT.format(byte) })
    return png
}

private fun probeBuild(out: StringBuilder): SvgDocument {
    val doc =
        Build.document {
            svg(viewBox = Rect(0f, 0f, CANVAS_SIZE, CANVAS_SIZE), id = BUILT) {
                rect(
                    x = 0f,
                    y = 0f,
                    width = CANVAS_SIZE,
                    height = CANVAS_SIZE,
                    style = Style(fill = Paint.Solid(hex(BG_FILL))),
                    id = BG,
                )
                image(href = TILE_HREF, x = TILE_ORIGIN, y = TILE_ORIGIN, width = TILE_SIZE, height = TILE_SIZE, id = TILE)
                circle(cx = KNOB_CENTER, cy = KNOB_CENTER, r = KNOB_RADIUS, style = Style(fill = Paint.Solid(hex(KNOB_FILL))), id = KNOB)
            }
        }
    val edited = doc.set(KNOB, SvgCircle.R, EDITED_RADIUS)
    out.line(BUILD_ELEMENTS, countNodes(edited))
    out.line(BUILD_KNOB_R, edited.get(KNOB, SvgCircle.R) ?: MISSING)
    val written = writeSvg(edited)
    out.line(WRITE_LENGTH, written.svg.length)
    out.line(WRITE_CRC, textCrc(written.svg))
    out.line(WRITE_ISSUES, written.issues.size)
    return edited
}

private fun probePipeline(
    out: StringBuilder,
    doc: SvgDocument,
) {
    val issues = mutableListOf<SvgIssue>()
    val tree = ProjectAssembly.pipeline().renderTree(doc, onIssue = { issue -> issues += issue })
    out.line(PIPELINE_INTRINSIC_BOUNDS, formatRect(ProjectAssembly.pipeline().intrinsicBounds(doc)))
    out.line(PIPELINE_KINDS, tallyKinds(tree))
    out.line(PIPELINE_ISSUES, issues.map(::formatIssue).sorted())
    val canvas = ProjectAssembly.pipeline().toCanvas(tree, canvasFit(doc))
    out.line(HIT_KNOB, svgIdOf(doc, canvas.hitTest(Point(KNOB_CENTER, KNOB_CENTER))))
    out.line(HIT_TILE, svgIdOf(doc, canvas.hitTest(Point(TILE_ORIGIN + 1f, TILE_ORIGIN + 1f))))
    out.line(HIT_CORNER, svgIdOf(doc, canvas.hitTest(Point(CANVAS_SIZE - 1f, 1f))))
    out.line(HIT_OUTSIDE, svgIdOf(doc, canvas.hitTest(Point(OUTSIDE, OUTSIDE))))
    out.line(HIT_ALL_AT_KNOB, canvas.hitTestAll(Point(KNOB_CENTER, KNOB_CENTER)).map { id -> svgIdOf(doc, id) })
}

private suspend fun probeRaster(
    out: StringBuilder,
    doc: SvgDocument,
    tilePng: ByteArray,
) {
    val requests = mutableListOf<String>()
    val resolver = probeResolver(tilePng, requests)
    val result = VektorRasterizer.rasterize(doc, PixelSize(CANVAS_PX, CANVAS_PX), assetResolver = resolver)
    out.line(RASTER_SIZE, result.bitmap.size.width.toString() + SIZE_SEPARATOR + result.bitmap.size.height)
    out.line(RASTER_ISSUES, result.issues.map(::formatIssue).sorted())
    out.line(RASTER_ASSET_REQUESTS, requests.sorted())
    out.line(RASTER_CRC, pixelCrc(result.bitmap))
}

private suspend fun probeSlots(
    out: StringBuilder,
    doc: SvgDocument,
    tilePng: ByteArray,
) {
    val prepared = SvgPreparer().prepareSvg(doc, probeResolver(tilePng, mutableListOf()))
    val knob = doc.getElementById(KNOB)?.nodeId ?: error("built document lost #knob")
    val bg = doc.getElementById(BG)?.nodeId ?: error("built document lost #bg")
    val slots =
        listOf(
            SlotSplice(markerId = NodeId.mint(), anchor = SpliceAnchor.Replace(knob), order = 0, declarationIndex = 0, unclipped = false),
            SlotSplice(markerId = NodeId.mint(), anchor = SpliceAnchor.Above(bg), order = 0, declarationIndex = 1, unclipped = false),
            SlotSplice(
                markerId = NodeId.mint(),
                anchor = SpliceAnchor.Below(NodeId.mint()),
                order = 0,
                declarationIndex = 2,
                unclipped = false,
            ),
        )
    val fit = canvasFit(doc)
    val spliced = prepared.canvasTree(fit).spliceSlots(slots, fit = fit)
    out.line(SLOTS_KINDS, tallyKinds(spliced.tree))
    out.line(SLOTS_FRAMES, spliced.frames.size)
    out.line(SLOTS_ELEMENT_BOXES, spliced.elementBoxes.values.map(::formatRect))
    out.line(SLOTS_MISSING_ANCHORS, spliced.missingAnchors.size)
    out.line(SLOTS_UNLIFTABLE, spliced.unliftableClips.size)
    val painter = CountingSlotPainter()
    val bitmap = ImageBitmap(CANVAS_PX, CANVAS_PX)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), ComposeSize(CANVAS_SIZE, CANVAS_SIZE)) {
        prepared.drawCanvasTree(this, spliced.tree, textMeasurer = null, slotPainter = painter)
    }
    out.line(SLOTS_PAINTED, painter.painted)
    out.line(SLOTS_CRC, pixelCrc(bitmap))
}

private class CountingSlotPainter : SlotPainter {
    var painted: Int = 0

    override fun paint(
        scope: DrawScope,
        marker: SlotMarker,
    ) {
        painted += 1
        val bounds = marker.bounds
        scope.drawRect(SLOT_COLOR, Offset(bounds.x, bounds.y), ComposeSize(bounds.width, bounds.height))
    }
}

private fun probeResolver(
    tilePng: ByteArray,
    requests: MutableList<String>,
): AssetResolver =
    AssetResolver { href ->
        requests += href
        if (href == TILE_HREF) {
            tilePng
        } else {
            null
        }
    }

private fun canvasFit(doc: SvgDocument): Affine {
    val viewBox = doc.root.viewBox ?: Rect(0f, 0f, CANVAS_SIZE, CANVAS_SIZE)
    return viewBoxFit(viewBox, VektorSize(CANVAS_SIZE, CANVAS_SIZE), PreserveAspectRatio.DEFAULT)
}

private fun countNodes(doc: SvgDocument): Int {
    var count = 0
    doc.walk { count += 1 }
    return count
}

private fun tallyKinds(tree: List<Renderable>): String {
    val tally = sortedMapOf<String, Int>()
    tree.walk(Affine.identity()) { node, _ ->
        val kind =
            when (node) {
                is Container -> CONTAINER_KIND
                is ImageLike -> IMAGE_LIKE_KIND
                is PathLike -> PATH_LIKE_KIND
                is SlotMarker -> SLOT_MARKER_KIND
                is TextLike -> TEXT_LIKE_KIND
            }
        tally[kind] = (tally[kind] ?: 0) + 1
    }
    return tally.entries.joinToString(",") { entry -> "${entry.key}=${entry.value}" }
}

private fun svgIdOf(
    doc: SvgDocument,
    id: NodeId?,
): String =
    if (id == null) {
        NONE
    } else {
        doc.findById(id)?.id ?: ANONYMOUS
    }

private fun formatIssue(issue: SvgIssue): String = "${issue.severity}:${issue.message}"

private fun formatRect(rect: Rect): String = "${rect.x},${rect.y},${rect.width},${rect.height}"

private fun pixelCrc(bitmap: ImageBitmap): Long {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    return pixelCrc(pixels)
}

private fun pixelCrc(image: RasterImage): Long = pixelCrc(image.readPixels().toIntArray())

private fun pixelCrc(pixels: IntArray): Long {
    val bytes: ByteBuffer = ByteBuffer.allocate(pixels.size * BYTES_PER_PIXEL)
    bytes.asIntBuffer().put(pixels)
    val crc = CRC32()
    crc.update(bytes.array())
    return crc.value
}

private fun textCrc(text: String): Long {
    val crc = CRC32()
    crc.update(text.encodeToByteArray())
    return crc.value
}

private fun StringBuilder.line(
    key: String,
    value: Any,
) {
    append(key).append('=').append(value).append('\n')
}
