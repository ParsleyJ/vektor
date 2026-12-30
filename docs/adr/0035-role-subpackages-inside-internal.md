# 0035 — Role subpackages inside `internal`

- Status: Accepted (2026-12-13)
- Deciders: ParsleyJ
- Extends: [ADR-0001](0001-core-package-and-file-organization.md) (internals
  mirror the public subpackages)
- Related: ADR-0002 (Koin isolation), ADR-0029 (stage verbs), ADR-0030
  (module classes and constructor injection)

## Context

ADR-0001 says where a declaration lives by area: public code at the area root,
implementation in the area's `internal` package. It says nothing about what an
`internal` package may depend on. Pure rules, caller-facing glue and I/O
(bytes, codecs, text measurement, canvases) sit side by side, so a rule can
reach a platform service directly and nothing marks which code is safe to test
without one.

## Decision

1. **Areas and public roots stay as ADR-0001 sets them.** Each area keeps its
   public package root and its `internal` package. Inside `internal`, code is
   grouped by role:

   ```
   <area>.internal.domain    pure rules and use cases
   <area>.internal.inbound   adapters translating caller input into use-case calls,
                             including code that reads or writes the caller's
                             text format
   <area>.internal.outbound  implementations of the ports `domain` declares, for
                             I/O and platform services: bytes, codecs, text
                             measurement, canvases
   <area>.internal.di        the module's Koin wiring: module declarations, the
                             isolated container and the use cases looked up
                             from it once
   ```

   Every package under `<area>.internal` is one of these four role packages
   or a subpackage of one. The first segment under `inbound` or `outbound`
   names one adapter, and deeper subpackages belong to it: the parser's
   `parser.internal.inbound.svg` with `svg.xml`, `svg.css`, `svg.handlers`
   and `svg.coercion` is one adapter whose packages may import each other.
   Parsing or serializing a text format is not domain
   work: `domain` holds only passes over the library's object model.

2. **Dependencies point inward: inbound → domain ← outbound.** `domain`
   depends only on the domain packages of its own module, on core model types
   and on the model's public edit API (`vektor-build`). Areas of one module may
   use each other's domain packages. `vektor-core` is the only module with
   several areas, and its areas do: `core.paint.internal.domain` and
   `core.projection.internal.domain` even import each other. The checks compare
   roles, not areas, so they flag neither such an import nor that cycle.
   Outbound
   implementations depend on the ports `domain` declares. A port is declared
   by the domain that calls it. An adapter never
   imports a peer adapter, inbound or outbound.
   `di` is the outermost layer. It may import anything in its own module,
   other modules' public API and `org.koin.*`. `domain`, `inbound` and
   `outbound` never import `di`; main code imports `org.koin.*` only from
   `di`. A port that wiring fills (a use case, a factory) reaches an adapter
   through its constructor, never through a lookup in `di`.
   *Note (2026-12-24):* "core model types" reads as core's public surface. Besides
   `core.model`, `core.style`, `core.geometry` and `core.paint`, domain code uses
   `SvgIssue`, `Severity`, `IssueSink`, `ImageRef` and `DecodedImage` from `core`,
   `Renderable` with its kinds, specs and tree functions from `core.projection`,
   and types and functions of `core.path`.
3. **Use cases** are `internal` classes with a single `operator fun invoke`,
   stateless, constructor-injected and bound in the module's Koin declaration
   (ADR-0030). Their names use the ADR-0029 stage verbs (`LoadAssets`,
    `ResolveNestedSvg`).
4. **The public module class is the inbound facade.** `VektorPipeline` and
   `VektorRasterizer` call use cases; `VektorParser` hands the caller's text
   to its inbound parser (`parser.internal.inbound.svg`), which builds the
   model and runs the domain passes. They gain no new public API. Facades, meaning main-source files in a package without an
   `internal` segment, may reference their own module's `di` entry points:
   that is how the wiring reaches callers. `vektor-compose` stays container-free (ADR-0002) and wires what
   it needs by constructor.
5. **Flow only at outbound reads.** An outbound read of external data returns
   `Flow`, even when a keyed query emits once. Pure calculations and commands
    return directly or suspend; no existing public caller gains a `Flow`.

*Amendment (2026-12-30):*

- Text drawing is not extracted further; `TreeRenderer` stays the boundary until a new reason, such as a second renderer backend.
- Splice code stays in `SlotSplice.kt` and does not move to an `internal.domain` package.

## Consequences

- Roles are adopted incrementally as code is moved. Unmoved `internal` code
  directly under `<area>.internal` is legal until it is moved.
  *Note (2026-12-24):* all of it has moved. `FinalGateTest` in the default Konsist
  test now rejects `internal` code of a library module outside the role packages.
- Konsist checks the dependency direction by package name, for every
  `.internal.domain`, `.internal.inbound`, `.internal.outbound` or
  `.internal.di` package and its subpackages: `di` may import anything;
  `domain`, `inbound` and `outbound` never import `di`. In main sources,
  `org.koin` is imported only from `di`, and non-facade code outside the role
  packages does not import `di`.
- Because K-19, the check above, classifies a file by its package name, its
  direction rule says nothing about a file whose package has no role segment,
  such as the public `Color.kt` in `core.paint`, which imports the area's
  `inbound` colour parsers.
- The use-case shape (decision 3) is a convention for `domain`, not a
  package-name check.
- Domain code is testable with plain values and mocked ports, without a
  platform backend.
- Trade-off: one more package level and a move per slice; Kotlin `internal` is
  module-wide, so moves stay mechanical (ADR-0001 Consequences).
