 Explicit non-goals for MVP (acknowledge to avoid scope creep)

     Software-rendering off-screen path; filters; masks; patterns; CSS <style> blocks and selectors beyond tag/class/id; @font-face parsing; SMIL animations; full text shaping (kerning, ligatures, bidi); HTTP/file asset loading without a user-supplied AssetResolver; full multi-artifact module split.

     ---
     Open Items Deferred to Implementation Phase

     These don't change the plan shape, will be resolved during coding:
     - Exact attribute coercion helpers shape (one big when-on-property-name vs per-property typed parsers).
     - SharedFlow buffering / replay policy for document.changes.
     - Whether SvgAttributes is Map<String, String> only or stores parsed values for hot properties.
     - Pixel-diff tolerance tuning (start with RGB ≤ 2 / channel, ≤ 0.5% pixels; adjust against suite).
     - Whether the demo showcase Composable lives in :vektor's commonMain (as sample code) or a new :vektor-samples source set.

     MVP Build Notes (post-implementation)

     End-to-end pipeline proven on desktop: parse → mutable DOM → live mutation (setAttribute driving a pulsing radius) → renderer DrawScope walk → <text> node replaced by a multi-color Compose composable via slot dispatch + graphicsLayer transform decomposition.

     Bugs hit + resolutions worth recording:
     - Parser stack pop bug: XmlPull synthesises END for self-close <stop/>-style tags. SvgParser only pushes containers, so unconditional pop-on-END pops the wrong node and the tree collapses. Fixed: pop only when stack.last().tag == endName.
     - Slot list staleness: renderer.slots was a plain MutableList. Composition reads it before Canvas's draw populates it → first frame had no slot composables, no Compose state invalidation either. Fixed: slots is now a SnapshotStateList; writes from inside onDraw invalidate the outer composition.
     - Slot bbox guesstimate for <text>: current bbox (x, y - 16, x + 100, y) is a placeholder until a real TextMeasurer-driven measurement is wired into nodeLocalBoundingBox. Visually slot text scales with the viewBox factor (correct in the model, ugly in this demo). Real bbox is the immediate follow-up.

     Demo Composable lives in :vektor-core's commonMain/App.kt; demo apps still call App(). Splitting samples into a separate source set deferred.