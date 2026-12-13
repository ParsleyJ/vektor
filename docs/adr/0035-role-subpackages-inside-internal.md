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
   <area>.internal.inbound   adapters translating caller input into use-case calls
   <area>.internal.outbound  implementations of the ports `domain` declares, for
                             I/O and platform services: bytes, codecs, text
                             measurement, canvases
   ```

2. **Dependencies point inward: inbound → domain ← outbound.** `domain`
   depends only on the area's own domain and on core model types. Outbound
   implementations depend on the ports `domain` declares. An adapter never
   imports a peer adapter, inbound or outbound.
3. **Use cases** are `internal` classes with a single `operator fun invoke`,
   stateless, constructor-injected and bound in the module's Koin declaration
   (ADR-0030). Their names use the ADR-0029 stage verbs (`LoadAssets`,
   `HitTestPointer`, `ProjectScene`).
4. **The public module class is the inbound facade.** `VektorParser`,
   `VektorPipeline` and `VektorRasterizer` call use cases; they gain no new
   public API. `vektor-compose` stays container-free (ADR-0002) and wires what
   it needs by constructor.
5. **Flow only at outbound reads.** An outbound read of external data returns
   `Flow`, even when a keyed query emits once. Pure calculations and commands
   return directly or suspend; no existing public caller gains a `Flow`.

## Consequences

- Roles are adopted incrementally as code is moved. Unmoved `internal` code
  directly under `<area>.internal` is legal until it is moved.
- Konsist checks role packages by package name: the dependency direction and
  the use-case shape apply to every package ending in `.internal.domain`,
  `.internal.inbound` or `.internal.outbound`.
- Domain code is testable with plain values and mocked ports, without a
  platform backend.
- Trade-off: one more package level and a move per slice; Kotlin `internal` is
  module-wide, so moves stay mechanical (ADR-0001 Consequences).
