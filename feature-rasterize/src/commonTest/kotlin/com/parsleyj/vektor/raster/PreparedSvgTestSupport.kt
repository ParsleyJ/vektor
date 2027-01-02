package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.feature.rasterize.outbound.render.PreparedData
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter
import com.parsleyj.vektor.infra.draw.assembly.TreeRenderer
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.render.inbound.facade.inverseFit

/** Test-only counterpart of the PreparedSvg seam, kept in `:feature-rasterize` so raster tests can draw trees. */
internal class PreparedSvg(
    val viewBox: Rect?,
    val tree: List<Renderable>,
    val resolved: SvgDocument,
    val dependsOnFontResolver: Boolean = false,
    private val fitTree: (List<Renderable>, Affine) -> List<Renderable>,
    private val renderer: TreeRenderer,
    private val toDocument: (Affine) -> Affine,
) {
    fun draw(
        scope: DrawScope,
        fit: Affine,
        textMeasurer: TextMeasurer?,
        fontResolver: FontLookup? = null,
        effects: ShaderEffects = shaderEffectsOf(),
        timeSeconds: Float = 0f,
        onIssue: (SvgIssue) -> Unit = {},
    ) {
        renderer.draw(
            scope = scope,
            tree = fitTree(tree, fit),
            textMeasurer = textMeasurer,
            fontResolver = fontResolver,
            slotPainter = null,
            initialAmbientScale = 1f,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = toDocument(fit),
            timeSeconds = timeSeconds,
        )
    }

    fun drawCanvasTree(
        scope: DrawScope,
        canvasTree: List<Renderable>,
        textMeasurer: TextMeasurer?,
        fontResolver: FontLookup? = null,
        slotPainter: SlotPainter? = null,
        initialAmbientScale: Float = 1f,
        effects: ShaderEffects = shaderEffectsOf(),
        onIssue: (SvgIssue) -> Unit = {},
        fit: Affine = Affine.identity(),
        timeSeconds: Float = 0f,
    ) {
        renderer.draw(
            scope = scope,
            tree = canvasTree,
            textMeasurer = textMeasurer,
            fontResolver = fontResolver,
            slotPainter = slotPainter,
            initialAmbientScale = initialAmbientScale,
            effects = effects,
            onIssue = onIssue,
            canvasToDocument = toDocument(fit),
            timeSeconds = timeSeconds,
        )
    }

    fun canvasTree(fit: Affine): List<Renderable> = fitTree(tree, fit)
}

internal suspend fun VektorRasterizer.prepareSvg(
    document: SvgDocument,
    resolver: AssetResolver,
    onIssue: (SvgIssue) -> Unit = {},
    fontResolver: FontLookup? = null,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
): PreparedSvg =
    preparedSvg(
        prepared =
            engine.prepare(
                document = document,
                resolver = resolver,
                onIssue = onIssue,
                fontLookup = fontResolver,
                maxCreatedElements = maxCreatedElements,
                imageDecoder = imageDecoder,
            ),
    )

internal fun VektorRasterizer.prepareSvgUnloaded(
    document: SvgDocument,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    onIssue: (SvgIssue) -> Unit = {},
): PreparedSvg =
    PreparedSvg(
        viewBox = document.root.viewBox,
        tree =
            engine.projectUnloaded(
                document = document,
                budget = CreationBudget(maxCreatedElements = maxCreatedElements),
                onIssue = onIssue,
            ),
        resolved = document,
        dependsOnFontResolver = false,
        fitTree = { tree, fit -> pipeline.toCanvas(tree = tree, fit = fit) },
        renderer = treeRenderer,
        toDocument = ::inverseFit,
    )

internal fun VektorRasterizer.prepareSvgUnloaded(
    document: SvgDocument,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit = {},
): PreparedSvg =
    PreparedSvg(
        viewBox = document.root.viewBox,
        tree =
            engine.projectUnloaded(
                document = document,
                budget = budget,
                onIssue = onIssue,
            ),
        resolved = document,
        dependsOnFontResolver = false,
        fitTree = { tree, fit -> pipeline.toCanvas(tree = tree, fit = fit) },
        renderer = treeRenderer,
        toDocument = ::inverseFit,
    )

private fun VektorRasterizer.preparedSvg(prepared: PreparedData): PreparedSvg =
    PreparedSvg(
        viewBox = prepared.viewBox,
        tree = prepared.tree,
        resolved = prepared.resolved,
        dependsOnFontResolver = prepared.dependsOnFontResolver,
        fitTree = { tree, fit -> pipeline.toCanvas(tree = tree, fit = fit) },
        renderer = treeRenderer,
        toDocument = ::inverseFit,
    )
