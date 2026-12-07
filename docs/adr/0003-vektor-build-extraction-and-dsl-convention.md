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
driver (the project is still private).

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

---

## Amendment (2026-06-23) — Detached fragment-builder twins

### Context

The structural-edit lenses `SvgDocument.append(parentId, child)` and `replace(nodeId,
new)` accept a pre-built `SvgNode` as their payload. The block-taking DSL builders
(`g { }`, `defs { }`, `symbol { }`, `clipPath { }`, `text { }`, `linearGradient { }`,
`radialGradient { }`, `svg { }`, `path { }`) are declared
`context(scope: ContainerScope) fun g(block: ...) { ... }` and **append into** the
surrounding scope rather than returning a node. They cannot be used as lens payloads:
`ContainerScope` requires an internally minted construction context, and the side-effect
model (appending) is wrong at the call site.

`path { }` already had a detached form (`Build.path { }`) for historical reasons.
The twin pattern needs to be generalised and written down as a convention.

### Decision

#### 5 — Detached fragment-builder twins on `Build`

Every block-taking DSL builder gains a **detached twin** on the `Build` object:

```kotlin
Build.g { /* ContainerScope */ }         // returns SvgNode.Group
Build.defs { }                            // returns SvgNode.Defs
Build.symbol { }                          // returns SvgNode.Symbol
Build.clipPath { }                        // returns SvgNode.ClipPath
Build.text { }                            // returns SvgNode.Text
Build.linearGradient { }                  // returns SvgNode.LinearGradient
Build.radialGradient { }                  // returns SvgNode.RadialGradient
Build.svg { }                             // returns SvgNode.Svg
Build.path { }                            // (pre-existing)
```

Each twin:

1. Accepts the **same parameter list as its DSL builder counterpart** (same order,
   same names, same defaults for non-block params), with the block appended last.
2. Opens a fresh builder scope, collects the children/runs/stops produced by the block,
   then delegates to the **existing value factory** (`Build.g(children, …)` etc.) and
   returns the constructed node with a freshly minted `NodeId`.
3. Is a **thin delegate** — no logic beyond scope management and the value-factory
   call lives inside the twin.

> **Amended (issue #279):** the detached forms are now generated by `:vektor-build-ksp`
> as extension functions on `Build` (`BuildDetachedKt`) from the `@DetachedBlock` list
> factories, whose parameter order they follow. In package `com.parsleyj.vektor` no import
> is needed; other packages import `com.parsleyj.vektor.<name>`.

#### Design calls

**Block is required (no `= {}` default).** The twin's block parameter is mandatory:
`Build.g { }` compiles; `Build.g()` does not. Rationale: the value-factory overload
(`Build.g(children = listOf(...), ...)`) already covers the no-lambda, explicit-children
case; a silent empty-block default on the twin would produce an empty container with
no diagnostic at the call site — a footgun with no benefit.

**Parameter order mirrors the DSL builder.** Twin signatures are derived mechanically
from the corresponding DSL builder, so IDE autocomplete and muscle memory transfer
directly. The block is always last (standard Kotlin trailing-lambda convention).

### Consequences

- Lens payloads (`append`, `replace`) are now ergonomic: `document.append(id, Build.g { ... })`.
- No new model capability: the twins are purely additive ergonomics over existing
  value factories and `SvgNode` types.
- The required-block rule is the only deliberate divergence from the DSL builder
  counterpart; all other parameters mirror exactly.
- `path`'s pre-existing `Build.path { }` twin is retroactively covered by this
  convention — no change to its signature is needed.
