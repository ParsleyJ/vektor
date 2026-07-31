package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.render.loadSvgAssets

/**
 * [Vektor] with Compose-driven animation bindings (issue #166, the Level 1
 * ergonomic layer): declare per-attribute bindings in [bindings] instead of
 * hand-folding `doc.set(...)` every frame. Compose owns the clock — all
 * timing (easing, keyframes, springs, interruption/retargeting) lives in
 * whatever animated `State` the block reads; this composable adds no
 * `withFrameNanos` loop of its own.
 *
 * Per recomposition the block is re-collected, the bindings fold
 * `set(...)` over the base [document] into a plain value (never Compose
 * state — the derived-document-in-`mutableStateOf` infinite-recomposition
 * footgun from `docs/recipes/animated-dash-reveal.md` is unrepresentable
 * here), and the result delegates to [Vektor] verbatim: slots, asset
 * resolution, alignment/contentScale, semantics, and the [debug] overlay
 * all behave exactly as in [Vektor]. Structural sharing keeps untouched
 * sibling subtrees reference-equal, so per-frame re-projection stays
 * incremental and slot content outside the animated nodes does not
 * recompose.
 *
 * `<image>` assets of [document] are resolved ONCE (keyed on
 * `(document, assetResolver)`) before the fold, so a per-frame derived
 * document never re-triggers asset loading.
 *
 * Reading a Compose animated value:
 * ```
 * val progress by rememberInfiniteTransition().animateFloat(
 *     0f, 1f, infiniteRepeatable(tween(2500, easing = LinearEasing)),
 * )
 * AnimatedVektor(baseDoc) {
 *     animate(pathId, Attributes.Style) { it.copy(strokeDashOffset = len * (1f - progress)) }
 * }
 * ```
 *
 * Note: the [animate] binding functions resolve against this scope by
 * context; they are unrelated to `androidx.compose.animation.core.animate`
 * (the suspend one), which cannot apply inside the block.
 *
 * Missing or type-mismatched binding targets report a
 * [com.parsleyj.vektor.core.Severity.Warning] through [onIssue] and are
 * skipped — consistent with the lenient edit/render contract; animation
 * never throws because a node disappeared from [document].
 *
 * @param document the base document; bindings derive the per-frame variant.
 * @param assetResolver maps `<image>` hrefs to encoded bytes; keys the
 *   base-document asset preload. Pass a remembered/stable instance — this
 *   composable recomposes on EVERY animation frame, so an instance created
 *   inline in composition re-keys (cancels and restarts) the preload each
 *   frame. See [Vektor]'s parameter doc for the same contract.
 * @param slotResolver as in [Vektor]; the same stable-instance rule applies —
 *   an inline resolver re-projects the document every frame.
 * @param bindings declaration block, re-executed each recomposition; see
 *   [AnimationBindingScope] for fold order and last-wins semantics.
 *
 * All other parameters mirror [Vektor] and pass through unchanged.
 */
@Composable
fun AnimatedVektor(
    document: SvgDocument,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    contentDescription: String? = null,
    assetResolver: AssetResolver = DefaultAssetResolver,
    onIssue: (SvgIssue) -> Unit = {},
    slotResolver: SlotResolver = NoopSlotResolver,
    debug: DebugOverlay? = null,
    bindings: context(AnimationBindingScope) () -> Unit,
) {
    // Same liveness discipline as Vektor (issue #50): binding folds and the
    // asset preload report to the LATEST callback without re-keying anything.
    val currentOnIssue by rememberUpdatedState(onIssue)
    // Preload the BASE document's assets once per (document, assetResolver).
    // The per-frame folded documents inherit the resolved ImageRefs, so the
    // downstream Vektor's own prepareSvg finds nothing pending — without
    // this, every frame's fresh document would restart (and cancel) asset
    // decoding. Until the load completes, folds run over the unloaded base:
    // same frame-0 contract as Vektor (images reserve bounds, paint nothing).
    val loadedBase by produceState(initialValue = document, document, assetResolver) {
        value = loadSvgAssets(document, assetResolver) { currentOnIssue(it) }
    }
    // One scope for the composition's lifetime; reset + re-collect on every
    // execution keeps the pass idempotent (abandoned compositions included).
    // State reads inside the block subscribe THIS recompose scope — that is
    // the animation restart driver.
    val scope = remember { AnimationBindingScope() }
    scope.reset()
    with(scope) { bindings() }
    // Plain value, deliberately NOT held in any Compose state.
    val animated = applyBindings(loadedBase, scope.collected, currentOnIssue)
    Vektor(
        document = animated,
        modifier = modifier,
        contentScale = contentScale,
        alignment = alignment,
        contentDescription = contentDescription,
        assetResolver = assetResolver,
        onIssue = currentOnIssue,
        slotResolver = slotResolver,
        debug = debug,
    )
}
