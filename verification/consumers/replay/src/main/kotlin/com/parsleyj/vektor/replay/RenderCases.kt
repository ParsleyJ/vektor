package com.parsleyj.vektor.replay

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.PreparedSvg
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File
import androidx.compose.ui.geometry.Size as ComposeSize
import com.parsleyj.vektor.core.geometry.Size as VektorSize

private const val SCENE_WIDTH_PX: Int = 200
private const val SCENE_HEIGHT_PX: Int = 100
private const val ASSET_WIDTH_PX: Int = 100
private const val ASSET_HEIGHT_PX: Int = 50
private const val TEXT_WIDTH_PX: Int = 80
private const val TEXT_HEIGHT_PX: Int = 40
private const val SLOW_FIXTURE: String = "slow.svg"

/** How the text case picks a measurer for `VektorRasterizer.draw`. */
private enum class MeasurerChoice {
    PlatformDefault,
    ExplicitNull,
    ExplicitInstance,
}

/** Projection-cache axes reachable through `rasterize`: document, resolver, view, definition, font resolver. */
internal suspend fun sceneCacheAxes(
    fixture: File,
    trace: Trace,
) {
    val doc = parseFixture(fixture, "input.svg")
    val variant = parseFixture(fixture, "variant.svg")
    val resolverA = FixtureResolver(fixture, "resolver-a", trace)
    val resolverB = FixtureResolver(fixture, "resolver-b", trace)
    val fontsOne = RecordingFonts("fonts-1", trace)
    val fontsTwo = RecordingFonts("fonts-2", trace)
    sceneRaster(trace, "first", doc, resolverA)
    sceneRaster(trace, "same-document-same-resolver", doc, resolverA)
    sceneRaster(trace, "replaced-resolver", doc, resolverB)
    sceneRaster(trace, "view-left", doc, resolverA, viewId = "left")
    sceneRaster(trace, "view-right", doc, resolverA, viewId = "right")
    sceneRaster(trace, "changed-definition", variant, resolverA)
    sceneRaster(trace, "font-resolver-1", doc, resolverA, fonts = fontsOne)
    sceneRaster(trace, "font-resolver-1-again", doc, resolverA, fonts = fontsOne)
    sceneRaster(trace, "font-resolver-2", doc, resolverA, fonts = fontsTwo)
}

/** Reserved geometry before load, resolver calls and failures, nested and recursive SVG, delay and cancellation. */
internal suspend fun assetFirstFrame(
    fixture: File,
    trace: Trace,
) {
    val doc = parseFixture(fixture, "input.svg")
    val unloadedIssues = mutableListOf<SvgIssue>()
    val unloaded = VektorRasterizer.prepareSvgUnloaded(doc, onIssue = { issue -> unloadedIssues += issue })
    issueRows(trace, "unloaded", "issue", unloadedIssues)
    treeRows(trace, "unloaded", doc, unloaded.tree)

    val loaded =
        VektorRasterizer.prepareSvg(
            doc,
            FixtureResolver(fixture, "load", trace),
            onIssue = { issue -> trace.add("load", "callback", formatIssue(issue)) },
        )
    trace.add("load", "depends-on-font-resolver", loaded.dependsOnFontResolver.toString())
    treeRows(trace, "loaded", doc, loaded.tree)

    val raster =
        VektorRasterizer.rasterize(
            doc,
            IntSize(ASSET_WIDTH_PX, ASSET_HEIGHT_PX),
            assetResolver = FixtureResolver(fixture, "raster", trace),
        )
    issueRows(trace, "raster", "issue", raster.issues)
    trace.add("raster", "pixels", pixelHash(raster.bitmap))

    delayedLoad(fixture, trace)
    cancelledLoad(fixture, trace)
}

/** Headless default vs explicit measurer vs explicit null, with and without text. */
internal suspend fun textDefaultAndExplicit(
    fixture: File,
    trace: Trace,
) {
    val explicit =
        TextMeasurer(
            defaultFontFamilyResolver = createFontFamilyResolver(),
            defaultDensity = Density(1f),
            defaultLayoutDirection = LayoutDirection.Ltr,
        )
    listOf("text.svg", "notext.svg").forEach { name ->
        val doc = parseFixture(fixture, name)
        val result = VektorRasterizer.rasterize(doc, IntSize(TEXT_WIDTH_PX, TEXT_HEIGHT_PX))
        issueRows(trace, "$name.headless", "issue", result.issues)
        trace.add("$name.headless", "pixels", pixelHash(result.bitmap))
        val prepared = VektorRasterizer.prepareSvg(doc, AssetResolver { null })
        MeasurerChoice.entries.forEach { choice ->
            trace.add("$name.draw", choice.name, pixelHash(drawWith(prepared, choice, explicit)))
        }
    }
}

private suspend fun sceneRaster(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    resolver: AssetResolver,
    viewId: String? = null,
    fonts: FontResolver? = null,
) {
    val fontsLabel =
        if (fonts == null) {
            "none"
        } else {
            "recording"
        }
    trace.add(step, "begin", "view=${viewId ?: "root"} fonts=$fontsLabel")
    val result =
        VektorRasterizer.rasterize(
            doc,
            IntSize(SCENE_WIDTH_PX, SCENE_HEIGHT_PX),
            viewId = viewId,
            assetResolver = resolver,
            fontResolver = fonts,
        )
    issueRows(trace, step, "issue", result.issues)
    trace.add(step, "pixels", pixelHash(result.bitmap))
}

private suspend fun delayedLoad(
    fixture: File,
    trace: Trace,
) {
    coroutineScope {
        val slow = parseFixture(fixture, SLOW_FIXTURE)
        val gate = GatedResolver(fixture, "delayed", trace)
        val pending = async { VektorRasterizer.prepareSvg(slow, gate) }
        gate.requested.await()
        trace.add("delayed", "completed-before-release", pending.isCompleted.toString())
        gate.release()
        val prepared = pending.await()
        trace.add("delayed", "completed-after-release", pending.isCompleted.toString())
        treeRows(trace, "delayed", slow, prepared.tree)
    }
}

private suspend fun cancelledLoad(
    fixture: File,
    trace: Trace,
) {
    coroutineScope {
        val slow = parseFixture(fixture, SLOW_FIXTURE)
        val gate = GatedResolver(fixture, "cancelled", trace)
        val pending = async { VektorRasterizer.prepareSvg(slow, gate) }
        gate.requested.await()
        pending.cancel()
        pending.join()
        trace.add("cancelled", "is-cancelled", pending.isCancelled.toString())
        val replacement = VektorRasterizer.prepareSvg(slow, FixtureResolver(fixture, "replacement", trace))
        treeRows(trace, "replacement", slow, replacement.tree)
    }
}

private fun drawWith(
    prepared: PreparedSvg,
    choice: MeasurerChoice,
    explicit: TextMeasurer,
): ImageBitmap {
    val bitmap = ImageBitmap(TEXT_WIDTH_PX, TEXT_HEIGHT_PX)
    val viewBox = prepared.viewBox ?: Rect(0f, 0f, TEXT_WIDTH_PX.toFloat(), TEXT_HEIGHT_PX.toFloat())
    val fit = viewBoxFit(viewBox, VektorSize(TEXT_WIDTH_PX.toFloat(), TEXT_HEIGHT_PX.toFloat()), PreserveAspectRatio.DEFAULT)
    val tree = prepared.canvasTree(fit)
    CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        Canvas(bitmap),
        ComposeSize(TEXT_WIDTH_PX.toFloat(), TEXT_HEIGHT_PX.toFloat()),
    ) {
        when (choice) {
            MeasurerChoice.PlatformDefault -> VektorRasterizer.draw(this, tree)
            MeasurerChoice.ExplicitNull -> VektorRasterizer.draw(this, tree, textMeasurer = null)
            MeasurerChoice.ExplicitInstance -> VektorRasterizer.draw(this, tree, textMeasurer = explicit)
        }
    }
    return bitmap
}

internal suspend fun parseFixture(
    fixture: File,
    name: String,
): SvgDocument = VektorParser.parse(File(fixture, name).readText()).doc

/** Logs every font lookup and never supplies a face. */
private class RecordingFonts(
    private val label: String,
    private val trace: Trace,
) : FontResolver {
    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily? {
        trace.add(label, "font", "$family ${weight.weight} $style")
        return null
    }
}

/** Signals its first request, then holds every answer until [release]. */
private class GatedResolver(
    private val dir: File,
    private val label: String,
    private val trace: Trace,
) : AssetResolver {
    val requested: CompletableDeferred<Unit> = CompletableDeferred()
    private val gate: CompletableDeferred<Unit> = CompletableDeferred()

    fun release() {
        gate.complete(Unit)
    }

    override suspend fun resolve(href: String): ByteArray? {
        trace.add(label, "resolve", href)
        requested.complete(Unit)
        gate.await()
        return fixtureBytes(dir, href)
    }
}
