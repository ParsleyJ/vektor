package com.parsleyj.vektor.replay

import com.parsleyj.vektor.compose.SvgPreparer
import com.parsleyj.vektor.raster.PixelSize
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.FontWeight
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.compose.PreparedSvg
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import androidx.compose.ui.geometry.Size as ComposeSize
import com.parsleyj.vektor.document.geometry.Size as VektorSize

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
private const val STYLE_NAME_NORMAL: String = "Normal"
private const val STYLE_NAME_ITALIC: String = "Italic"
private const val WAIT_RESOLVER_ENTRY: String = "resolver-entry"
private const val WAIT_COMPLETION: String = "completion"
private const val WAIT_CANCELLATION: String = "cancellation"

/**
 * Upper bound on each wait of the gated image probes; a timeout is recorded as a row. The probe
 * loads stay children of the case's scope, so one that ignores cancellation holds the capture JVM
 * open until the process deadline in `replay.sh` ends it as BLOCKED.
 */
private const val PROBE_TIMEOUT_MILLIS: Long = 10_000L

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

/** How the text case picks a measurer for `PreparedSvg.drawCanvasTree`. */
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
    val rasterizer = VektorRasterizer()
    rasterizer.sceneRaster(trace, STEP_FIRST, doc, resolverA)
    rasterizer.sceneRaster(trace, STEP_SAME_DOCUMENT_SAME_RESOLVER, doc, resolverA)
    rasterizer.sceneRaster(trace, STEP_REPLACED_RESOLVER, doc, resolverB)
    rasterizer.sceneRaster(trace, STEP_VIEW_LEFT, doc, resolverA, viewId = VIEW_LEFT)
    rasterizer.sceneRaster(trace, STEP_VIEW_RIGHT, doc, resolverA, viewId = VIEW_RIGHT)
    rasterizer.sceneRaster(trace, STEP_CHANGED_DEFINITION, variant, resolverA)
    rasterizer.sceneRaster(trace, STEP_FONT_RESOLVER_ONE, doc, resolverA, fonts = fontsOne)
    rasterizer.sceneRaster(trace, STEP_FONT_RESOLVER_ONE_AGAIN, doc, resolverA, fonts = fontsOne)
    rasterizer.sceneRaster(trace, STEP_FONT_RESOLVER_TWO, doc, resolverA, fonts = fontsTwo)
}

/** Reserved geometry before load, resolver calls and failures, nested and recursive SVG, delay and cancellation. */
internal suspend fun assetFirstFrame(
    fixture: File,
    trace: Trace,
) {
    val doc = parseFixture(fixture, INPUT_FIXTURE)
    val unloadedIssues = mutableListOf<SvgIssue>()
    val unloaded = SvgPreparer().prepareSvgUnloaded(doc, onIssue = { issue -> unloadedIssues += issue })
    issueRows(trace, STEP_UNLOADED, KIND_ISSUE, unloadedIssues)
    treeRows(trace, STEP_UNLOADED, doc, unloaded.tree)

    val loaded =
        SvgPreparer().prepareSvg(
            doc,
            FixtureResolver(fixture, STEP_LOAD, trace),
            onIssue = { issue -> trace.add(STEP_LOAD, KIND_CALLBACK, formatIssue(issue)) },
        )
    trace.add(STEP_LOAD, KEY_DEPENDS_ON_FONT_RESOLVER, loaded.dependsOnFontResolver.toString())
    treeRows(trace, STEP_LOADED, doc, loaded.tree)

    val raster =
        VektorRasterizer.rasterize(
            doc,
            PixelSize(ASSET_WIDTH_PX, ASSET_HEIGHT_PX),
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
        val result = VektorRasterizer.rasterize(doc, PixelSize(TEXT_WIDTH_PX, TEXT_HEIGHT_PX))
        issueRows(trace, name + HEADLESS_SUFFIX, KIND_ISSUE, result.issues)
        trace.add(name + HEADLESS_SUFFIX, KIND_PIXELS, pixelHash(result.bitmap))
        val prepared = SvgPreparer().prepareSvg(doc, AssetResolver { null })
        MeasurerChoice.entries.forEach { choice ->
            trace.add(name + DRAW_SUFFIX, choice.name, pixelHash(drawWith(prepared, choice, explicit)))
        }
    }
}

private suspend fun VektorRasterizer.sceneRaster(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    resolver: AssetResolver,
    viewId: String? = null,
    fonts: RasterFontResolver? = null,
) {
    val fontsLabel =
        if (fonts == null) {
            FONTS_NONE_LABEL
        } else {
            FONTS_RECORDING_LABEL
        }
    trace.add(step, KIND_BEGIN, VIEW_PREFIX + (viewId ?: ROOT_LABEL) + FONTS_PREFIX + fontsLabel)
    val result =
        rasterize(
            doc,
            PixelSize(SCENE_WIDTH_PX, SCENE_HEIGHT_PX),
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
    val slow = parseFixture(fixture, SLOW_FIXTURE)
    val gate = GatedResolver(fixture, STEP_DELAYED, trace)
    coroutineScope {
        val pending = async { SvgPreparer().prepareSvg(slow, gate) }
        try {
            // A load that finishes without asking the resolver records completed-before-release=true.
            val entered = withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { firstOf(gate.requested, pending) }
            if (entered == null) {
                trace.add(STEP_DELAYED, KIND_TIMEOUT, WAIT_RESOLVER_ENTRY)
                return@coroutineScope
            }
            trace.add(STEP_DELAYED, KEY_COMPLETED_BEFORE_RELEASE, pending.isCompleted.toString())
            gate.release()
            val prepared = withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { pending.await() }
            if (prepared == null) {
                trace.add(STEP_DELAYED, KIND_TIMEOUT, WAIT_COMPLETION)
                return@coroutineScope
            }
            trace.add(STEP_DELAYED, KEY_COMPLETED_AFTER_RELEASE, pending.isCompleted.toString())
            treeRows(trace, STEP_DELAYED, slow, prepared.tree)
        } finally {
            gate.release()
            pending.cancel()
        }
    }
}

private suspend fun cancelledLoad(
    fixture: File,
    trace: Trace,
) {
    val slow = parseFixture(fixture, SLOW_FIXTURE)
    val gate = GatedResolver(fixture, STEP_CANCELLED, trace)
    coroutineScope {
        val pending = async { SvgPreparer().prepareSvg(slow, gate) }
        try {
            // A load that finishes before the cancel records is-cancelled=false.
            val entered = withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { firstOf(gate.requested, pending) }
            if (entered == null) {
                trace.add(STEP_CANCELLED, KIND_TIMEOUT, WAIT_RESOLVER_ENTRY)
                return@coroutineScope
            }
            pending.cancel()
            val joined = withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { pending.join() }
            if (joined == null) {
                trace.add(STEP_CANCELLED, KIND_TIMEOUT, WAIT_CANCELLATION)
                return@coroutineScope
            }
            trace.add(STEP_CANCELLED, KEY_IS_CANCELLED, pending.isCancelled.toString())
            gate.release()
            val replacement =
                withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) {
                    SvgPreparer().prepareSvg(slow, FixtureResolver(fixture, STEP_REPLACEMENT, trace))
                }
            if (replacement == null) {
                trace.add(STEP_REPLACEMENT, KIND_TIMEOUT, WAIT_COMPLETION)
                return@coroutineScope
            }
            treeRows(trace, STEP_REPLACEMENT, slow, replacement.tree)
        } finally {
            gate.release()
            pending.cancel()
        }
    }
}

/** Suspends until the resolver is first entered or the load task completes, whichever is first. */
private suspend fun firstOf(
    requested: CompletableDeferred<Unit>,
    pending: Job,
) {
    select {
        requested.onAwait { }
        pending.onJoin { }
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
        val measurer =
            when (choice) {
                MeasurerChoice.PlatformDefault -> headlessMeasurer
                MeasurerChoice.ExplicitNull -> null
                MeasurerChoice.ExplicitInstance -> explicit
            }
        prepared.drawCanvasTree(
            scope = this,
            canvasTree = tree,
            textMeasurer = measurer,
        )
    }
    return bitmap
}

internal suspend fun parseFixture(
    fixture: File,
    name: String,
): SvgDocument = VektorParser.parse(File(fixture, name).readText()).doc

private val headlessMeasurer: TextMeasurer by lazy {
    TextMeasurer(
        defaultFontFamilyResolver = createFontFamilyResolver(),
        defaultDensity = Density(1f),
        defaultLayoutDirection = LayoutDirection.Ltr,
    )
}

/** Logs every font lookup and never supplies a face. */
private class RecordingFonts(
    private val label: String,
    private val trace: Trace,
) : RasterFontResolver {
    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontData? {
        val styleName =
            when (style) {
                FontStyle.NORMAL -> STYLE_NAME_NORMAL
                FontStyle.ITALIC -> STYLE_NAME_ITALIC
            }
        trace.add(label, KIND_FONT, "$family ${weight.weight} $styleName")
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
