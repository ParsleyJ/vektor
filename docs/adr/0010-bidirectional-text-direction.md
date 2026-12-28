# ADR-0010 — Bidirectional text: `direction` and `unicode-bidi`

- Status: Accepted (2026-06-26)
- Deciders: ParsleyJ

## Context

SVG/CSS `direction` (inherited, `ltr | rtl`) sets the inline progression
direction for text and the reference edge for `text-anchor`. `unicode-bidi`
(not inherited, `normal | embed | bidi-override | isolate | isolate-override |
plaintext`) controls how an element participates in the Unicode Bidirectional
Algorithm (UBA) relative to its `direction` base.

Before TXT-3 (issue #190), the render-side text layout (then `TextLayout.kt`,
since split into `TextLayoutHorizontal.kt` / `TextLayoutVertical.kt`)
hardcoded `LayoutDirection.Ltr` in
the Compose measurement call. Neither property was modelled, parsed, or
threaded to the renderer; `text-anchor` always anchored to the left edge
regardless of text direction.

Three decisions were required:

1. **How to model** the two properties in the style and projection layers.
2. **How to implement RTL rendering** without owning a UBA engine.
3. **How to reconcile `text-anchor` semantics under RTL.**

## Decision 1 — `enum class Direction` and `enum class UnicodeBidi`

Introduce `enum class Direction { LTR, RTL }` (two members matching the SVG
`ltr | rtl` keywords) and `enum class UnicodeBidi { NORMAL, EMBED,
BIDI_OVERRIDE }` (the honored subset of the CSS Writing Modes vocabulary;
see scope boundary below).

Enums are chosen for both — not sealed interfaces — because neither property
carries payload beyond its keyword. This follows the `Visibility` / `FontStyle`
/ `PaintOrderSlot` precedent: sealed sums carry data, enums label distinct
states.

**`direction` is inherited.** It follows the `visibility` / `textDecoration`
null-propagation pattern: not seeded in `Style.INITIAL`, `null` propagates
through `InheritingCascadeStyle` via `own.direction ?: inherited.direction`,
and the resolved boundary (`ResolvedStyle.direction`) defaults `null` →
`Direction.LTR` via `SvgInitialValues.DIRECTION`. Unset nodes preserve
copy-on-write identity.

**`unicode-bidi` is NOT inherited.** It follows the `baselineShift` /
`transformOrigin` own-only precedent: not seeded in `Style.INITIAL`, only the
element's own authored value applies (`unicodeBidi = own.unicodeBidi`), and the
resolved boundary defaults `null` → `UnicodeBidi.NORMAL`.

Both properties are **presentation attributes** (not CSS-only like
`mix-blend-mode` / `isolation`): honoured both as bare
`direction="..."` / `unicode-bidi="..."` attributes and via `style=""`/CSS.
They are registered without `cssOnly = true` in `StyleAttributeReader`.

## Decision 2 — Lean on Compose/Skia paragraph-level bidi, NOT a custom engine

VeKTor does NOT implement the Unicode Bidirectional Algorithm. Instead:

- The resolved `direction` is threaded through to `ResolvedTextStyle.direction`
  and passed to the Compose `measurer.measure(...)` call as the explicit
  `layoutDirection` parameter (`LayoutDirection.Ltr` or `LayoutDirection.Rtl`).
- The same `direction` is also set as `TextStyle.textDirection`
  (`ComposeTextDirection.Ltr` / `ComposeTextDirection.Rtl`), which sets the
  paragraph base direction for Compose's own UBA run. Skia then shapes RTL and
  mixed-direction runs internally.

**Amendment (2026-12-28):** Bidi order is resolved per run, so runs stay in
logical order when mixed-direction text spans them; bidi still applies within each run.
Laying out a chunk once and painting run parts did not reliably preserve shaping
and paint: per-character clipping was wrong even in one colour; different colours
drifted on Android for Arabic and ligatures such as `ffi`.

`unicode-bidi` is carried through the pipeline (`ResolvedTextStyle.unicodeBidi`)
but has **no additional effect beyond `direction`**: Compose exposes no
per-run embedding-level override API. The `bidi-override` keyword is therefore
honored only to the extent that setting the paragraph base direction to RTL
happens to match the expected output. This is a best-effort approximation, not
a spec-compliant per-run override.

## Decision 3 — RTL text-anchor reference flip in `PenAccumulator.finish()`

In SVG, `text-anchor` is direction-relative:

| `text-anchor` | LTR reference edge | RTL reference edge |
|---------------|-------------------|-------------------|
| `start`       | left (shift 0)    | right (shift −w)  |
| `middle`      | center (shift −w/2) | center (shift −w/2) |
| `end`         | right (shift −w)  | left (shift 0)    |

For RTL text, `start` is the right edge and `end` is the left edge — the
opposite of LTR. `middle` is unchanged.

`PenAccumulator.finish()` implements this as a nested `when` over
`direction` (outer) and `textAnchor` (inner), with no `else` branches so
adding a new `Direction` or `TextAnchor` variant is a compile error at every
branch site. For `Direction.RTL`, the START/END shifts are swapped relative to
the LTR arms; `MIDDLE` produces identical output in both.

## Consequences

- **`direction:rtl`** base direction and the RTL anchor flip are fully
  operational. The `rtl.svg` fixture graduates at SSIM floor 98.
- **`unicode-bidi:bidi-override`** is honored on a best-effort basis. The
  `bidi-override.svg` fixture graduates at SSIM floor 98 because its expected
  output matches paragraph-level RTL. VeKTor does NOT implement a true per-run
  embedding-level override engine; mixed-direction content with explicit overrides
  may diverge from a spec-compliant reference renderer.
- **Deferred `unicode-bidi` keywords:** `isolate`, `isolate-override`, and
  `plaintext` are not in the `UnicodeBidi` enum and parse to `null` (unset,
  treated as `normal`). Authored `unicode-bidi="isolate"` is a no-op.
- **`writing-mode:tb`** (vertical writing) is unsupported and permanently
  skipped (`rtl-with-vertical-writing-mode.svg`). The `direction` model is
  inline-only; vertical block progression would require a separate axis.
- **`CascadeStyleTest` `assertSame` invariant is preserved.** Neither property
  is seeded in `Style.INITIAL`; unset nodes stay `null` through the cascade.
