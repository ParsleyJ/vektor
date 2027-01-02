package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.scene.shaderEffectsOf

/**
 * Compose entry point — draw [document].
 *
 * @param document the parsed SVG model to render.
 * @param modifier modifier applied to the outer container.
 * @param contentScale how the document's viewBox is scaled to fit the canvas.
 * @param alignment where the scaled content sits in the canvas.
 * @param contentDescription the accessibility description, or `null` for the document's own.
 * @param assetResolver maps `<image>` hrefs to encoded bytes.
 * @param fontResolver supplies blocking fonts by name.
 * @param maxCreatedElements how many elements references may create.
 * @param onIssue receiver for runtime [SvgIssue]s.
 * @param viewState zoom and pan plus geometry queries.
 * @param inputTargets ids of template elements that catch taps.
 * @param onInputTarget receiver for taps on [inputTargets].
 * @param debug overlays a debug/inspector layer when non-`null`.
 * @param onLinkActivate receiver for `<a>` hyperlink activation.
 * @param onPointerEvent receiver for pointer input.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings.
 * @param effects app-registered shader effects.
 * @param projectionCache consumer-owned projection storage.
 * @param textMeasureCache consumer-owned text measurement storage.
 * @param slots declares Compose content painted inside the template.
 */
@Composable
public fun Vektor(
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
    projectionCache: ProjectionCache = rememberProjectionCache(),
    textMeasureCache: TextMeasureCache = rememberTextMeasureCache(),
    slots: @Composable VektorSlotScope.() -> Unit = NoSlots,
) {
    val runtime = remember { DisplayAssembly.runtime() }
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
        projectionCache = projectionCache,
        textMeasureCache = textMeasureCache,
        slots = slots,
    )
}

/**
 * Render an SVG string directly.
 *
 * @param svg the SVG source markup to parse and render.
 * @param modifier applied to the outer container.
 * @param contentScale how the document's viewBox is scaled to fit the canvas.
 * @param alignment where the scaled content sits in the canvas.
 * @param contentDescription the accessibility description, or `null` for the document's own.
 * @param assetResolver maps `<image>` hrefs to encoded bytes.
 * @param fontResolver supplies blocking fonts by name.
 * @param strict if `true`, throws [IllegalArgumentException] on the first parse error.
 * @param unknown policy for elements outside the supported SVG subset.
 * @param maxCreatedElements how many elements references may create.
 * @param onIssue receiver for parse and render [SvgIssue]s.
 * @param viewState zoom and pan plus geometry queries.
 * @param inputTargets ids of template elements that catch taps.
 * @param onInputTarget receiver for taps on [inputTargets].
 * @param debug overlays a debug/inspector layer when non-`null`.
 * @param onLinkActivate receiver for `<a>` hyperlink activation.
 * @param onPointerEvent receiver for pointer input.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings.
 * @param effects app-registered shader effects.
 * @param projectionCache consumer-owned projection storage.
 * @param textMeasureCache consumer-owned text measurement storage.
 * @param slots declares Compose content painted inside the template.
 */
@Composable
public fun Vektor(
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
    projectionCache: ProjectionCache = rememberProjectionCache(),
    textMeasureCache: TextMeasureCache = rememberTextMeasureCache(),
    slots: @Composable VektorSlotScope.() -> Unit = NoSlots,
) {
    val runtime = remember { DisplayAssembly.runtime() }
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
        projectionCache = projectionCache,
        textMeasureCache = textMeasureCache,
        slots = slots,
    )
}

/**
 * Bridges [document] into any Compose API that accepts a [Painter].
 *
 * @param document the parsed SVG model to render.
 * @param contentScale how the document's viewBox is scaled to fit the available space.
 * @param alignment where scaled content is anchored within the canvas.
 * @param assetResolver maps `<image>` hrefs to encoded bytes.
 * @param fontResolver supplies blocking fonts by name.
 * @param maxCreatedElements how many elements references may create.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings.
 * @param projectionCache consumer-owned projection storage.
 * @param textMeasureCache consumer-owned text measurement storage.
 * @param onIssue receiver for runtime [SvgIssue]s.
 */
@Composable
public fun rememberSvgPainter(
    document: SvgDocument,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    assetResolver: AssetResolver = DefaultAssetResolver,
    fontResolver: FontResolver? = null,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    imageDecoder: ImageDecoder? = null,
    projectionCache: ProjectionCache = rememberProjectionCache(),
    textMeasureCache: TextMeasureCache = rememberTextMeasureCache(),
    onIssue: (SvgIssue) -> Unit = {},
): Painter {
    val runtime = remember { DisplayAssembly.runtime() }
    return rememberSvgPainterDisplay(
        document = document,
        runtime = runtime,
        contentScale = contentScale,
        alignment = alignment,
        assetResolver = assetResolver,
        fontResolver = fontResolver,
        maxCreatedElements = maxCreatedElements,
        imageDecoder = imageDecoder,
        projectionCache = projectionCache,
        textMeasureCache = textMeasureCache,
        onIssue = onIssue,
    )
}
