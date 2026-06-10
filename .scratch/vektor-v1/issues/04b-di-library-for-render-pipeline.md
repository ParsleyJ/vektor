# 04b — Replace hand-rolled RenderPipeline bindings with a DI library

Status: ready-for-human

## Parent

`.scratch/vektor-v1/PRD.md`

## What to build

Replace the hand-rolled `RenderPipeline` bindings object (introduced in issue 04, per the grill-me Q8b answer) with a real DI library so the projection-pipeline stages — `ExpandUses`, `CascadeStyle`, `ProjectGeometry`, `ToCanvas` — can be bound declaratively, swapped per environment (tests, alternate render backends, headless vs on-screen), and extended without growing the manual `Bindings.with(...)` surface.

Issue 04 left a temporary scaffolding object in `:vektor-core`:

```kotlin
internal object RenderPipeline {
    data class Bindings(val expandUses, val cascadeStyle, val projectGeometry, val toCanvas)
    val Default: Bindings = Bindings(IdentityExpandUses(), IdentityCascadeStyle(), CircleAndSvgProjectGeometry(), IdentityToCanvas())
    fun with(...): Bindings
}
```

This object exists so issue 04 could ship without committing to a specific DI library. Replacing it cleans up that scaffolding *and* unlocks per-stage substitution in later phases (Compose-canvas vs Skia-direct render backends; in-process tests overriding the projection stage with a recording stub).

## Decisions to make during the issue

- **Which DI library.** Candidates: Koin (popular KMP-friendly, runtime DI), Kotlin-Inject (compile-time DI, KSP-based), kodein-di. Trade-offs: Koin is the lowest-friction adoption but is runtime-resolved and slower at startup; Kotlin-Inject is compile-time-safe but adds KSP to every consuming module; kodein-di sits between the two.
- **Scope of DI adoption.** Whether DI is confined to the projection pipeline or also extends to the renderer (`SvgRenderer`, `PathTranslator` cache), the parser stages, and the asset-loading stack.

## Acceptance criteria

- [ ] Hand-rolled `RenderPipeline.Bindings` / `RenderPipeline.Default` / `RenderPipeline.with(...)` removed; the pipeline stages are bound via the chosen DI library instead.
- [ ] Existing per-stage tests (`ProjectGeometryTest.renderTree honors a custom binding for stage isolation`, `... forwards isSlot to projectGeometry`) still pass — the substitution mechanism continues to work, just under a DI surface.
- [ ] Public `SvgDocument.renderTree(isSlot)` signature unchanged. Default behavior identical.
- [ ] Documented choice of DI library in CONTEXT.md (or an ADR if the trade-off needed more space).

## Blocked by

- `04-tracer-bullet-circle-onscreen.md`
