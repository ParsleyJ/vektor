package com.parsleyj.vektor.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.compose.internal.domain.pointerToDocument
import com.parsleyj.vektor.compose.internal.domain.viewZoom
import com.parsleyj.vektor.compose.internal.inbound.DefaultAssetResolver
import com.parsleyj.vektor.compose.internal.inbound.FlashRect
import com.parsleyj.vektor.compose.internal.inbound.LinkOverlayBox
import com.parsleyj.vektor.compose.internal.inbound.LocalIsDocumentCurrent
import com.parsleyj.vektor.compose.internal.inbound.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.NANOS_PER_MILLI
import com.parsleyj.vektor.compose.internal.inbound.ReportUnresolvedFonts
import com.parsleyj.vektor.compose.internal.inbound.SlotBox
import com.parsleyj.vektor.compose.internal.inbound.SlotEntry
import com.parsleyj.vektor.compose.internal.inbound.SlotHost
import com.parsleyj.vektor.compose.internal.inbound.SlotIssueReporter
import com.parsleyj.vektor.compose.internal.inbound.TemplateTapBox
import com.parsleyj.vektor.compose.internal.inbound.anyLink
import com.parsleyj.vektor.compose.internal.inbound.collectInputTargets
import com.parsleyj.vektor.compose.internal.inbound.collectLinkTargets
import com.parsleyj.vektor.compose.internal.inbound.composeContentFit
import com.parsleyj.vektor.compose.internal.inbound.drawDebugOverlay
import com.parsleyj.vektor.compose.internal.inbound.drawFlash
import com.parsleyj.vektor.compose.internal.inbound.producePreparedSvg
import com.parsleyj.vektor.compose.internal.inbound.publishFit
import com.parsleyj.vektor.compose.internal.inbound.publishedFrame
import com.parsleyj.vektor.compose.internal.inbound.rememberSvgPointerModifier
import com.parsleyj.vektor.compose.internal.inbound.withView
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.document.description
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.withCtm
import com.parsleyj.vektor.document.title
import com.parsleyj.vektor.parse.ParseResult
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.raster.measurer
import com.parsleyj.vektor.scene.shaderEffectsOf

/**
 * Compose entry point — draw [document] into a [Canvas].
 *
 * The first frame of a [document] shows that document, also when it replaces another one. Its
 * `<image>` assets resolve asynchronously: an image that is still loading reserves its bounds and
 * paints nothing, and the loaded pictures appear together when the load ends. Pictures that the
 * last load decoded are drawn from the first frame when the new document refers to them too and is
 * an edit of the last one or comes with an equal [assetResolver], so edits do not make them blink.
 * With a new [assetResolver] and the same [document], the loaded pictures stay on screen until the
 * new load ends.
 *
 * The projected `Renderable` tree is memoized on [document]: recompositions that supply the same
 * instance pay no re-projection cost, and a load projects again only when it changed a picture.
 * When [document] changes identity (e.g. after mutation via the document API), it is projected
 * from the root.
 *
 * The prepared tree holds **viewBox-space** renderables. The viewBox→canvas
 * fit is computed per frame inside the draw lambda by [composeContentFit]
 * — pure O(roots) affine math that intentionally does not flow through
 * Compose state, so a resize repaints without recomposing. This is the
 * second level of the two-level memo: tree memoized on the document,
 * fit recomputed on canvas size / [contentScale] / [alignment] change.
 *
 * Fit is driven by [contentScale] + [alignment] (parity with
 * `androidx.compose.foundation.Image`), **not** by the document's own
 * `preserveAspectRatio` — see [composeContentFit] for the rationale.
 *
 * [onPointerEvent] and [onLinkActivate] run on Compose's UI thread.
 * [onIssue] runs inline during slot layout or in composition effects,
 * without a dispatcher switch here. Keep callbacks non-blocking.
 * This composable never switches dispatchers, so hosts must dispatch
 * any background work themselves.
 * The [document] is immutable; pass a new snapshot to display edits.
 *
 * @param document the parsed SVG model to render.
 * @param modifier the [Modifier] applied to the outer container that wraps the
 *   canvas (and any slots), so the layout/measurement contract is
 *   identical whether or not slots are declared.
 * @param contentScale how the document's viewBox is scaled to fit the canvas.
 *   Semantics match `androidx.compose.foundation.Image`: [ContentScale.Fit]
 *   (the default) scales uniformly to fit the smaller axis, letterboxing the
 *   other (SVG `xMidYMid meet` equivalent); [ContentScale.Crop] scales to fill;
 *   [ContentScale.FillBounds] stretches non-uniformly;
 *   [ContentScale.None] applies no scaling. When [document] has no `viewBox`,
 *   this parameter is ignored and the content renders at its intrinsic size.
 *   Unlike `Image`, `Vektor` does not clip to its bounds: content that
 *   overflows (Crop, geometry outside the viewBox, unclipped slots) paints
 *   past the canvas. Add `Modifier.clipToBounds()` to contain it.
 * @param alignment where the scaled content is anchored within the canvas when
 *   [contentScale] leaves empty space (e.g. the letterbox bars produced by
 *   [ContentScale.Fit]). Defaults to [Alignment.Center]. RTL is honoured for
 *   start/end-relative alignments via the ambient [androidx.compose.ui.unit.LayoutDirection].
 * @param contentDescription the accessibility description attached to the rendered
 *   SVG via additive [androidx.compose.ui.semantics.semantics]. Three modes:
 *   - `null` (default): derive from the document's `<title>`/`<desc>` —
 *     `"$title. $description"` when both present, title alone if no desc, desc
 *     alone if no title, and no semantics when both absent.
 *   - `""` (empty): decorative opt-out — attach NO contentDescription semantics.
 *   - any other string: used verbatim, overriding the document's title/desc.
 * @param assetResolver maps `<image>` hrefs to encoded bytes. The default
 *   handles `data:` URIs only; chain a custom resolver for files/network.
 *   Pass a remembered/stable instance: the resolver keys the asset load,
 *   so an instance created inline in composition loads the pictures again on
 *   every recomposition. When it throws, that image is left out and a warning
 *   to [onIssue] says why; it is asked again once [document] or the resolver changes.
 * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s. Pass a stable instance: a new one re-runs the font diagnostics and, when the document rasterized nested-SVG images, re-loads its assets.
 * @param maxCreatedElements how many elements the references of [document] and of the SVG pictures inside it
 *   may create together; see [DEFAULT_MAX_CREATED_ELEMENTS].
 * @param onIssue receiver for runtime [SvgIssue]s (unresolved references,
 *   undecodable images, …). Read live via [androidx.compose.runtime.rememberUpdatedState],
 *   so a callback swapped mid-load still receives that load's issues.
 *   An image that is still loading gives no issue, and an edit of a document does not repeat
 *   what the drawing before it reported. A slot whose element is not in the painted
 *   tree is reported when the load of [document] ends, any other slot problem at once.
 *   Defaults to dropping them.
 * @param viewState the zoom and pan applied after the content fit, and the geometry queries
 *   (template to screen and back, each slot's screen transform and bounds) that place host
 *   chrome over the template and its slots. [VektorViewState.viewTransform] is read only in
 *   layout and draw: changing it redraws the template and re-places the slots without
 *   recomposing or re-projecting.
 * @param inputTargets ids of template elements that catch taps, reported through
 *   [onInputTarget]. A target catches a tap only on its painted shape (its subtree's
 *   fills, strokes, images and text bounds), and stacks with the slots in paint order:
 *   a target painted above a slot takes the taps on its shape, and the slot below gets
 *   the rest. Ids naming no painted element are ignored.
 * @param onInputTarget receiver for taps on [inputTargets], with the element's id and the
 *   tap position in template units. `null` (the default) leaves the targets inert.
 * @param debug when non-`null`, overlays a debug/inspector layer (node
 *   bounds, ids, slot regions, and/or recomposition-flash highlights per
 *   the toggled [DebugOverlay] flags) drawn on top of the rendered
 *   content. `null` (the default) leaves the draw paths untouched — zero
 *   overhead. See [DebugOverlay] / [computeOverlay].
 * @param onLinkActivate receiver for `<a>` hyperlink activation: a
 *   container `<a>` region or an inline `<a>` inside `<text>` invokes
 *   this with its [LinkActivation] when a host taps/clicks inside the
 *   region's painted content — that is, the tap/click completes the region's activation
 *   and the host decides what opening the link means. `null` (the
 *   default) is the inert fast path — no link-collection or overlay
 *   work is attempted, matching call sites that do not opt in.
 *   Opting in lays one invisible click-catcher
 *   ([LinkOverlayBox]) per resolved region, stacked with the slots in
 *   paint order, so a slot painted above a link keeps its taps —
 *   never replacing the canvas-drawn content, so an anchor's children/glyphs keep painting underneath.
 *   An inline `<a>` inside `<text>` hit-tests against the WHOLE
 *   enclosing `<text>` element's bounds, not just the linked run's
 *   glyphs — see [LinkActivation]'s KDoc for why (core cannot measure
 *   glyphs yet).
 * @param onPointerEvent receiver for pointer input over the document (ADR-0033): presses,
 *   moves, releases and wheel scrolls, each with the document-space position and the node
 *   under it (see [SvgPointerEvent]). A pressed pointer keeps reporting the node it went down
 *   on until it is released, so a drag keeps its node. `null` (the default) is the inert fast
 *   path: no pointer input is attached. Only scrolls and moves of a pressed pointer
 *   are consumed, and only when the event reports a node. Unconsumed events keep
 *   overlays above the canvas working. An enclosing scrollable still receives
 *   scrolls and drag moves over empty space, except that a drag that starts on
 *   a node stays captured by that node.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them. Keep custom instances stable.
 * @param slots declares Compose content painted inside the template with
 *   [VektorSlotScope.Slot]: each slot replaces a template element in the paint
 *   order, so later template elements cover it and enclosing clips, masks,
 *   opacity and blend apply to it, while its input and semantics stay live.
 *   The default declares none and keeps the canvas-only fast path (resize
 *   repaints without recomposing).
 * @param effects app-registered shader effects; their uniform blocks run during draw.
 *   Used animated effects repaint on the composition frame clock without recomposition.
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
    val rasterizer =
        remember(key1 = projectionCache, key2 = textMeasureCache) {
            VektorRasterizer(projectionCache = projectionCache, textMeasureCache = textMeasureCache)
        }
    val eff: String? =
        when {
            contentDescription == "" -> {
                null
            }

            contentDescription != null -> {
                contentDescription
            }

            else -> {
                val t = document.title
                val d = document.description
                when {
                    t != null && d != null -> "$t. $d"
                    t != null -> t
                    d != null -> d
                    else -> null
                }
            }
        }
    // The load is keyed on document, assetResolver and imageDecoder — NOT onIssue — so a fresh onIssue with those
    // keys unchanged leaves the IN-FLIGHT load reporting to the OLD
    // callback. rememberUpdatedState yields a State whose .value tracks the
    // latest onIssue WITHOUT re-keying the load (no extra recomposition,
    // no asset re-load). Passing currentOnIssue as an ARGUMENT would freeze
    // the value read at call time — a load suspended across an A→B swap
    // would still emit to A — so every emitting path below gets liveOnIssue,
    // a stable wrapper that re-reads the state at EMISSION time.
    val currentOnIssue by rememberUpdatedState(newValue = onIssue)
    val reportedDrawIssues = remember(key1 = document, key2 = effects) { mutableSetOf<SvgIssue>() }
    val liveOnIssue: (SvgIssue) -> Unit = remember { { issue -> currentOnIssue(issue) } }
    // One seam: project + load. The projection always belongs to `document`: it is made in the
    // composition that brings the document, without the pictures that are still loading, and
    // replaced when their load ends. Keyed on what it depends on and nothing else, so a resize
    // never re-projects.
    val preparationState =
        producePreparedSvg(
            document = document,
            assetResolver = assetResolver,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = liveOnIssue,
            imageDecoder = imageDecoder,
            rasterizer = rasterizer,
        )
    val preparation by preparationState
    val prepared = preparation.prepared
    val animated = remember(key1 = prepared, key2 = effects) { effects.hasAnimatedEffect(tree = prepared.tree) }
    val shaderTime = remember(key1 = animated) { mutableLongStateOf(value = 0L) }
    LaunchedEffect(key1 = animated) {
        if (animated) {
            val start = withFrameNanos { it }
            while (true) {
                withFrameNanos { shaderTime.longValue = it - start }
            }
        }
    }
    val viewBox = prepared.viewBox
    if (fontResolver != null) {
        ReportUnresolvedFonts(
            document = document,
            preparation = preparationState,
            fontResolver = fontResolver,
            maxCreatedElements = maxCreatedElements,
            onIssue = liveOnIssue,
        )
    }
    // The ambient-resolver measurer renders text on EVERY target —
    // including Android, where the headless path has no Context.
    val textMeasurer =
        textMeasureCache.measurer(
            resolver = LocalFontFamilyResolver.current,
            density = LocalDensity.current,
            direction = LocalLayoutDirection.current,
        )
    val instrumentation = LocalVektorInstrumentation.current
    val hasSlots = slots !== NoSlots
    // Link activation: the tree scan (anyLink) runs regardless
    // of onLinkActivate — it's O(tree) and needed to decide whether the
    // overlay path is worth entering at all — but the overlay itself, and
    // therefore all per-region allocation (collectLinks), is gated on
    // onLinkActivate != null so every earlier call site (null callback)
    // pays nothing beyond this one boolean scan.
    val hasLinks = remember(key1 = prepared) { prepared.tree.anyLink() }
    val dispatchLinks = onLinkActivate != null && hasLinks
    // Same freshness contract as liveOnIssue above: a swapped onLinkActivate
    // mid-composition is picked up by the NEXT tap without re-keying the
    // pointerInput block (which is keyed on `link`, not on this lambda).
    val currentOnLinkActivate by rememberUpdatedState(newValue = onLinkActivate)
    val liveOnLinkActivate: (LinkActivation) -> Unit =
        remember { { link -> currentOnLinkActivate?.invoke(link) } }
    val dispatchTargets = onInputTarget != null && inputTargets.isNotEmpty()
    val currentOnInputTarget by rememberUpdatedState(newValue = onInputTarget)
    val liveOnInputTarget: (InputTargetTap) -> Unit =
        remember { { tap -> currentOnInputTarget?.invoke(tap) } }

    // Pointer dispatch (ADR-0033). The scene is a State, so a re-projection or
    // fit change reaches the pointer loop without restarting it and losing its
    // captures. The modifier is attached only when a callback is given, so the
    // null path adds no pointer input.
    val currentOnPointerEvent by rememberUpdatedState(newValue = onPointerEvent)
    val liveOnPointerEvent: (SvgPointerEvent) -> Unit =
        remember { { event -> currentOnPointerEvent?.invoke(event) } }
    val pointerModifier =
        if (onPointerEvent == null) {
            Modifier
        } else {
            rememberSvgPointerModifier(
                tree = prepared.tree,
                viewBox = viewBox,
                contentScale = contentScale,
                alignment = alignment,
                viewState = viewState,
                emit = liveOnPointerEvent,
            )
        }

    // Flash state — only allocated when debug?.flash != null.
    // When flash is null these three remembers evaluate to null/emptyMap/0 but
    // the results are never read (every usage site is gated on
    // debug?.flash != null), so the non-debug draw paths pay nothing.
    val flashStarts = remember { mutableStateMapOf<NodeId, Long>() }
    var prevSnapshot by remember { mutableStateOf<Map<NodeId, Rect>>(value = emptyMap()) }
    val nowNanosState = remember { mutableLongStateOf(value = 0L) }

    // Frame clock — only pumps frames while flashStarts is non-empty.
    // When flashStarts becomes empty the while-loop exits and the coroutine
    // suspends inside LaunchedEffect, idling until a new flash start causes
    // recomposition of the enclosing lambda (via the flashStarts.isEmpty() key).
    // This guarantees waitForIdle terminates in the static-mount smoke test.
    LaunchedEffect(key1 = debug?.flash, key2 = flashStarts.isEmpty()) {
        if (debug?.flash != null) {
            while (flashStarts.isNotEmpty()) {
                withFrameNanos { frameNanos ->
                    nowNanosState.longValue = frameNanos
                }
                val fadeNanos = debug.flash.fadeMillis * NANOS_PER_MILLI
                flashStarts.entries.removeAll { entry ->
                    nowNanosState.longValue - entry.value >= fadeNanos
                }
            }
        }
    }

    // needsOverlay: whether the BoxWithConstraints branch below (fit computed
    // outside the draw lambda) is required at all — slots need to be placed, or
    // link regions or input targets need to be laid out for dispatch. All three
    // are false on call sites that opt into none, so that document keeps
    // the fast Canvas-only path unconditionally.
    val needsOverlay = hasSlots || dispatchLinks || dispatchTargets

    // The caller modifier ALWAYS attaches to this outer Box, so the
    // layout/measurement contract is identical whether or not the document
    // needs the overlay path. The inner content shape still
    // forks on needsOverlay, but that fork is below the modifier-attachment
    // node and no longer caller-observable. A plain Box does not subcompose
    // on resize, so it adds no recomposition to either path.
    Box(
        modifier =
            modifier
                .then(
                    other =
                        if (eff == null) {
                            Modifier
                        } else {
                            Modifier.semantics { this.contentDescription = eff }
                        },
                ).then(other = pointerModifier),
    ) {
        if (!needsOverlay) {
            // Fast path (no slots, no link dispatch): one fill-the-Box
            // Canvas, fit recomputed in the draw lambda from
            // DrawScope.size so a resize repaints without recomposing.
            Canvas(
                modifier =
                    Modifier.fillMaxSize().publishFit(
                        viewState = viewState,
                        viewBox = viewBox,
                        contentScale = contentScale,
                        alignment = alignment,
                    ),
            ) {
                instrumentation?.countTemplateDraw()
                val fit =
                    composeContentFit(
                        viewBox = viewBox,
                        canvasSize = size,
                        contentScale = contentScale,
                        alignment = alignment,
                        layoutDirection = layoutDirection,
                    )
                val view = viewState.viewTransform
                prepared.drawCanvasTree(
                    scope = this,
                    canvasTree = prepared.canvasTree(fit = view * fit),
                    textMeasurer = textMeasurer,
                    fontResolver = fontResolver,
                    effects = effects,
                    timeSeconds = shaderTime.longValue / NANOS_PER_SECOND,
                    fit = view * fit,
                    onIssue = { issue ->
                        if (reportedDrawIssues.add(element = issue)) {
                            currentOnIssue(issue)
                        }
                    },
                )
            }
            if (debug != null) {
                if (debug.flash != null) {
                    // Fast-path change detection: key on `prepared` identity so a
                    // re-projection (document mutation) triggers a new snapshot + diff,
                    // but a pure resize (which doesn't change `prepared`) does NOT flash.
                    // withFrameNanos gives us a live frame timestamp from the SAME
                    // MonotonicFrameClock as the frame loop, so start and now share one
                    // timebase and flashAlpha ramps correctly 1→0 instead of being
                    // pruned immediately.
                    LaunchedEffect(key1 = prepared) {
                        val curr = overlaySnapshot(canvasTree = prepared.canvasTree(fit = Affine.identity()))
                        val changed = flashDiff(prev = prevSnapshot, curr = curr)
                        if (changed.isNotEmpty()) {
                            val t = withFrameNanos { it }
                            nowNanosState.longValue = t
                            changed.forEach { id -> flashStarts[id] = t }
                        }
                        prevSnapshot = curr
                    }
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val fit =
                        composeContentFit(
                            viewBox = viewBox,
                            canvasSize = size,
                            contentScale = contentScale,
                            alignment = alignment,
                            layoutDirection = layoutDirection,
                        )
                    val canvasTree = prepared.canvasTree(fit = viewState.viewTransform * fit)
                    drawDebugOverlay(
                        scope = this,
                        items = computeOverlay(canvasTree = canvasTree, overlay = debug),
                        textMeasurer = textMeasurer,
                    )
                    if (debug.flash != null) {
                        val nowNanos = nowNanosState.longValue
                        // Hoist the snapshot once per draw frame (not once per flash entry)
                        // so the rect lookup is O(tree) total, not O(tree * flashCount).
                        val snap = overlaySnapshot(canvasTree = canvasTree)
                        val flashRects =
                            flashStarts.mapNotNull { entry ->
                                val id = entry.key
                                val a =
                                    flashAlpha(start = entry.value, now = nowNanos, fadeMillis = debug.flash.fadeMillis)
                                if (a <= 0f) {
                                    null
                                } else {
                                    snap[id]?.let { FlashRect(rect = it, alpha = a) }
                                }
                            }
                        drawFlash(scope = this, flashRects = flashRects, color = debug.flash.color)
                    }
                }
            }
        } else {
            // Overlay path: the slots are spliced into the canvas tree and
            // painted in the template draw; each link region and input target
            // gets a keyed tap box among the slots. Fit is computed from the pixel
            // constraints (a resize recomposes — slots and tap boxes must
            // relayout).
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val fit =
                    composeContentFit(
                        viewBox = viewBox,
                        canvasSize =
                            Size(
                                width = constraints.maxWidth.toFloat(),
                                height = constraints.maxHeight.toFloat(),
                            ),
                        contentScale = contentScale,
                        alignment = alignment,
                        layoutDirection = LocalLayoutDirection.current,
                    )
                val canvasTree = remember(key1 = prepared, key2 = fit) { prepared.canvasTree(fit = fit) }
                val links =
                    if (dispatchLinks) {
                        remember(key1 = canvasTree) { canvasTree.collectLinkTargets() }
                    } else {
                        emptyList()
                    }
                val targets =
                    if (dispatchTargets) {
                        remember(key1 = canvasTree, key2 = document, key3 = inputTargets) {
                            canvasTree.collectInputTargets(document = document, ids = inputTargets)
                        }
                    } else {
                        emptyList()
                    }
                val tapTargets =
                    remember(key1 = links, key2 = targets) {
                        links.mapTo(destination = HashSet()) { link -> link.nodeId } +
                            targets.map { target -> target.region.nodeId }
                    }
                // Placed before the canvas: the slots record their content
                // before the template draws it at their markers. Link regions and
                // input targets are tap boxes among the slots, stacked in paint
                // order; they never replace the canvas-drawn content.
                val reporter = remember { SlotIssueReporter(onIssue = liveOnIssue) }
                SlotHost(
                    viewState = viewState,
                    document = document,
                    canvasTree = canvasTree,
                    fit = fit,
                    reporter = reporter,
                    isLoaded = preparation.isLoaded,
                    tapTargets = tapTargets,
                    slotScope = DefaultVektorSlotScope,
                    taps = {
                        for (link in links) {
                            key(link) {
                                LinkOverlayBox(link = link, viewState = viewState, onActivate = liveOnLinkActivate)
                            }
                        }
                        for (target in targets) {
                            key(target) {
                                TemplateTapBox(region = target.region, viewState = viewState) { canvasPoint ->
                                    pointerToDocument(pixel = canvasPoint, fit = fit)?.let { position ->
                                        liveOnInputTarget(InputTargetTap(id = target.id, position = position))
                                    }
                                }
                            }
                        }
                    },
                    slots = slots,
                )
                Canvas(
                    modifier =
                        Modifier.fillMaxSize().publishFit(
                            viewState = viewState,
                            viewBox = viewBox,
                            contentScale = contentScale,
                            alignment = alignment,
                        ),
                ) {
                    instrumentation?.countTemplateDraw()
                    val frame = publishedFrame(state = viewState.slotHost, hasSlots = hasSlots)
                    val view = viewState.viewTransform
                    val viewTree =
                        (frame?.spliced?.tree ?: canvasTree).map { node ->
                            node.withCtm(ctm = view * node.ctm)
                        }
                    prepared.drawCanvasTree(
                        scope = this,
                        canvasTree = viewTree,
                        textMeasurer = textMeasurer,
                        fontResolver = fontResolver,
                        slotPainter = frame?.painter,
                        effects = effects,
                        timeSeconds = shaderTime.longValue / NANOS_PER_SECOND,
                        fit = view * fit,
                        onIssue = { issue ->
                            if (reportedDrawIssues.add(element = issue)) {
                                currentOnIssue(issue)
                            }
                        },
                    )
                }
                if (debug != null) {
                    if (debug.flash != null) {
                        // Slot-path flash change detection: key on `canvasTree` identity
                        // (which is remember(prepared, fit)), so any re-projection OR
                        // re-fit (resize) triggers a new snapshot + diff.
                        // NOTE: unlike the fast path (keyed on `prepared`), the slot path
                        // re-snapshots on resize because `canvasTree` is remember(prepared, fit)
                        // and fit changes with canvas size — so a resize CAN flash here.
                        // withFrameNanos gives us a live frame timestamp from the SAME
                        // MonotonicFrameClock as the frame loop, so start and now share one
                        // timebase and flashAlpha ramps correctly 1→0 instead of being
                        // pruned immediately.
                        LaunchedEffect(key1 = canvasTree) {
                            val curr = overlaySnapshot(canvasTree = canvasTree)
                            val changed = flashDiff(prev = prevSnapshot, curr = curr)
                            if (changed.isNotEmpty()) {
                                val t = withFrameNanos { it }
                                nowNanosState.longValue = t
                                changed.forEach { id -> flashStarts[id] = t }
                            }
                            prevSnapshot = curr
                        }
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val frame = publishedFrame(state = viewState.slotHost, hasSlots = hasSlots)
                        withView(view = viewState.viewTransform) {
                            drawDebugOverlay(
                                scope = this,
                                items =
                                    computeOverlay(
                                        canvasTree =
                                            frame?.spliced?.tree ?: canvasTree,
                                        overlay = debug,
                                    ),
                                textMeasurer = textMeasurer,
                            )
                        }
                        if (debug.flash != null) {
                            val nowNanos = nowNanosState.longValue
                            // Hoist the snapshot once per draw frame (not once per flash entry)
                            // so the rect lookup is O(tree) total, not O(tree * flashCount).
                            val snap = overlaySnapshot(canvasTree = canvasTree)
                            val flashRects =
                                flashStarts.mapNotNull { entry ->
                                    val id = entry.key
                                    val a =
                                        flashAlpha(
                                            start = entry.value,
                                            now = nowNanos,
                                            fadeMillis = debug.flash.fadeMillis,
                                        )
                                    if (a <= 0f) {
                                        null
                                    } else {
                                        snap[id]?.let { FlashRect(rect = it, alpha = a) }
                                    }
                                }
                            withView(view = viewState.viewTransform) {
                                drawFlash(scope = this, flashRects = flashRects, color = debug.flash.color)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Render an SVG string directly — the shortest path from raw SVG markup to pixels,
 * with no caller-side parse step or [SvgDocument] lifecycle to manage.
 *
 * Parses [svg] and delegates to the [Vektor] document overload. The parse result is
 * memoized on [svg], [strict], and [unknown]: recompositions with the same string pay
 * no re-parse cost. Parse issues are forwarded through [onIssue] together with any
 * render-time issues, so [rememberSvgIssues] collects diagnostics from both phases
 * in one channel.
 *
 * All layout, scaling, asset-resolution, and slot parameters have the same
 * semantics as [Vektor] (document overload).
 *
 * Slots that change together with [svg] follow at once, while the drawing changes when the new
 * text is parsed. To change both in the same frame, parse with [VektorParser.parse] and pass the
 * document and its slots to the document overload together. Slot problems are reported only
 * while the drawing is that of the current [svg], so none is reported while the text changes on
 * every frame.
 *
 * [onPointerEvent] and [onLinkActivate] run on Compose's UI thread. Parse issues
 * reach [onIssue] from a [LaunchedEffect]; render issues follow the document
 * overload's threading rules. This overload retains the immutable [SvgDocument].
 * To apply edits, parse separately and pass each new snapshot to the document overload.
 *
 * The media conditions in [svg] are checked against a screen in light mode. For dark mode, print or a size of
 * your own, call [VektorParser.parse] with `css = CssPolicy.Inline(media = …)` and pass its document to the
 * document overload.
 *
 * **Gotchas:**
 * - Renders an empty box on the first composition frame while the initial parse is
 *   in flight; the document appears on the next frame after parsing completes.
 * - With `strict = false` (the default), parse errors produce a best-effort partial
 *   document; malformed markup renders partially rather than failing. Set
 *   `strict = true` to throw [IllegalArgumentException] on the first parse error.
 *   The exception is thrown in the [produceState] producer coroutine, not during
 *   composition. It escapes uncaught before the producer can publish a result.
 *   Because the Recomposer's effect job is not supervised, the exception can
 *   fail the host's composition. It is not a recoverable parse result.
 *   No parse issues for that input are replayed to [onIssue].
 *   Hosts that need the failure as data should parse with
 *   [VektorParser.parse] themselves instead of using this overload.
 *
 * @param svg the SVG source markup to parse and render.
 * @param modifier applied to the outer container; see [Vektor] document overload.
 * @param contentScale how the document's viewBox is scaled to fit the canvas; see
 *   [Vektor] document overload.
 * @param alignment where the scaled content is anchored within the canvas; see
 *   [Vektor] document overload.
 * @param contentDescription the accessibility description for the rendered SVG;
 *   see [Vektor] document overload for the `null` / `""` / verbatim modes. Forwarded
 *   to the document overload.
 * @param assetResolver maps `<image>` hrefs to encoded bytes; see [Vektor] document
 *   overload.
 * @param fontResolver supplies blocking fonts by name, also to text inside nested-SVG `<image>`s. Pass a stable instance: a new one re-runs the font diagnostics and, when the document rasterized nested-SVG images, re-loads its assets.
 * @param strict if `true`, the parse throws [IllegalArgumentException] on the
 *   first parse error rather than producing a partial document. The throw
 *   happens in the [produceState] producer coroutine, not during composition
 *   — see the Gotchas above.
 * @param unknown policy for elements outside the supported SVG subset
 *   (default [UnknownPolicy.Drop]).
 * @param maxCreatedElements how many elements references may create; see [Vektor] document overload.
 * @param onIssue receiver for parse and render [SvgIssue]s. Defaults to dropping them.
 *   Use [rememberSvgIssues] to collect into an observable list.
 * @param effects app-registered shader effects; their uniform blocks run during draw.
 * @param debug overlays a debug/inspector layer when non-`null`; forwarded to the
 *   [Vektor] document overload, see there.
 * @param onLinkActivate receiver for `<a>` hyperlink activation;
 *   forwarded to the [Vektor] document overload, see there.
 * @param viewState zoom and pan plus the template and slot geometry queries; forwarded to the
 *   [Vektor] document overload, see there.
 * @param inputTargets ids of template elements that catch taps; see [Vektor] document overload.
 * @param onInputTarget receiver for taps on [inputTargets]; see [Vektor] document overload.
 * @param onPointerEvent receiver for pointer input (ADR-0033); forwarded to the [Vektor]
 *   document overload, see there.
 * @param imageDecoder `DefaultImageDecoder` or `withMaxPixels` keeps SVG `<image>` pictures and warnings; any other decoder replaces them. Keep custom instances stable.
 * @param slots declares Compose content painted inside the template; see [Vektor]
 *   document overload.
 * @see Vektor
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
    val currentOnIssue by rememberUpdatedState(newValue = onIssue)
    // Memoize parse on the string AND the parse-shaping params. parse is
    // suspend, so run it in a produceState keyed on (svg, strict, unknown).
    // Initial value null => render nothing until the first parse completes.
    // The value keeps the previous parse until the new one completes.
    val parsed by produceState<ParsedText?>(initialValue = null, key1 = svg, key2 = strict, key3 = unknown) {
        value =
            ParsedText(
                svg = svg,
                strict = strict,
                unknown = unknown,
                result = VektorParser.parse(xml = svg, strict = strict, unknown = unknown),
            )
    }
    val shown = parsed
    when (shown) {
        null -> {
            Box(modifier = modifier) {}
        }

        else -> {
            val result = shown.result
            // Replay parse issues into the live onIssue exactly once per parse
            // result, NOT every recomposition. LaunchedEffect keyed on the
            // ParseResult identity (which is memoized on svg/strict/unknown).
            LaunchedEffect(key1 = result) {
                result.issues.forEach { currentOnIssue(it) }
            }
            // While the previous text is on screen, the slots may already be those of the new one.
            CompositionLocalProvider(
                value =
                    LocalIsDocumentCurrent provides shown.isParseOf(svg = svg, strict = strict, unknown = unknown),
            ) {
                Vektor(
                    document = result.doc,
                    modifier = modifier,
                    contentScale = contentScale,
                    alignment = alignment,
                    contentDescription = contentDescription,
                    assetResolver = assetResolver,
                    fontResolver = fontResolver,
                    maxCreatedElements = maxCreatedElements,
                    onIssue = currentOnIssue,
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
        }
    }
}

/** The one [VektorSlotScope]: each [Slot] emits a [SlotBox] into the enclosing [SlotHost]. */
private object DefaultVektorSlotScope : VektorSlotScope {
    @Composable
    override fun Slot(
        key: Any,
        placement: SlotPlacement,
        geometry: () -> SlotGeometry?,
        order: Int,
        clipping: SlotClipping,
        modifier: Modifier,
        content: @Composable () -> Unit,
    ) {
        androidx.compose.runtime.key(key) {
            val markerId = remember { NodeId.mint() }
            val layer = rememberGraphicsLayer()
            val entry =
                SlotEntry(
                    key = key,
                    markerId = markerId,
                    placement = placement,
                    geometry = geometry,
                    order = order,
                    clipping = clipping,
                    layer = layer,
                )
            SlotBox(entry = entry, modifier = modifier, content = content)
        }
    }
}

/** The default `slots` lambda: declares nothing, so [Vektor] keeps its canvas-only path. */
private val NoSlots: @Composable VektorSlotScope.() -> Unit = {}

private const val NANOS_PER_SECOND: Float = 1_000_000_000f

/** The [result] of parsing [svg] with [strict] and [unknown]. */
private class ParsedText(
    private val svg: String,
    private val strict: Boolean,
    private val unknown: UnknownPolicy,
    val result: ParseResult,
) {
    fun isParseOf(
        svg: String,
        strict: Boolean,
        unknown: UnknownPolicy,
    ): Boolean = this.svg == svg && this.strict == strict && this.unknown == unknown
}
