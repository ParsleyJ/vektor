# AnimatedVektor: Compose-driven animation bindings

`AnimatedVektor` animates a VeKTor document with **Compose's own animation
runtime** (`Animatable`, `Transition`, `rememberInfiniteTransition`) by
*declaring attribute bindings*, replacing the hand-written per-frame
`doc.set(...)` fold from the
[animated dash reveal recipe](animated-dash-reveal.md). Compose stays the
clock — every easing, keyframe, spring, and interruption policy lives in the
animated `State` you read inside the block; VeKTor adds no timing engine.

```kotlin
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import com.parsleyj.vektor.compose.AnimatedVektor
import com.parsleyj.vektor.compose.animate

@Composable
fun PulseSample(baseDoc: SvgDocument) {
    // 1. Any Compose-animated value.
    val progress by rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
    )

    // 2. Declare what the value drives; AnimatedVektor derives the
    //    per-frame document and renders it through the Vektor path.
    AnimatedVektor(document = baseDoc) {
        animate("pulse", SvgCircle.R, 10f + 15f * progress)                      // direct value
        animate("fader", Attributes.Style) { it.copy(opacity = progress) }      // transform
    }
}
```

Runnable version: `AnimatedVektorSample.kt` in `:vektor-samples`
("Animated bindings" in the catalog's Interactive group).

## The four `animate` overloads

Targets are addressed by `NodeId` (from the `Build` DSL — every builder
returns its node, so capture `node.nodeId`) or by SVG `id="..."` string
(first occurrence wins, as in `getElementById`). Each target form pairs with
a direct value or a transform:

```kotlin
animate(id: NodeId, attr: Attribute<N, V>, value: V)
animate(svgId: String, attr: Attribute<N, V>, value: V)
animate(id: NodeId, attr: Attribute<N, V>, transform: (V) -> V)
animate(svgId: String, attr: Attribute<N, V>, transform: (V) -> V)
```

Any typed lens works: `Attributes.Style`, `Attributes.Transform`, geometry
lenses (`SvgCircle.R`, `SvgRect.Width`, `SvgPath.D`, …), `SvgImage.Href`, etc.

## Semantics

- **Fold order:** bindings apply in declaration order via `set(...)`. Two
  bindings on the same `(target, attribute)`: the **later wins**. A transform
  reads the **folded** value, so it composes with bindings declared before it.
- **Missing / mismatched targets:** a binding whose target id is absent, or
  whose node type doesn't match the lens (e.g. `SvgCircle.R` on a `<rect>`),
  reports a `Severity.Warning` through `onIssue` and is **skipped** — the
  animation never throws because a node disappeared from the document.
- **No state footgun:** the derived per-frame document exists only as a plain
  value inside `AnimatedVektor`. The dash-reveal recipe's warning ("do NOT
  store the derived doc in `mutableStateOf`") is enforced by construction.

## Assets load once

The base document's `<image>` assets are resolved once per
`(document, assetResolver)` and the fold runs over the *loaded* base, so the
fresh document produced every frame inherits resolved image refs and never
re-triggers resolution or decoding. (Without this, each frame would restart —
and cancel — the async asset load.) If a binding writes a **new unresolved**
`ImageRef` through `SvgImage.Href`, that ref is loaded by the regular `Vektor`
path per document; prefer binding already-`Resolved` refs when swapping images
per frame.

## Performance

Per-frame cost is bounded by structural sharing plus the core value-keyed
projection cache: `set` rebuilds only the edited node's spine (siblings stay
reference-equal), and unchanged subtrees re-project as cache hits. Measured
figures live in the AnimatedVektor section of
[`docs/perf-baseline.md`](../perf-baseline.md) (probe:
`AnimatedVektorPerfProbe`, gated behind `RUN_PERF=1`) — the fold itself is
microseconds; the re-projection scales with *document* size, not change size.
Verify on your own document with the debug overlay's recomposition flash —
only the bound nodes' regions should flash while animating:

```kotlin
AnimatedVektor(baseDoc, debug = DebugOverlay(flash = FlashConfig())) { ... }
```

When you need the raw mechanism (or a custom derivation the binding DSL can't
express), the manual fold in the
[animated dash reveal recipe](animated-dash-reveal.md) remains fully
supported — `AnimatedVektor` is sugar over exactly that pattern.
