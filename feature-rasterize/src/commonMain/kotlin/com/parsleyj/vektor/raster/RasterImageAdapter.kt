package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.style.FontStyle as SvgFontStyle
import com.parsleyj.vektor.feature.rasterize.outbound.render.FontFaceData
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterFormat
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterImageImpl
import com.parsleyj.vektor.feature.rasterize.outbound.render.fontLookupOf
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.RenderTextMeasureCache
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.render.assembly.RenderAssembly
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit

/** Builds the drawing module's lookup from the Compose-free [RasterFontResolver]. */
@InternalVektorApi public fun rasterFontLookup(resolver: RasterFontResolver): FontLookup =
    fontLookupOf { family, weight, italic ->
        val style =
            if (italic) {
                SvgFontStyle.ITALIC
            } else {
                SvgFontStyle.NORMAL
            }
        resolver.resolve(family = family, weight = FontWeight(weight = weight), style = style)?.let { data ->
            FontFaceData(identity = data.identity, bytes = data.toByteArray())
        }
    }

/** Maps the public output format to the outbound encoder's format. */
@InternalVektorApi public fun ImageFormat.toRasterFormat(): RasterFormat =
    when (this) {
        ImageFormat.PNG -> RasterFormat.PNG
        ImageFormat.WEBP -> RasterFormat.WEBP
        ImageFormat.JPEG -> RasterFormat.JPEG
    }

/** The public [RasterImage] over an outbound [RasterImageImpl]. */
@InternalVektorApi public class RasterImageAdapter(
    public val backing: RasterImageImpl,
) : RasterImage {
    override val size: PixelSize get() = PixelSize(width = backing.width, height = backing.height)

    override fun pixelAt(
        x: Int,
        y: Int,
    ): ArgbColor = ArgbColor(argb = backing.pixelAt(x = x, y = y))

    override fun readPixels(): RasterPixels =
        rasterPixelsOf(data = backing.readPixels(), size = size)

    override fun encode(
        format: ImageFormat,
        quality: Int,
    ): EncodedImage = encodedImageOf(data = backing.encode(format = format.toRasterFormat(), quality = quality))
}

@InternalVektorApi public fun VektorRasterizer.preparedSvg(
    viewBox: Rect?,
    tree: List<Renderable>,
    resolved: SvgDocument,
    dependsOnFontResolver: Boolean = false,
): PreparedSvg =
    PreparedSvg(
        viewBox = viewBox,
        tree = tree,
        resolved = resolved,
        dependsOnFontResolver = dependsOnFontResolver,
        fitTree = { tree, fit -> pipeline.toCanvas(tree = tree, fit = fit) },
        renderer = treeRenderer,
        toDocument = ::inverseFit,
    )

@InternalVektorApi public fun documentsOf(projectionCache: ProjectionCache): DocumentProjectionCache =
    RenderAssembly.documentsOf(holder = projectionCache)

@InternalVektorApi public fun checkedTextMeasureCache(textMeasureCache: TextMeasureCache): TextMeasureCache {
    require(value = textMeasureCache is RenderTextMeasureCache) {
        "textMeasureCache must come from the render module's textMeasureCache() factory"
    }
    return textMeasureCache
}

@InternalVektorApi public class IssueCollector(
    private val forward: (SvgIssue) -> Unit,
) {
    private val collected = mutableListOf<SvgIssue>()
    public val issues: List<SvgIssue> get() = collected.toList()

    public fun report(issue: SvgIssue) {
        collected += issue
        forward(issue)
    }
}
