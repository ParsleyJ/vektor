package com.parsleyj.vektor.perf

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly

private const val PROJECT_PAINT_SERVERS: String = "project/paint-servers"
private const val RASTER_PAINT_SERVERS: String = "raster/paint-servers"

// Ops per sample, chosen so one warm sample takes 1 to 10 ms on the reference host, as in Workloads.kt.
private const val OPS_PROJECT_PAINT: Int = 40
private const val OPS_RASTER_PAINT: Int = 2

private const val RASTER_PX: Int = 256
private const val SHAPE_COUNT: Int = 24
private const val COLUMNS: Int = 6
private const val COLUMN_WIDTH: Int = 42
private const val ROW_HEIGHT: Int = 62
private const val MARGIN: Int = 6
private const val CIRCLE_INSET: Int = 16

/** Root colours are `n / COLOR_STEPS`: exact floats, and more of them than one process runs ops. */
private const val COLOR_STEPS: Float = 1_048_576f

/** Every server below takes its stops from `ramp`, whose first stop is the root's `color`. */
private const val PAINT_OPEN: String =
    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 256 256\" color=\"#3366cc\"><defs>" +
        "<linearGradient id=\"ramp\"><stop offset=\"0\" stop-color=\"currentColor\"/>" +
        "<stop offset=\"0.6\" stop-color=\"#ffcc00\" stop-opacity=\"0.8\"/><stop offset=\"1\" stop-color=\"#cc3333\"/></linearGradient>" +
        "<linearGradient id=\"linear-box\" href=\"#ramp\" gradientTransform=\"rotate(30 0.5 0.5)\"/>" +
        "<linearGradient id=\"linear-user\" href=\"#linear-box\" gradientUnits=\"userSpaceOnUse\"" +
        " x1=\"0\" y1=\"0\" x2=\"40\" y2=\"20\" spreadMethod=\"reflect\"/>" +
        "<radialGradient id=\"radial-box\" href=\"#ramp\" cx=\"0.5\" cy=\"0.5\" r=\"0.3\" fx=\"0.4\" fy=\"0.4\" spreadMethod=\"repeat\"/>" +
        "<radialGradient id=\"radial-user\" href=\"#ramp\" gradientUnits=\"userSpaceOnUse\" cx=\"128\" cy=\"128\" r=\"60\"" +
        " gradientTransform=\"translate(8 4) scale(1 0.5)\" spreadMethod=\"reflect\"/>" +
        "<pattern id=\"pattern-user\" width=\"12\" height=\"12\" patternUnits=\"userSpaceOnUse\" patternTransform=\"rotate(20)\">" +
        "<rect width=\"12\" height=\"12\" fill=\"url(#linear-box)\"/>" +
        "<circle cx=\"6\" cy=\"6\" r=\"4\" fill=\"url(#radial-box)\" stroke=\"#222222\"/></pattern>" +
        "<pattern id=\"pattern-box\" width=\"0.25\" height=\"0.25\" patternContentUnits=\"objectBoundingBox\"" +
        " patternTransform=\"skewX(10)\">" +
        "<rect width=\"0.15\" height=\"0.15\" fill=\"url(#linear-box)\"/>" +
        "<path d=\"M0.15 0.15h0.1v0.1h-0.1z\" fill=\"url(#radial-box)\"/></pattern></defs>"
private const val PAINT_CLOSE: String = "</svg>"
private const val PAINT_RECT: String =
    "<rect x=\"%d\" y=\"%d\" width=\"32\" height=\"48\" fill=\"url(#%s)\" stroke=\"url(#%s)\" stroke-width=\"5\"/>"
private const val PAINT_CIRCLE: String = "<circle cx=\"%d\" cy=\"%d\" r=\"16\" fill=\"url(#%s)\" stroke=\"url(#%s)\" stroke-width=\"5\"/>"

/** The servers the shapes refer to; each one fills four shapes and strokes four others. */
private enum class PaintServer(
    val id: String,
) {
    LINEAR_BOX("linear-box"),
    RADIAL_USER("radial-user"),
    PATTERN_USER("pattern-user"),
    LINEAR_USER("linear-user"),
    RADIAL_BOX("radial-box"),
    PATTERN_BOX("pattern-box"),
}

/**
 * The gradient and pattern rows, both on [paintServerSvg]. The projection row projects a recoloured
 * document per op, so no paint comes from a cache. The raster row draws one unchanged document, like
 * the other raster rows: the projection cache answers for its paints, and each op builds every brush.
 */
internal suspend fun paintServerWorkloads(): List<Workload> {
    val doc = VektorParser.parse(paintServerSvg()).doc
    val recoloured = RecolouredDocuments(doc)
    return listOf(
        Workload(
            name = PROJECT_PAINT_SERVERS,
            opsPerSample = OPS_PROJECT_PAINT,
            op = Op.Blocking { ProjectAssembly.pipeline().renderTree(recoloured.next()).size.toLong() },
            checksum = { paintChecksum(ProjectAssembly.pipeline().renderTree(doc)) },
        ),
        rasterWorkload(RASTER_PAINT_SERVERS, OPS_RASTER_PAINT) { VektorRasterizer.rasterize(doc, PixelSize(RASTER_PX, RASTER_PX)) },
    )
}

/**
 * Versions of [base] that differ in the root's `color`. Every node inherits it and every paint
 * server's stops read it, so no version may be served a projection made for another one.
 */
internal class RecolouredDocuments(
    private val base: SvgDocument,
) {
    private var version: Int = 0

    internal fun next(): SvgDocument {
        version += 1
        val color = Color.Resolved(r = version / COLOR_STEPS, g = 0f, b = 0f, a = 1f)
        return base.set(base.root.nodeId, Attributes.Style, base.root.style.copy(color = color))
    }
}

/** Rects and circles on a grid, each filled by one paint server and stroked by the next one in [PaintServer]. */
internal fun paintServerSvg(): String =
    buildString {
        append(PAINT_OPEN)
        for (i in 0 until SHAPE_COUNT) {
            val x = (i % COLUMNS) * COLUMN_WIDTH + MARGIN
            val y = (i / COLUMNS) * ROW_HEIGHT + MARGIN
            val fill = PaintServer.entries[i % PaintServer.entries.size].id
            val stroke = PaintServer.entries[(i + 1) % PaintServer.entries.size].id
            if ((i + i / COLUMNS) % 2 == 0) {
                append(svgText(PAINT_RECT, x, y, fill, stroke))
            } else {
                append(svgText(PAINT_CIRCLE, x + CIRCLE_INSET, y + CIRCLE_INSET, fill, stroke))
            }
        }
        append(PAINT_CLOSE)
    }

/** The resolved fill and stroke of every path in [tree], in paint order; not the paints inside a pattern's tile. */
internal fun pathPaints(tree: List<Renderable>): List<ResolvedPaint> {
    val paints = mutableListOf<ResolvedPaint>()
    tree.walk(Affine.identity()) { node, _ ->
        when (node) {
            is PathLike -> paints += listOfNotNull(node.fill, node.stroke?.paint)

            is Container,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> Unit
        }
    }
    return paints
}

/** Digests the resolved paints: kind, geometry, transform, stops and opacity, and the same for a pattern's content. */
internal fun paintChecksum(tree: List<Renderable>): Long =
    digest(listOf(countRenderables(tree)) + pathPaints(tree).map { paint -> paintDigest(paint) })

private fun paintDigest(paint: ResolvedPaint): Long =
    when (paint) {
        ResolvedPaint.None -> {
            0L
        }

        is ResolvedPaint.Solid -> {
            hashDigest(paint.color)
        }

        is ResolvedPaint.Linear -> {
            hashDigest(paint.from, paint.to, paint.stops, paint.transform, paint.spread.name, paint.alpha)
        }

        is ResolvedPaint.Radial -> {
            hashDigest(
                paint.center,
                paint.radius,
                paint.focal ?: paint.center,
                paint.focalRadius,
                paint.stops,
                paint.transform,
                paint.spread.name,
                paint.alpha,
            )
        }

        is ResolvedPaint.Pattern -> {
            mix(hashDigest(paint.tileRect, paint.transform, paint.alpha), paintChecksum(paint.tile))
        }
    }

/** Digests [parts] by hash code; pass values and strings only, since an enum's hash differs per process. */
private fun hashDigest(vararg parts: Any): Long = digest(parts.map { part -> part.hashCode().toLong() })
