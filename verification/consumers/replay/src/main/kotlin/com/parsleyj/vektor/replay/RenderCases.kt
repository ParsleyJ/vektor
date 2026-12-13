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

private const val INPUT_FIXTURE: String = "input.svg"
private const val VARIANT_FIXTURE: String = "variant.svg"
private const val TEXT_FIXTURE: String = "text.svg"
private const val NO_TEXT_FIXTURE: String = "notext.svg"

private const val RESOLVER_A_LABEL: String = "resolver-a"
private const val RESOLVER_B_LABEL: String = "resolver-b"
private const val FONTS_ONE_LABEL: String = "fonts-1"
private const val FONTS_TWO_LABEL: String = "fonts-2"

private const val STEP_FIRST: String = "first"
private const val STEP_SAME_DOCUMENT_SAME_RESOLVER: String = "same-document-same-resolver"
private const val STEP_REPLACED_RESOLVER: String = "replaced-resolver"
private const val STEP_VIEW_LEFT: String = "view-left"
private const val STEP_VIEW_RIGHT: String = "view-right"
private const val STEP_CHANGED_DEFINITION: String = "changed-definition"
private const val STEP_FONT_RESOLVER_ONE: String = "font-resolver-1"
private const val STEP_FONT_RESOLVER_ONE_AGAIN: String = "font-resolver-1-again"
private const val STEP_FONT_RESOLVER_TWO: String = "font-resolver-2"
private const val STEP_UNLOADED: String = "unloaded"
private const val STEP_LOAD: String = "load"
private const val STEP_LOADED: String = "loaded"
private const val STEP_RASTER: String = "raster"
private const val STEP_DELAYED: String = "delayed"
private const val STEP_CANCELLED: String = "cancelled"
private const val STEP_REPLACEMENT: String = "replacement"

private const val VIEW_LEFT: String = "left"
private const val VIEW_RIGHT: String = "right"
private const val ROOT_LABEL: String = "root"

private const val KIND_ISSUE: String = "issue"
private const val KIND_CALLBACK: String = "callback"
private const val KIND_PIXELS: String = "pixels"
private const val KIND_BEGIN: String = "begin"
private const val KIND_FONT: String = "font"
private const val KIND_RESOLVE: String = "resolve"

private const val KEY_DEPENDS_ON_FONT_RESOLVER: String = "depends-on-font-resolver"
private const val KEY_COMPLETED_BEFORE_RELEASE: String = "completed-before-release"
private const val KEY_COMPLETED_AFTER_RELEASE: String = "completed-after-release"
private const val KEY_IS_CANCELLED: String = "is-cancelled"

private const val FONTS_NONE_LABEL: String = "none"
private const val FONTS_RECORDING_LABEL: String = "recording"
private const val VIEW_PREFIX: String = "view="
private const val FONTS_PREFIX: String = " fonts="
private const val HEADLESS_SUFFIX: String = ".headless"
private const val DRAW_SUFFIX: String = ".draw"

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
    val doc = parseFixture(fixture, INPUT_FIXTURE)
    val variant = parseFixture(fixture, VARIANT_FIXTURE)
    val resolverA = FixtureResolver(fixture, RESOLVER_A_LABEL, trace)
    val resolverB = FixtureResolver(fixture, RESOLVER_B_LABEL, trace)
    val fontsOne = RecordingFonts(FONTS_ONE_LABEL, trace)
    val fontsTwo = RecordingFonts(FONTS_TWO_LABEL, trace)
    sceneRaster(trace, STEP_FIRST, doc, resolverA)
    sceneRaster(trace, STEP_SAME_DOCUMENT_SAME_RESOLVER, doc, resolverA)
    sceneRaster(trace, STEP_REPLACED_RESOLVER, doc, resolverB)
    sceneRaster(trace, STEP_VIEW_LEFT, doc, resolverA, viewId = VIEW_LEFT)
    sceneRaster(trace, STEP_VIEW_RIGHT, doc, resolverA, viewId = VIEW_RIGHT)
    sceneRaster(trace, STEP_CHANGED_DEFINITION, variant, resolverA)
    sceneRaster(trace, STEP_FONT_RESOLVER_ONE, doc, resolverA, fonts = fontsOne)
    sceneRaster(trace, STEP_FONT_RESOLVER_ONE_AGAIN, doc, resolverA, fonts = fontsOne)
    sceneRaster(trace, STEP_FONT_RESOLVER_TWO, doc, resolverA, fonts = fontsTwo)
}

/** Reserved geometry before load, resolver calls and failures, nested and recursive SVG, delay and cancellation. */
internal suspend fun assetFirstFrame(
    fixture: File,
    trace: Trace,
) {
    val doc = parseFixture(fixture, INPUT_FIXTURE)
    val unloadedIssues = mutableListOf<SvgIssue>()
    val unloaded = VektorRasterizer.prepareSvgUnloaded(doc, onIssue = { issue -> unloadedIssues += issue })
    issueRows(trace, STEP_UNLOADED, KIND_ISSUE, unloadedIssues)
    treeRows(trace, STEP_UNLOADED, doc, unloaded.tree)

    val loaded =
        VektorRasterizer.prepareSvg(
            doc,
            FixtureResolver(fixture, STEP_LOAD, trace),
            onIssue = { issue -> trace.add(STEP_LOAD, KIND_CALLBACK, formatIssue(issue)) },
        )
    trace.add(STEP_LOAD, KEY_DEPENDS_ON_FONT_RESOLVER, loaded.dependsOnFontResolver.toString())
    treeRows(trace, STEP_LOADED, doc, loaded.tree)

    val raster =
        VektorRasterizer.rasterize(
            doc,
            IntSize(ASSET_WIDTH_PX, ASSET_HEIGHT_PX),
            assetResolver = FixtureResolver(fixture, STEP_RASTER, trace),
        )
    issueRows(trace, STEP_RASTER, KIND_ISSUE, raster.issues)
    trace.add(STEP_RASTER, KIND_PIXELS, pixelHash(raster.bitmap))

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
    listOf(TEXT_FIXTURE, NO_TEXT_FIXTURE).forEach { name ->
        val doc = parseFixture(fixture, name)
        val result = VektorRasterizer.rasterize(doc, IntSize(TEXT_WIDTH_PX, TEXT_HEIGHT_PX))
        issueRows(trace, name + HEADLESS_SUFFIX, KIND_ISSUE, result.issues)
        trace.add(name + HEADLESS_SUFFIX, KIND_PIXELS, pixelHash(result.bitmap))
        val prepared = VektorRasterizer.prepareSvg(doc, AssetResolver { null })
        MeasurerChoice.entries.forEach { choice ->
            trace.add(name + DRAW_SUFFIX, choice.name, pixelHash(drawWith(prepared, choice, explicit)))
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
            FONTS_NONE_LABEL
        } else {
            FONTS_RECORDING_LABEL
        }
    trace.add(step, KIND_BEGIN, VIEW_PREFIX + (viewId ?: ROOT_LABEL) + FONTS_PREFIX + fontsLabel)
    val result =
        VektorRasterizer.rasterize(
            doc,
            IntSize(SCENE_WIDTH_PX, SCENE_HEIGHT_PX),
            viewId = viewId,
            assetResolver = resolver,
            fontResolver = fonts,
        )
    issueRows(trace, step, KIND_ISSUE, result.issues)
    trace.add(step, KIND_PIXELS, pixelHash(result.bitmap))
}

private suspend fun delayedLoad(
    fixture: File,
    trace: Trace,
) {
    coroutineScope {
        val slow = parseFixture(fixture, SLOW_FIXTURE)
        val gate = GatedResolver(fixture, STEP_DELAYED, trace)
        val pending = async { VektorRasterizer.prepareSvg(slow, gate) }
        gate.requested.await()
        trace.add(STEP_DELAYED, KEY_COMPLETED_BEFORE_RELEASE, pending.isCompleted.toString())
        gate.release()
        val prepared = pending.await()
        trace.add(STEP_DELAYED, KEY_COMPLETED_AFTER_RELEASE, pending.isCompleted.toString())
        treeRows(trace, STEP_DELAYED, slow, prepared.tree)
    }
}

private suspend fun cancelledLoad(
    fixture: File,
    trace: Trace,
) {
    coroutineScope {
        val slow = parseFixture(fixture, SLOW_FIXTURE)
        val gate = GatedResolver(fixture, STEP_CANCELLED, trace)
        val pending = async { VektorRasterizer.prepareSvg(slow, gate) }
        gate.requested.await()
        pending.cancel()
        pending.join()
        trace.add(STEP_CANCELLED, KEY_IS_CANCELLED, pending.isCancelled.toString())
        val replacement = VektorRasterizer.prepareSvg(slow, FixtureResolver(fixture, STEP_REPLACEMENT, trace))
        treeRows(trace, STEP_REPLACEMENT, slow, replacement.tree)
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
        trace.add(label, KIND_FONT, "$family ${weight.weight} $style")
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
        trace.add(label, KIND_RESOLVE, href)
        requested.complete(Unit)
        gate.await()
        return fixtureBytes(dir, href)
    }
}
