package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextMeasurer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter as InfraSlotPainter
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly

private const val DEFAULT_SYSTEM_LANGUAGE: String = "en"

internal data class TestParseResult(
    val doc: SvgDocument,
    val issues: List<SvgIssue>,
)

internal object TestVektorParser {
    private val factory = SvgParseAssembly.parserFactory()

    fun parse(
        xml: String,
        strict: Boolean = false,
        unknown: UnknownPolicy = UnknownPolicy.Drop,
        css: CssPolicy = CssPolicy.Inline,
        systemLanguages: List<String> = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
    ): TestParseResult {
        val outcome =
            factory
                .create(
                    xml = xml,
                    strict = strict,
                    unknown = unknown,
                    css = css,
                    systemLanguages = systemLanguages,
                ).parse()
        return TestParseResult(doc = outcome.doc, issues = outcome.issues)
    }
}

@Composable
internal fun rememberTestSession(): DisplaySession {
    val runtime = remember { DisplayAssembly.runtime() }
    val projection = rememberDisplayProjectionCache(runtime = runtime)
    val text = rememberDisplayTextMeasureCache(runtime = runtime)
    return remember(key1 = runtime, key2 = projection, key3 = text) {
        runtime.createSession(projectionCache = projection, textMeasureCache = text)
    }
}

@Composable
internal fun Vektor(
    document: SvgDocument,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    contentDescription: String? = null,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    onIssue: (SvgIssue) -> Unit = {},
    viewState: VektorViewState = rememberVektorViewState(),
    inputTargets: Set<String> = emptySet(),
    onInputTarget: ((InputTargetTap) -> Unit)? = null,
    debug: DebugOverlay? = null,
    onLinkActivate: ((LinkActivation) -> Unit)? = null,
    onPointerEvent: ((SvgPointerEvent) -> Unit)? = null,
    imageDecoder: ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    projectionCache: ProjectionCache? = null,
    textMeasureCache: TextMeasureCache? = null,
    slots: @Composable VektorSlotScope.() -> Unit = NoSlots,
) {
    val runtime = remember { DisplayAssembly.runtime() }
    val projection = projectionCache ?: rememberDisplayProjectionCache(runtime = runtime)
    val text = textMeasureCache ?: rememberDisplayTextMeasureCache(runtime = runtime)
    VektorDisplay(
        document = document,
        runtime = runtime,
        modifier = modifier,
        contentScale = contentScale,
        alignment = alignment,
        contentDescription = contentDescription,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        maxCreatedElements = maxCreatedElements,
        onIssue = onIssue,
        viewState = viewState,
        inputTargets = inputTargets,
        onInputTarget = onInputTarget,
        debug = debug,
        onLinkActivate = onLinkActivate,
        onPointerEvent = onPointerEvent,
        imageDecoder = imageDecoder,
        effects = effects,
        projectionCache = projection,
        textMeasureCache = text,
        slots = slots,
    )
}

@Composable
internal fun Vektor(
    svg: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    contentDescription: String? = null,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    strict: Boolean = false,
    unknown: UnknownPolicy = UnknownPolicy.Drop,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    onIssue: (SvgIssue) -> Unit = {},
    viewState: VektorViewState = rememberVektorViewState(),
    inputTargets: Set<String> = emptySet(),
    onInputTarget: ((InputTargetTap) -> Unit)? = null,
    debug: DebugOverlay? = null,
    onLinkActivate: ((LinkActivation) -> Unit)? = null,
    onPointerEvent: ((SvgPointerEvent) -> Unit)? = null,
    imageDecoder: ImageDecoder? = null,
    effects: ShaderEffects = shaderEffectsOf(),
    projectionCache: ProjectionCache? = null,
    textMeasureCache: TextMeasureCache? = null,
    slots: @Composable VektorSlotScope.() -> Unit = NoSlots,
) {
    val runtime = remember { DisplayAssembly.runtime() }
    val projection = projectionCache ?: rememberDisplayProjectionCache(runtime = runtime)
    val text = textMeasureCache ?: rememberDisplayTextMeasureCache(runtime = runtime)
    VektorDisplay(
        svg = svg,
        runtime = runtime,
        modifier = modifier,
        contentScale = contentScale,
        alignment = alignment,
        contentDescription = contentDescription,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        strict = strict,
        unknown = unknown,
        maxCreatedElements = maxCreatedElements,
        onIssue = onIssue,
        viewState = viewState,
        inputTargets = inputTargets,
        onInputTarget = onInputTarget,
        debug = debug,
        onLinkActivate = onLinkActivate,
        onPointerEvent = onPointerEvent,
        imageDecoder = imageDecoder,
        effects = effects,
        projectionCache = projection,
        textMeasureCache = text,
        slots = slots,
    )
}

@Composable
internal fun rememberSvgPainter(
    document: SvgDocument,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
    projectionCache: ProjectionCache? = null,
    textMeasureCache: TextMeasureCache? = null,
    onIssue: (SvgIssue) -> Unit = {},
): androidx.compose.ui.graphics.painter.Painter {
    val runtime = remember { DisplayAssembly.runtime() }
    val projection = projectionCache ?: rememberDisplayProjectionCache(runtime = runtime)
    val text = textMeasureCache ?: rememberDisplayTextMeasureCache(runtime = runtime)
    return rememberSvgPainterDisplay(
        document = document,
        runtime = runtime,
        contentScale = contentScale,
        alignment = alignment,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        maxCreatedElements = maxCreatedElements,
        imageDecoder = imageDecoder,
        projectionCache = projection,
        textMeasureCache = text,
        onIssue = onIssue,
    )
}

/** The old `VektorRasterizer.draw` delegation, kept for tests that draw a raw tree. */
internal fun drawTree(
    scope: DrawScope,
    tree: List<Renderable>,
    textMeasurer: TextMeasurer? = null,
    fontResolver: FontLookup? = null,
    slotPainter: SlotPainter? = null,
    initialAmbientScale: Float = 1f,
    effects: ShaderEffects = shaderEffectsOf(),
    onIssue: (SvgIssue) -> Unit = {},
    canvasToDocument: com.parsleyj.vektor.document.geometry.Affine = com.parsleyj.vektor.document.geometry.Affine.identity(),
    timeSeconds: Float = 0f,
) {
    ComposeCanvasRenderer().draw(
        scope = scope,
        tree = tree,
        textMeasurer = textMeasurer,
        fontResolver = fontResolver,
        slotPainter =
            slotPainter?.let { painter ->
                InfraSlotPainter { slotScope, marker -> painter.paint(scope = slotScope, marker = marker) }
            },
        initialAmbientScale = initialAmbientScale,
        effects = effects,
        onIssue = onIssue,
        canvasToDocument = canvasToDocument,
        timeSeconds = timeSeconds,
    )
}
