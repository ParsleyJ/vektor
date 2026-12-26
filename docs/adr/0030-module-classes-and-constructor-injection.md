# ADR-0030 — Module classes and constructor injection

- Status: Accepted (2026-12-07); implemented in all three slices (parser,
  core, render), `withModuleOverride` removed
- Deciders: ParsleyJ
- Updates: [ADR-0002](0002-koin-di-isolation-per-module.md) (resolution sites
  and test substitution)
- Related: issue #272, issue #16 (Koin compiler plugin)

## Context

ADR-0002 gives each of `vektor-core`, `vektor-parser` and `vektor-render` an
isolated Koin container, used as a service locator from top-level and
extension functions:

- `RenderTree.kt` (3 gets), `ToCanvas.kt`, `Rasterize.kt`, `SvgRenderer.kt`
  resolve from `CoreKoin` / `RenderKoin`.
- `Parse.kt` resolves `SvgParser` with `parametersOf(...)`; `SvgParser` has no
  injected dependencies.
- Tests substitute bindings through `vektor-test-support`'s
  `withModuleOverride`.

The objection (#272): the problem is not missing documentation but Koin's
structure. Declarations, injections and provisions should all live inside
module declarations, not at call sites.

## Decision

The rulings:

1. **Keep Koin, restructure it.** All declarations, injections and provisions
   happen only inside module declarations. Dependencies arrive by constructor
   injection. No `KoinComponent`, no `by inject()`, and the parser is
   constructed without `parametersOf`.
2. **Public functions become methods of public classes.** This is a breaking
   public-API change.
3. **One public class per module.**
   - parser: `parse`
   - core pipeline: `renderTree`, `intrinsicBounds`, `toCanvas`
   - renderer: `rasterize`, `rasterizeTo`, `rasterizeToPng`, `rasterizeSvg`,
     `rasterizeSvgTo`, `prepareSvg`, `prepareSvgUnloaded`, and the former
     `SvgRenderer.draw` (now `VektorRasterizer.draw`)

   The class names must not clash with the Compose function `Vektor()`.
4. **Internal constructor plus a default instance.** Each class has an
   `internal` constructor and a `companion object Default : TheClass(...)`
   built from the module's Koin container, like kotlinx `Json`. Callers write
   `VektorParser.parse(...)` (the companion) or use an injected instance.
5. **Remove today's top-level and extension functions.**
6. **Tests use constructor injection with Mokkery mocks** (`dev.mokkery`
   3.6.0, Apache-2.0, supports Kotlin 2.4.0–2.4.21). `withModuleOverride` is
   dropped once nothing uses it.
7. **Do not adopt the Koin compiler plugin (#16) now.** The existing Koin
   module verification tests are extended to cover the new classes. #16 stays
   open.

   How it is checked (implementing head): koin-test's reflective `verify()`
   only inspects public constructors, so it cannot see an `internal`
   constructor or a binding typed as an interface. Each module instead has a
   `commonTest` graph test that builds a fresh container from the module,
   resolves every constructor dependency of the module class with `get()`,
   and runs one call on the result; it fails when a binding is missing.
   Core and render (slices 2 and 3) follow the same pattern for
   `VektorPipeline` and `VektorRasterizer`.

Chosen during implementation (the maintainer may overrule):

- **Class names:** `VektorParser` (parser), `VektorPipeline` (core),
  `VektorRasterizer` (renderer).
- **`Default`** is `companion object Default : TheClass(...)`, typed as the
  class; the class is `open` with an `internal` constructor, so only the
  module itself can subclass or construct it.
- **`vektor-compose` gets no class.** It is a Compose function surface with no
  container (ADR-0002).
- **Migration is straight removal**, no deprecated shims: the library is
  `0.0.0-SNAPSHOT` and unpublished.
- **Slicing:** parser first (with this ADR and the Mokkery probe), then core,
  then render; `withModuleOverride` goes in the last slice.

`VektorPipeline.intrinsicBounds(document)` replaces the former document extension.
It measures the tree from the receiving pipeline's `renderTree`, so bounds use
the same injected stages as rendering. The extension is removed without a shim.

### Per-call state

`SvgParser` holds per-document state (the source, the policies), so it cannot
be a constructor dependency of `VektorParser` itself. The module binds an
internal `fun interface SvgParserFactory` instead, and `VektorParser` takes
that factory by constructor. The per-call arguments are plain function
arguments, not Koin parameters.

In render (slice 3), the values that outlive a call carry the rasterizer
that made them instead of resolving it again: `PreparedSvg` and the
nested-SVG `SvgAwareImageDecoder` take the `VektorRasterizer` by internal
constructor (so a nested `<image>` shares the outer call's parser, pipeline and
renderer; its own projection is not cached, as each load parses it anew),
and `patternBrush` receives the calling `TreeRenderer` to draw its tile.
`VektorRasterizer.Default` takes `VektorParser.Default` and
`VektorPipeline.Default` through bindings in the render module.

## Mokkery probe (slice 1)

Checked by compile-and-run tests in `:vektor-parser` `commonTest`:

- `MokkeryProbeTest` mocks a plain `internal interface` and an
  `internal fun interface` (`ProbeFn`); `ParserBindingTest` mocks the real
  `internal fun interface SvgParserFactory`;
- passes on JVM, JS (browser) and Wasm/JS (browser) tests (2026-12-07).
  iOS and Android device tests are not run in this gate and were not probed;
  the library's Android target is JVM bytecode, so the JVM result is the
  closest evidence there.

## Consequences

- Public API breaks for every consumer of the moved functions; the `.api`
  dumps change and `CHANGELOG` carries a breaking-change entry.
- ADR-0002's "one isolated container per module", "no `startKoin`",
  "`vektor-compose` has no container" and "Koin never leaks into the public
  API" points still hold. Its "resolution sites vary by lifecycle" and "test
  substitution goes through `withModuleOverride`" points are replaced by this
  ADR.
- Tests substitute collaborators by constructing the class with mocks, not by
  overriding container modules.
