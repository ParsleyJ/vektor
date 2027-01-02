package com.parsleyj.vektor.perf

import com.parsleyj.vektor.compose.SvgPreparer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.raster.RasterizeResult
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.hex
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size as VektorSize
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.compose.PreparedSvg
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.CRC32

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

private const val PARSE_SYNTHETIC: String = "parse/synthetic-100"
private const val BUILD_DSL: String = "build/dsl-100"
private const val PROJECT_RENDER_TREE: String = "project/render-tree-100"
private const val DRAW_SYNTHETIC: String = "draw/synthetic-100"
private const val RASTER_SYNTHETIC: String = "raster/synthetic-100"
private const val RASTER_NESTED: String = "raster/nested-images"
private const val RASTER_TEXT: String = "raster/text-labels"
private const val RASTER_TEXT_FREE: String = "raster/text-free-control"

// Synthetic grid: node i sits at ((i * X_STEP) % SPAN, (i * Y_STEP) % SPAN).
private const val GRID_X_STEP: Int = 7
private const val GRID_Y_STEP: Int = 13
private const val GRID_SPAN: Int = 240
private const val CIRCLE_OFFSET: Int = 8
private const val CIRCLE_RADIUS: Float = 6f
private const val RECT_SIDE: Float = 12f
private const val CIRCLE_FILL: String = "#3366cc"
private const val RECT_FILL: String = "#cc6633"

// Label grid: LABEL_COLUMNS per row, LABEL_ASCENT is the control rect's rise above the baseline.
private const val LABEL_COLUMNS: Int = 4
private const val LABEL_COLUMN_WIDTH: Int = 64
private const val LABEL_MARGIN: Int = 4
private const val LABEL_ROW_HEIGHT: Int = 48
private const val LABEL_FIRST_BASELINE: Int = 24
private const val LABEL_ASCENT: Int = 10
private const val NESTED_COLUMNS: Int = 4
private const val NESTED_CELL: Int = 64
private const val INNER_TILE: Int = 5

// SVG text, character for character as first frozen; %d and %s fill in the varying parts.
private const val SVG_OPEN_256: String = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\">"
private const val SVG_CLOSE: String = "</svg>"
private const val SYNTHETIC_CIRCLE: String = "<circle cx=\"%d\" cy=\"%d\" r=\"6\" fill=\"#3366cc\" opacity=\"0.8\"/>"
private const val SYNTHETIC_RECT: String =
    "<rect x=\"%d\" y=\"%d\" width=\"12\" height=\"12\" rx=\"2\" fill=\"#cc6633\" stroke=\"#222222\" stroke-width=\"1\"/>"
private const val LABEL_BACKGROUND: String = "<rect width=\"256\" height=\"256\" fill=\"#f4f4f4\"/>"
private const val LABEL_TEXT: String = "<text x=\"%d\" y=\"%d\" font-size=\"12\" fill=\"#222222\">Label %d</text>"
private const val LABEL_CONTROL_RECT: String = "<rect x=\"%d\" y=\"%d\" width=\"44\" height=\"12\" fill=\"#222222\"/>"
private const val OUTER_HREF: String = NESTED_SCHEME + "outer-%d.svg"
private const val INNER_HREF: String = NESTED_SCHEME + "inner-%d.svg"
private const val HOST_IMAGE: String = "<image href=\"%s\" x=\"%d\" y=\"%d\" width=\"60\" height=\"60\"/>"
private const val TILE_SVG: String =
    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 8 8\">" +
        "<rect width=\"8\" height=\"8\" fill=\"#ff8800\"/></svg>"
private const val INNER_SVG: String =
    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\">" +
        "<rect width=\"10\" height=\"10\" fill=\"#%d%d6699\"/>" +
        "<circle cx=\"5\" cy=\"5\" r=\"%d\" fill=\"#ffffff\"/></svg>"
private const val INNER_IMAGE: String = "<image href=\"%s\" x=\"%d\" y=\"0\" width=\"5\" height=\"5\"/>"
private const val OUTER_SVG: String =
    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 20\">" +
        "<rect width=\"20\" height=\"20\" fill=\"#334455\"/>%s" +
        "<image href=\"" + TILE_HREF + "\" x=\"5\" y=\"10\" width=\"10\" height=\"10\"/></svg>"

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
internal suspend fun allWorkloads(): List<Workload> {
    val syntheticSvg = buildSyntheticSvg(NODE_COUNT)
    val synthetic = VektorParser.parse(syntheticSvg).doc
    val fit = canvasFit(synthetic)
    val tree = ProjectAssembly.pipeline().renderTree(synthetic)
    val canvasTree = ProjectAssembly.pipeline().toCanvas(tree, fit)
    val prepared = SvgPreparer().prepareSvgUnloaded(synthetic)
    val textDoc = VektorParser.parse(labelSvg(withText = true)).doc
    val textFreeDoc = VektorParser.parse(labelSvg(withText = false)).doc
    val assets = nestedAssets()
    val nestedDoc = VektorParser.parse(nestedHostSvg()).doc
    return listOf(
        Workload(PARSE_SYNTHETIC, OPS_PARSE, Op.Suspending { parseOp(syntheticSvg) }, { parseChecksum(syntheticSvg) }),
        Workload(
            BUILD_DSL,
            OPS_BUILD,
            Op.Blocking {
                buildDocument()
                    .root.children.size
                    .toLong()
            },
            { countNodes(buildDocument()) },
        ),
        Workload(PROJECT_RENDER_TREE, OPS_RENDER_TREE, Op.Blocking { ProjectAssembly.pipeline().renderTree(synthetic).size.toLong() }, {
            countRenderables(ProjectAssembly.pipeline().renderTree(synthetic))
        }),
        // No standalone toCanvas workload: see "dropped" in verification/policy/perf.json.
        drawWorkload(prepared, canvasTree),
        rasterWorkload(RASTER_SYNTHETIC, OPS_RASTER) { VektorRasterizer.rasterize(synthetic, PixelSize(RENDER_PX, RENDER_PX)) },
        rasterWorkload(RASTER_NESTED, OPS_RASTER_NESTED) {
            VektorRasterizer.rasterize(nestedDoc, PixelSize(RENDER_PX, RENDER_PX), assetResolver = mapResolver(assets))
        },
        rasterWorkload(RASTER_TEXT, OPS_RASTER_TEXT) { VektorRasterizer.rasterize(textDoc, PixelSize(RENDER_PX, RENDER_PX)) },
        rasterWorkload(
            RASTER_TEXT_FREE,
            OPS_RASTER_TEXT_FREE,
        ) { VektorRasterizer.rasterize(textFreeDoc, PixelSize(RENDER_PX, RENDER_PX)) },
    ) + slotWorkloads() + paintServerWorkloads()
}

/** Draw into one persistent bitmap, reusing one draw scope; the checksum draws once on a fresh bitmap. */
private fun drawWorkload(prepared: PreparedSvg, canvasTree: List<Renderable>): Workload {
    val scope = CanvasDrawScope()
    val canvas = Canvas(ImageBitmap(RENDER_PX, RENDER_PX))
    val size = Size(RENDER_SIZE, RENDER_SIZE)
    return Workload(
        name = DRAW_SYNTHETIC,
        opsPerSample = OPS_DRAW,
        op =
            Op.Blocking {
                scope.draw(Density(1f), LayoutDirection.Ltr, canvas, size) {
                    prepared.drawCanvasTree(this, canvasTree, textMeasurer = null)
                }
                canvasTree.size.toLong()
            },
        checksum = {
            val bitmap = ImageBitmap(RENDER_PX, RENDER_PX)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
                prepared.drawCanvasTree(this, canvasTree, textMeasurer = null)
            }
            pixelCrc(bitmap)
        },
    )
}

internal fun rasterWorkload(
    name: String,
    opsPerSample: Int,
    rasterize: suspend () -> RasterizeResult,
): Workload =
    Workload(
        name = name,
        opsPerSample = opsPerSample,
        op =
            Op.Suspending {
                val result = rasterize()
                result.bitmap.size.width.toLong() + result.issues.size
            },
        checksum = {
            val result = rasterize()
            mix(pixelCrc(result.bitmap), result.issues.size.toLong())
        },
    )

private suspend fun parseOp(svg: String): Long {
    val parsed = VektorParser.parse(svg)
    return parsed.doc.root.children.size
        .toLong() + parsed.issues.size
}

private suspend fun parseChecksum(svg: String): Long {
    val parsed = VektorParser.parse(svg)
    return mix(countNodes(parsed.doc), parsed.issues.size.toLong())
}

private fun buildDocument(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, RENDER_SIZE, RENDER_SIZE)) {
            for (index in 0 until NODE_COUNT) {
                val x = ((index * GRID_X_STEP) % GRID_SPAN).toFloat()
                val y = ((index * GRID_Y_STEP) % GRID_SPAN).toFloat()
                if (index % 2 == 0) {
                    circle(
                        cx = x + CIRCLE_OFFSET,
                        cy = y + CIRCLE_OFFSET,
                        r = CIRCLE_RADIUS,
                        style = Style(fill = Paint.Solid(hex(CIRCLE_FILL))),
                    )
                } else {
                    rect(x = x, y = y, width = RECT_SIDE, height = RECT_SIDE, style = Style(fill = Paint.Solid(hex(RECT_FILL))))
                }
            }
        }
    }

/** The synthetic 100-node document of the library's in-tree PerfProbe, character for character. */
internal fun buildSyntheticSvg(nodeCount: Int): String =
    buildString {
        append(SVG_OPEN_256)
        for (i in 0 until nodeCount) {
            val x = (i * GRID_X_STEP) % GRID_SPAN
            val y = (i * GRID_Y_STEP) % GRID_SPAN
            if (i % 2 == 0) {
                append(svgText(SYNTHETIC_CIRCLE, x + CIRCLE_OFFSET, y + CIRCLE_OFFSET))
            } else {
                append(svgText(SYNTHETIC_RECT, x, y))
            }
        }
        append(SVG_CLOSE)
    }

/** Labels laid out on a grid; the text-free control puts a rect of similar size where each label would be. */
private fun labelSvg(withText: Boolean): String =
    buildString {
        append(SVG_OPEN_256)
        append(LABEL_BACKGROUND)
        for (i in 0 until TEXT_LABELS) {
            val x = (i % LABEL_COLUMNS) * LABEL_COLUMN_WIDTH + LABEL_MARGIN
            val y = (i / LABEL_COLUMNS) * LABEL_ROW_HEIGHT + LABEL_FIRST_BASELINE
            if (withText) {
                append(svgText(LABEL_TEXT, x, y, i))
            } else {
                append(svgText(LABEL_CONTROL_RECT, x, y - LABEL_ASCENT))
            }
        }
        append(SVG_CLOSE)
    }

/** A host with [NESTED_OUTER] SVG images, each holding [NESTED_INNER] SVG images and one PNG tile. */
private fun nestedHostSvg(): String =
    buildString {
        append(SVG_OPEN_256)
        for (i in 0 until NESTED_OUTER) {
            val x = (i % NESTED_COLUMNS) * NESTED_CELL
            val y = (i / NESTED_COLUMNS) * NESTED_CELL
            append(svgText(HOST_IMAGE, svgText(OUTER_HREF, i), x, y))
        }
        append(SVG_CLOSE)
    }

private suspend fun nestedAssets(): Map<String, ByteArray> {
    val tileDoc = VektorParser.parse(TILE_SVG).doc
    val assets = LinkedHashMap<String, ByteArray>()
    assets[TILE_HREF] = VektorRasterizer.rasterizeToPng(tileDoc, PixelSize(TILE_PX, TILE_PX))
    for (j in 0 until NESTED_INNER) {
        assets[svgText(INNER_HREF, j)] = svgText(INNER_SVG, (j + 1) * 2, j, j + 1).encodeToByteArray()
    }
    for (i in 0 until NESTED_OUTER) {
        val inner =
            (0 until NESTED_INNER).joinToString("") { j ->
                svgText(INNER_IMAGE, svgText(INNER_HREF, (i + j) % NESTED_INNER), j * INNER_TILE)
            }
        assets[svgText(OUTER_HREF, i)] = svgText(OUTER_SVG, inner).encodeToByteArray()
    }
    return assets
}

/** Fills [template]'s `%d`/`%s` slots; [Locale.ROOT] keeps digits ASCII on every host. */
internal fun svgText(
    template: String,
    vararg values: Any,
): String = String.format(Locale.ROOT, template, *values)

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
