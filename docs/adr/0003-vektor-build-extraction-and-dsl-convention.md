# 0003 — vektor-build extraction, receiver-free DSL convention, and internal edit kernel

- Status: Accepted (2026-06-23)
- Deciders: ParsleyJ

## Context

`vektor-core` carries two cohesive but separable concerns: the **type model** (sealed
`SvgNode` hierarchy, `Attribute`, projection pipeline, paint resolution) and the
**document construction + mutation API** (`Build`, `document(...)`, `set`/`get`/`append`/
`remove`/`replace`). Keeping them in one module forces every downstream consumer of
the model to pull in the build vocabulary even when they never construct documents
programmatically (e.g. a pure render consumer).

Separately, the existing `PathBuild.kt` established a **context-parameter DSL style**
(`context(scope: PathScope) fun moveTo(...)`) that is preferable to extension-receiver
lambdas for composable builder helpers. This convention was never generalised or
written down as the house style for the whole DSL surface.

Finally, the public mutation lenses (`set`, `append`, `remove`, `replace`) operate on
`SvgDocument` internals (`parentOf`, `childIndexOf`, private helpers such as
`rebuildRoot`, `pathFromRoot`). A naïve module extraction would force those helpers
public. The extraction therefore requires a seam between the kernel (stays private in
core) and the lenses (move to `vektor-build` in a later step).

## Decision

### 1 — New module `vektor-build`

A new Gradle module `vektor-build` holds the document **construction and mutation**
API extracted from `vektor-core`. The dependency arrow is:

```
vektor-build → vektor-core (only)
```

`vektor-parser` is permitted to depend on `vektor-build`. No other module reversal is
introduced; `vektor-core` does not depend on `vektor-build`.

Goal: tidiness and shrinking the core surface. Not a performance or API-stability
driver (v1 is still private).

### 2 — Receiver-free DSL house style via context parameters

The build DSL uses Kotlin **context parameters**, not extension receivers. Builder
functions are declared as top-level:

```kotlin
context(scope: XScope)
fun someBuilderFn(...) { ... }
```

Block-lambda parameter types are `context(XScope) () -> Unit`, not `XScope.() -> Unit`.
Scope classes carry `@VektorDsl` for DslMarker isolation. DslMarker applies uniformly
to context parameters (a context argument satisfies the marker isolation rules the
same way a receiver does) — see Kotlin KEEP notes/0005-dsl-marker.md for the
relevant spec language. This generalises the existing `PathBuild.kt` precedent (where
`PathScope.() -> Unit` is used for the block but `context(scope: PathScope) fun ...`
is the vocabulary style) to the whole DSL surface.

### 3 — Internal edit kernel + friend-path seam

The public edit lenses (`set`/`get`/`append`/`remove`/`replace`) will move to
`vektor-build` in a later extraction step, but they depend on `vektor-core`
`internal` machinery (`rebuildRoot`, `pathFromRoot`, `childIndexOf`, `parentOf`).
To preserve `internal` encapsulation across the module boundary the following seam
is used:

- An `internal fun SvgDocument.setAttrInternal(...)` (and analogous helpers) lives
  in `vektor-core`. It performs the structural-sharing replace and returns a new
  `SvgDocument`.
- `vektor-build` reaches these kernels via Gradle **friend-paths**
  (`associateWith(vektor-core-compilation)`), giving its compilation unit access to
  `vektor-core`'s `internal` declarations.
- Fallback ladder (in priority order) if friend-paths prove infeasible: (a)
  `@PublishedApi internal` + inline wrappers; (b) a `@RequiresOptIn`-gated public
  kernel object to be opted into only by `vektor-build`.

The kernel functions carry the `Internal` suffix to make their provisional status
visible in IDE completions and deter direct use outside the intended seam.

### 4 — Package identity

Per the **façade rule** established in ADR-0001:

- Public entry points (`Build`, `document`, edit lenses) live at the short root
  `com.parsleyj.vektor.*`.
- Scopes, builder vocabulary functions, and `VektorDsl` live at
  `com.parsleyj.vektor.build.*`.

## Consequences

- `vektor-core` stays focused on types and the projection pipeline; build-time
  construction is a separate concern with a separate dependency footprint.
- The context-parameter convention is now the declared house style for all new DSL
  scope vocabulary; existing `PathScope.() -> Unit` block type is grandfathered.
- The `*Internal` kernel functions are not part of the public API and are not
  subject to the usual stability guarantees — they may be inlined, renamed, or removed
  once the extraction is complete and friend-path access is established.
- The friend-path seam is a Gradle build concern, not a Kotlin language concern;
  it does not appear in published artefacts.
- This ADR extends ADR-0001's façade rule to the new module; the module package-root
  convention (`com.parsleyj.vektor.<module>.*` for implementation) applies to
  `vektor-build` under `com.parsleyj.vektor.build.*`.
