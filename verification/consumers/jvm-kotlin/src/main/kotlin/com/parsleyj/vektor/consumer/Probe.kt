package com.parsleyj.vektor.consumer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.projection.hitTestAll
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.core.projection.walk
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.encode
import com.parsleyj.vektor.get
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.unsupportedFeatures
import com.parsleyj.vektor.render.SlotPainter
import com.parsleyj.vektor.set
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.util.zip.CRC32
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color as ComposeColor
import com.parsleyj.vektor.core.geometry.Size as VektorSize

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

private val SLOT_COLOR: ComposeColor = ComposeColor(red = 1f, green = 0f, blue = 1f, alpha = 1f)

private val PARSED_SVG: String =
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
    """.trimIndent()

private val TILE_SVG: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8"><rect width="8" height="8" fill="#ff8800"/></svg>"""

/** Runs the probe scenario and returns its deterministic text summary. */
public fun probeSummary(): String =
    runBlocking {
        val out = StringBuilder()
        probeParser(out)
        val tilePng = probeTile(out)
        val built = probeBuild(out)
        probePipeline(out, built)
        probeRaster(out, built, tilePng)
        probeSlots(out, built, tilePng)
        out.toString()
    }

private suspend fun probeParser(out: StringBuilder) {
    val parsed = VektorParser.parse(PARSED_SVG, css = CssPolicy.Inline)
    out.line("parse.elements", countNodes(parsed.doc))
    out.line(
        "parse.viewBox",
        parsed.doc.root.viewBox
            ?.let(::formatRect) ?: "none",
    )
    out.line("parse.issues", parsed.issues.size)
    parsed.issues
        .map(::formatIssue)
        .sorted()
        .forEach { issue -> out.line("parse.issue", issue) }
    out.line("parse.unsupported", parsed.unsupportedFeatures().map { feature -> feature.toString() }.sorted())
    out.line("parse.tri", parsed.doc.getElementById("tri")?.id ?: "missing")
}

private suspend fun probeTile(out: StringBuilder): ByteArray {
    val tileDoc = VektorParser.parse(TILE_SVG).doc
    val png = VektorRasterizer.rasterizeToPng(tileDoc, IntSize(TILE_PX, TILE_PX))
    out.line("tile.pngSignature", png.take(PNG_SIGNATURE_BYTES).joinToString("") { byte -> "%02x".format(byte) })
    val bitmap = VektorRasterizer.rasterize(tileDoc, IntSize(TILE_PX, TILE_PX)).bitmap
    out.line("tile.crc", pixelCrc(bitmap))
    out.line("tile.jpegSignature", bitmap.encode(ImageFormat.JPEG).take(2).joinToString("") { byte -> "%02x".format(byte) })
    return png
}

private fun probeBuild(out: StringBuilder): SvgDocument {
    val doc =
        Build.document {
            svg(viewBox = Rect(0f, 0f, CANVAS_SIZE, CANVAS_SIZE), id = "built") {
                rect(
                    x = 0f,
                    y = 0f,
                    width = CANVAS_SIZE,
                    height = CANVAS_SIZE,
                    style = Style(fill = Paint.Solid(hex("#336699"))),
                    id = "bg",
                )
                image(href = TILE_HREF, x = TILE_ORIGIN, y = TILE_ORIGIN, width = TILE_SIZE, height = TILE_SIZE, id = "tile")
                circle(cx = KNOB_CENTER, cy = KNOB_CENTER, r = KNOB_RADIUS, style = Style(fill = Paint.Solid(hex("#ffcc00"))), id = "knob")
            }
        }
    val edited = doc.set("knob", SvgCircle.R, EDITED_RADIUS)
    out.line("build.elements", countNodes(edited))
    out.line("build.knobR", edited.get("knob", SvgCircle.R) ?: "missing")
    val written = writeSvg(edited)
    out.line("write.length", written.svg.length)
    out.line("write.crc", textCrc(written.svg))
    out.line("write.issues", written.issues.size)
    return edited
}

private fun probePipeline(
    out: StringBuilder,
    doc: SvgDocument,
) {
    val issues = mutableListOf<SvgIssue>()
    val tree = VektorPipeline.renderTree(doc, onIssue = { issue -> issues += issue })
    out.line("pipeline.intrinsicBounds", formatRect(VektorPipeline.intrinsicBounds(doc)))
    out.line("pipeline.kinds", tallyKinds(tree))
    out.line("pipeline.issues", issues.map(::formatIssue).sorted())
    val canvas = VektorPipeline.toCanvas(tree, canvasFit(doc))
    out.line("hit.knob", svgIdOf(doc, canvas.hitTest(Point(KNOB_CENTER, KNOB_CENTER))))
    out.line("hit.tile", svgIdOf(doc, canvas.hitTest(Point(TILE_ORIGIN + 1f, TILE_ORIGIN + 1f))))
    out.line("hit.corner", svgIdOf(doc, canvas.hitTest(Point(CANVAS_SIZE - 1f, 1f))))
    out.line("hit.outside", svgIdOf(doc, canvas.hitTest(Point(OUTSIDE, OUTSIDE))))
    out.line("hit.allAtKnob", canvas.hitTestAll(Point(KNOB_CENTER, KNOB_CENTER)).map { id -> svgIdOf(doc, id) })
}

private suspend fun probeRaster(
    out: StringBuilder,
    doc: SvgDocument,
    tilePng: ByteArray,
) {
    val requests = mutableListOf<String>()
    val resolver = probeResolver(tilePng, requests)
    val result = VektorRasterizer.rasterize(doc, IntSize(CANVAS_PX, CANVAS_PX), assetResolver = resolver)
    out.line("raster.size", "${result.bitmap.width}x${result.bitmap.height}")
    out.line("raster.issues", result.issues.map(::formatIssue).sorted())
    out.line("raster.assetRequests", requests.sorted())
    out.line("raster.crc", pixelCrc(result.bitmap))
}

private suspend fun probeSlots(
    out: StringBuilder,
    doc: SvgDocument,
    tilePng: ByteArray,
) {
    val prepared = VektorRasterizer.prepareSvg(doc, probeResolver(tilePng, mutableListOf()))
    val knob = doc.getElementById("knob")?.nodeId ?: error("built document lost #knob")
    val bg = doc.getElementById("bg")?.nodeId ?: error("built document lost #bg")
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
    out.line("slots.kinds", tallyKinds(spliced.tree))
    out.line("slots.frames", spliced.frames.size)
    out.line("slots.elementBoxes", spliced.elementBoxes.values.map(::formatRect))
    out.line("slots.missingAnchors", spliced.missingAnchors.size)
    out.line("slots.unliftable", spliced.unliftableClips.size)
    val painter = CountingSlotPainter()
    val bitmap = ImageBitmap(CANVAS_PX, CANVAS_PX)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), ComposeSize(CANVAS_SIZE, CANVAS_SIZE)) {
        prepared.drawCanvasTree(this, spliced.tree, textMeasurer = null, slotPainter = painter)
    }
    out.line("slots.painted", painter.painted)
    out.line("slots.crc", pixelCrc(bitmap))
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
                is Container -> "Container"
                is ImageLike -> "ImageLike"
                is PathLike -> "PathLike"
                is SlotMarker -> "SlotMarker"
                is TextLike -> "TextLike"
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
        "none"
    } else {
        doc.findById(id)?.id ?: "anonymous"
    }

private fun formatIssue(issue: SvgIssue): String = "${issue.severity}:${issue.message}"

private fun formatRect(rect: Rect): String = "${rect.x},${rect.y},${rect.width},${rect.height}"

private fun pixelCrc(bitmap: ImageBitmap): Long {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    val bytes = ByteBuffer.allocate(pixels.size * BYTES_PER_PIXEL)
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
