# ADR-0023 — SVG 1.1 requirement → test traceability

- Status: Accepted (2026-07-05)
- Deciders: ParsleyJ

## Context

VeKTor's only conformance mechanism has been the resvg **pixel** oracle scored by
SSIM (`vektor-render/test-resources/expected.toml`, ADR-0013). That proves
rendering *fidelity* for the fixtures resvg covers, but it answers nothing about
*which normative requirements of the SVG specification are actually tested*.
Requirements were, at best, cited informally in test KDoc (e.g. "SVG §7.10",
"SVG §11.6.2") with no machine-checkable link, so coverage of the standard was
invisible and unenforced.

We want the **SVG 1.1 (Second Edition)** Recommendation to be a first-class test
source: every normative statement catalogued, and every requirement we claim to
implement provably covered by a test.

## Decision

### 1. A machine-readable requirement catalog

Normative statements are catalogued under `docs/conformance/svg11/`, one TOML
file per spec chapter. Each requirement carries a stable id
(`SVG11.<section>.<ordinal>`), the spec section + HTML anchor, its RFC-2119
`level` (plus an `ERROR` level for the spec's frequent "… is an error"
constraints), the **verbatim** normative text, and a project `status`. The TOML
shape and its ktoml parse deliberately mirror `expected.toml` / `Manifest.kt`.

Spec text is reproduced verbatim under the W3C Document License with attribution
in `docs/conformance/W3C-LICENSE-NOTICE.md`. The schema also permits
section+anchor+paraphrase if verbatim reproduction is ever undesirable.

### 2. `@covers` markers as the canonical mapping

A test declares coverage with a `@covers SVG11.x.y.zz` KDoc tag (or inline
`// covers:` comment). Markers in test sources are canonical; the catalog does
not hand-maintain a reverse index, so renaming a test never edits the catalog.
This formalizes the pre-existing habit of citing `§` in test KDoc.

### 3. A graduated coverage checker

`:vektor-conformance` (a JVM-only tooling module) hosts the catalog loader, a
source scanner, and `ConformanceTraceabilityTest`, which runs under
`./gradlew check`. It asserts: no marker names an unknown id; every
`implemented` requirement has ≥1 marker; no `backlog` requirement has a marker
(that is the signal to graduate it); every `excluded` requirement justifies
itself in `notes`.

Enforcement is **graduated**, exactly like the resvg two-tier floor policy: only
`implemented` requirements carry a hard obligation. Newly ingested chapters land
as `not-implemented`/`out-of-scope` backlog and cost nothing until a maintainer
graduates a requirement to `implemented` — which is precisely when its test is
written. The status is modelled as a sealed hierarchy so the obligation lives at
the type level (`Status.Enforced`), mirroring `EntryPolicy.WithThreshold`.

### 4. A repeatable ingestion pipeline

`docs/conformance/tools/ingest-svg11.main.kts` fetches each chapter (per
`_index.toml`), extracts normative sentences, and seeds/updates catalogs
idempotently (unchanged text is left untouched; changed text is flagged; removed
statements are marked stale, never deleted). It is manual/property-gated, never
part of `check`.

## Consequences

- **Coverage of the standard is now visible and enforced.** A requirement marked
  `implemented` without a test fails the build; the checker's anti-vacuity guard
  pins that the gate actually bites.
- **Spec divergences are surfaced honestly.** Where VeKTor follows SVG2 rather
  than SVG 1.1 (e.g. negative radius auto-mirroring vs. "is an error"), the SVG
  1.1 requirement is recorded as `partial` with a note instead of being hidden.
- **Rollout is incremental.** Chapter 9 (Basic Shapes) is fully wired as the
  proof; the remaining chapters are ingested as backlog over time without
  breaking CI. `_index.toml` tracks per-chapter state.
- **A new module.** `:vektor-conformance` is a plain `kotlin("jvm")` module (not
  KMP): it is internal test tooling that reads files off disk, so it deliberately
  avoids the Android/iOS/JS/Wasm compilation the KMP convention plugin implies.
- **Verbatim spec text carries a licensing obligation**, discharged by the W3C
  attribution notice; the paraphrase fallback remains available.
