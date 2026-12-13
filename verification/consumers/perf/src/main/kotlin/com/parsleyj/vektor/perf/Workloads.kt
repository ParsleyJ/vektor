package com.parsleyj.vektor.perf

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.RasterizeResult
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.walk
import com.parsleyj.vektor.core.style.Style
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.util.zip.CRC32
import com.parsleyj.vektor.core.geometry.Size as VektorSize

private const val NODE_COUNT: Int = 100
private const val RENDER_PX: Int = 256
private const val RENDER_SIZE: Float = 256f
private const val BYTES_PER_PIXEL: Int = 4
private const val TEXT_LABELS: Int = 20
private const val NESTED_OUTER: Int = 12
private const val NESTED_INNER: Int = 4
private const val NESTED_SCHEME: String = "perf://"
private const val TILE_HREF: String = "perf://tile.png"
private const val TILE_PX: Int = 8

// Ops per sample, chosen so one warm sample takes 1 to 10 ms on the reference host (macOS arm64).
private const val OPS_PARSE: Int = 10
private const val OPS_BUILD: Int = 200
private const val OPS_RENDER_TREE: Int = 40
private const val OPS_DRAW: Int = 15
private const val OPS_RASTER: Int = 10
private const val OPS_RASTER_NESTED: Int = 2
private const val OPS_RASTER_TEXT: Int = 6
private const val OPS_RASTER_TEXT_FREE: Int = 50

/** Every workload in run order. Fixtures are built here, outside timing. */
internal fun allWorkloads(): List<Workload> {
    val syntheticSvg = buildSyntheticSvg(NODE_COUNT)
    val synthetic = runBlocking { VektorParser.parse(syntheticSvg).doc }
    val fit = canvasFit(synthetic)
    val tree = VektorPipeline.renderTree(synthetic)
    val canvasTree = VektorPipeline.toCanvas(tree, fit)
    val textDoc = runBlocking { VektorParser.parse(labelSvg(withText = true)).doc }
    val textFreeDoc = runBlocking { VektorParser.parse(labelSvg(withText = false)).doc }
    val assets = nestedAssets()
    val nestedDoc = runBlocking { VektorParser.parse(nestedHostSvg()).doc }
    return listOf(
        Workload("parse/synthetic-100", OPS_PARSE, { parseOp(syntheticSvg) }, { parseChecksum(syntheticSvg) }),
        Workload("build/dsl-100", OPS_BUILD, {
            buildDocument()
                .root.children.size
                .toLong()
        }, { countNodes(buildDocument()) }),
        Workload("project/render-tree-100", OPS_RENDER_TREE, { VektorPipeline.renderTree(synthetic).size.toLong() }, {
            countRenderables(VektorPipeline.renderTree(synthetic))
        }),
        // No standalone toCanvas workload: see "dropped" in verification/policy/perf.json.
        drawWorkload(canvasTree),
        rasterWorkload("raster/synthetic-100", OPS_RASTER) { VektorRasterizer.rasterize(synthetic, IntSize(RENDER_PX, RENDER_PX)) },
        rasterWorkload("raster/nested-images", OPS_RASTER_NESTED) {
            VektorRasterizer.rasterize(nestedDoc, IntSize(RENDER_PX, RENDER_PX), assetResolver = mapResolver(assets))
        },
        rasterWorkload("raster/text-labels", OPS_RASTER_TEXT) { VektorRasterizer.rasterize(textDoc, IntSize(RENDER_PX, RENDER_PX)) },
        rasterWorkload(
            "raster/text-free-control",
            OPS_RASTER_TEXT_FREE,
        ) { VektorRasterizer.rasterize(textFreeDoc, IntSize(RENDER_PX, RENDER_PX)) },
    ) + slotWorkloads()
}

/** Draw into one persistent bitmap, reusing one draw scope; the checksum draws once on a fresh bitmap. */
private fun drawWorkload(canvasTree: List<Renderable>): Workload {
    val scope = CanvasDrawScope()
    val canvas = Canvas(ImageBitmap(RENDER_PX, RENDER_PX))
    val size = Size(RENDER_SIZE, RENDER_SIZE)
    return Workload(
        name = "draw/synthetic-100",
        opsPerSample = OPS_DRAW,
        op = {
            scope.draw(Density(1f), LayoutDirection.Ltr, canvas, size) {
                VektorRasterizer.draw(this, canvasTree, textMeasurer = null)
            }
            canvasTree.size.toLong()
        },
        checksum = {
            val bitmap = ImageBitmap(RENDER_PX, RENDER_PX)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
                VektorRasterizer.draw(this, canvasTree, textMeasurer = null)
            }
            pixelCrc(bitmap)
        },
    )
}

private fun rasterWorkload(
    name: String,
    opsPerSample: Int,
    rasterize: suspend () -> RasterizeResult,
): Workload =
    Workload(
        name = name,
        opsPerSample = opsPerSample,
        op = {
            val result = runBlocking { rasterize() }
            result.bitmap.width.toLong() + result.issues.size
        },
        checksum = {
            val result = runBlocking { rasterize() }
            mix(pixelCrc(result.bitmap), result.issues.size.toLong())
        },
    )

private fun parseOp(svg: String): Long {
    val parsed = runBlocking { VektorParser.parse(svg) }
    return parsed.doc.root.children.size
        .toLong() + parsed.issues.size
}

private fun parseChecksum(svg: String): Long {
    val parsed = runBlocking { VektorParser.parse(svg) }
    return mix(countNodes(parsed.doc), parsed.issues.size.toLong())
}

private fun buildDocument(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, RENDER_SIZE, RENDER_SIZE)) {
            for (index in 0 until NODE_COUNT) {
                val x = ((index * 7) % 240).toFloat()
                val y = ((index * 13) % 240).toFloat()
                if (index % 2 == 0) {
                    circle(cx = x + 8f, cy = y + 8f, r = 6f, style = Style(fill = Paint.Solid(hex("#3366cc"))))
                } else {
                    rect(x = x, y = y, width = 12f, height = 12f, style = Style(fill = Paint.Solid(hex("#cc6633"))))
                }
            }
        }
    }

/** The synthetic 100-node document of the library's in-tree PerfProbe, character for character. */
private fun buildSyntheticSvg(nodeCount: Int): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\">")
        for (i in 0 until nodeCount) {
            val x = (i * 7) % 240
            val y = (i * 13) % 240
            if (i % 2 == 0) {
                append("<circle cx=\"${x + 8}\" cy=\"${y + 8}\" r=\"6\" fill=\"#3366cc\" opacity=\"0.8\"/>")
            } else {
                append(
                    "<rect x=\"$x\" y=\"$y\" width=\"12\" height=\"12\" rx=\"2\" " +
                        "fill=\"#cc6633\" stroke=\"#222222\" stroke-width=\"1\"/>",
                )
            }
        }
        append("</svg>")
    }

/** Labels laid out on a grid; the text-free control puts a rect of similar size where each label would be. */
private fun labelSvg(withText: Boolean): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\">")
        append("<rect width=\"256\" height=\"256\" fill=\"#f4f4f4\"/>")
        for (i in 0 until TEXT_LABELS) {
            val x = (i % 4) * 64 + 4
            val y = (i / 4) * 48 + 24
            if (withText) {
                append("<text x=\"$x\" y=\"$y\" font-size=\"12\" fill=\"#222222\">Label $i</text>")
            } else {
                append("<rect x=\"$x\" y=\"${y - 10}\" width=\"44\" height=\"12\" fill=\"#222222\"/>")
            }
        }
        append("</svg>")
    }

/** A host with [NESTED_OUTER] SVG images, each holding [NESTED_INNER] SVG images and one PNG tile. */
private fun nestedHostSvg(): String =
    buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\">")
        for (i in 0 until NESTED_OUTER) {
            val x = (i % 4) * 64
            val y = (i / 4) * 64
            append("<image href=\"${NESTED_SCHEME}outer-$i.svg\" x=\"$x\" y=\"$y\" width=\"60\" height=\"60\"/>")
        }
        append("</svg>")
    }

private fun nestedAssets(): Map<String, ByteArray> {
    val tileDoc =
        runBlocking {
            VektorParser
                .parse(
                    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 8 8\">" +
                        "<rect width=\"8\" height=\"8\" fill=\"#ff8800\"/></svg>",
                ).doc
        }
    val assets = LinkedHashMap<String, ByteArray>()
    assets[TILE_HREF] = runBlocking { VektorRasterizer.rasterizeToPng(tileDoc, IntSize(TILE_PX, TILE_PX)) }
    for (j in 0 until NESTED_INNER) {
        assets["${NESTED_SCHEME}inner-$j.svg"] =
            (
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\">" +
                    "<rect width=\"10\" height=\"10\" fill=\"#${(j + 1) * 2}${j}6699\"/>" +
                    "<circle cx=\"5\" cy=\"5\" r=\"${j + 1}\" fill=\"#ffffff\"/></svg>"
            ).encodeToByteArray()
    }
    for (i in 0 until NESTED_OUTER) {
        val inner =
            (0 until NESTED_INNER).joinToString("") { j ->
                "<image href=\"${NESTED_SCHEME}inner-${(i + j) % NESTED_INNER}.svg\" x=\"${j * 5}\" y=\"0\" width=\"5\" height=\"5\"/>"
            }
        assets["${NESTED_SCHEME}outer-$i.svg"] =
            (
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 20\">" +
                    "<rect width=\"20\" height=\"20\" fill=\"#334455\"/>$inner" +
                    "<image href=\"$TILE_HREF\" x=\"5\" y=\"10\" width=\"10\" height=\"10\"/></svg>"
            ).encodeToByteArray()
    }
    return assets
}

/** A fresh resolver per call, so no cache keyed on the resolver instance can serve a later op. */
private fun mapResolver(assets: Map<String, ByteArray>): AssetResolver = AssetResolver { href -> assets[href] }

internal fun canvasFit(doc: SvgDocument): Affine {
    val viewBox = doc.root.viewBox ?: Rect(0f, 0f, RENDER_SIZE, RENDER_SIZE)
    return viewBoxFit(viewBox, VektorSize(RENDER_SIZE, RENDER_SIZE), PreserveAspectRatio.DEFAULT)
}

internal fun countRenderables(tree: List<Renderable>): Long {
    var count = 0L
    tree.walk(Affine.identity()) { _, _ -> count += 1 }
    return count
}

private fun countNodes(doc: SvgDocument): Long {
    var count = 0L
    doc.walk { count += 1 }
    return count
}

private fun pixelCrc(bitmap: ImageBitmap): Long {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    val bytes = ByteBuffer.allocate(pixels.size * BYTES_PER_PIXEL)
    bytes.asIntBuffer().put(pixels)
    val crc = CRC32()
    crc.update(bytes.array())
    return crc.value
}
