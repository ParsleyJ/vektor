# 0037 — Custom shaders: app-registered effects and backdrop roots

- Status: Proposed (2026-12-29)
- Deciders: ParsleyJ
- Amends: [ADR-0017](0017-enable-background-wontfix.md) (`enable-background="new"` now marks
  a backdrop root that shader effects read; `BackgroundImage` / `BackgroundAlpha` stay wontfix)
- Related: [ADR-0018](0018-filter-graph-model-and-color-interpolation.md),
  [ADR-0034](0034-slots-in-the-paint-pass.md), [ADR-0036](0036-gradients-mix-encoded-srgb.md)

## Context

Apps want a drawing to run custom pixel effects: a ripple under a finger, frosted glass over
what is drawn below, a shimmer that moves with time. Both rendering engines already run the
same kind of program. Skiko (desktop, iOS, web) has Skia's `RuntimeEffect` /
`RuntimeShaderBuilder` and `ImageFilter.makeRuntimeShader`; Android has `RuntimeShader` and
`RenderEffect.createRuntimeShaderEffect` from API 33. AGSL is Android's name for the same
Skia runtime-shader language (SkSL), so one program source can run on every platform.

"The pixels below a node" is SVG 1.1's `enable-background` / `BackgroundImage` idea, which
ADR-0017 declined. Neither platform backdrop fits: Android has none on a `Canvas`, and Skia's
`SaveLayerRec` backdrop would also capture the app UI drawn under the `Vektor` view.

A program is GPU code. A drawing that comes from outside the app must not be able to run it.

## Decision

### 1. Program language and checks

A program is a Skia runtime shader (SkSL / AGSL) with `half4 main(float2 p)`. There is no
hand-written allow-list: each platform compiles the program (`RuntimeEffect.makeForShader` on
Skiko, the `RuntimeShader` constructor on Android). A program that does not compile, an
unknown effect name, Android below API 33 and a canvas without hardware acceleration each
report one `SvgIssue` and draw the node **without** the effect, like the other effect
degradations. Compiled programs are cached by source text.

### 2. The program interface

| Name | Kind | Meaning |
|---|---|---|
| `content` | `uniform shader` | The node's own rendering (`SourceGraphic`). Required. |
| `backdrop` | `uniform shader` | What the nearest backdrop root has drawn so far (Decision 4). Optional. |
| `vkBox` | `uniform float4` | The node's box in the coordinates `p` arrives in: left, top, width, height. |
| `vkPixelRatio` | `uniform float` | Device pixels per document unit; under a non-uniform scale, the geometric mean of the two axes. |
| `vkTime` | `uniform float` | Seconds of the view's shared animation time, for animated effects (Decision 5). |

Built-in uniforms are set only when the program declares them. `(p - vkBox.xy) / vkBox.zw` is
the node-relative position on every platform, whatever space a platform hands `p` in. Colours
are encoded sRGB, unconverted, on every platform (as gradients, ADR-0036, and as Android's
filters already are); `color-interpolation-filters` does not apply to a shader step. Samples
from `content.eval` and `backdrop.eval`, and the colour `main` returns, are premultiplied by
alpha.

### 3. How a drawing names an effect (app-registered, the default)

The VeKTor namespace is `https://github.com/ParsleyJ/vektor` (prefix `vk` by convention;
a prefix counts when the document binds it to this URI).

- SVG: `vk:effect="ripple"` on any graphic or container element, typically a plain `<g>`,
  with `xmlns:vk` declared on the root.
- Build DSL: the `effect` attribute on the same elements.

The app supplies the program and its uniforms by name:

```kotlin
Vektor(
    document,
    effects = shaderEffectsOf(
        ShaderEffectEntry("ripple", ShaderEffect(program = RIPPLE_SKSL) { uniform("amp", amplitude.value) }),
    ),
)
```

The uniform block runs at draw time, so reading Compose `State` in it repaints without
recomposing or re-projecting, the same rule as slot geometry (ADR-0034). Its scope also gives the
node's document-space `bounds`, to map a pointer position into the node. The same registry
reaches `VektorRasterizer` and `PreparedSvg` drawing.

An effect node lowers to a one-step filter graph (`RenderEffectSpec.Shader`) through the existing
filter paths. On an element that also has `filter`, the effect step runs on the filter's result.
Its region is the element's rendered bounds. Hit testing is unchanged: a shader changes pixels,
not geometry.

### 4. Backdrop roots

A container with `enable-background="new"` (optionally `new x y w h`, which clips the
backdrop) is a **backdrop root**. While it draws its children it records them (a `Picture` on
Skiko, a `RenderNode` on Android); a reader inside it receives the recording made so far,
cropped to its own area, and its output is drawn into the recording in turn. A root records only
when a descendant reads the backdrop. A program that declares `backdrop` outside any root gets a
transparent backdrop and one warning.

Only shader effects read the recording. SVG 1.1 `in="BackgroundImage"` / `in="BackgroundAlpha"`
keep ADR-0017 Decision 2 (default input plus a warning): browsers and the resvg / Chromium
oracles implement Filter Effects Level 1, which removed these inputs.

### 5. Animated effects and time

`ShaderEffect(animated = true)` makes the view draw a frame on every tick of the composition's
`MonotonicFrameClock` while the effect is on screen, and sets `vkTime`. Time comes from that
injected frame clock, never from a system clock (K-17), so tests drive it with their own clock.
All animated effects in one view share one time: seconds since the view's frame loop started,
when the first animated effect appeared. An effect that appears later reads the same running
time, so a program that needs its own start must offset it in its uniforms. Headless rendering
takes the time as an explicit input. Effects that are not animated never schedule frames.

### 6. No programs in the document

A drawing names effects; it never carries program source. Only the app registers programs, so
an SVG file from outside cannot run GPU code.

## Consequences

- Effects work on desktop, iOS, web and Android 13+; older Android and software canvases draw
  the node without the effect and say so.
- On Android, masked shader effects also draw without the effect and report a warning:
  the mask path records into a software bitmap.
- ADR-0017's fixtures keep their dispositions: `BackgroundImage` still falls back.
- Android 13 ships an older Skia than Skiko 0.156.1: a program can compile on one and not the
  other. Each platform reports its own compile failure.
- Re-recording a backdrop costs one picture per reader per frame; a cache keyed on what lies
  under the reader is a later speed-up, as is Skia's `SaveLayerRec` backdrop on Skiko.

## Alternatives rejected

- **Programs in the document** (a `<vk:feShader program="#id">` filter primitive with a
  `<vk:program>` source element, even behind an opt-in): a file from outside the app could run GPU
  code, and a second way to name a program doubles the surface. It can be proposed again on its own.
- **Platform backdrop filters:** Android has none on a `Canvas`, and Skia's would capture the
  host UI under the view.
- **A hand-written SkSL subset checker:** both platforms already compile and report errors; a
  second parser would drift from them.
