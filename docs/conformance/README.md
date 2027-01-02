# SVG 1.1 requirement → test traceability

This tree turns the **SVG 1.1 (Second Edition)** W3C Recommendation into an
automated test source. Every normative statement in the spec is catalogued with
a stable id, its verbatim text, and an implementation status; an automated
checker asserts that every requirement we claim to implement is actually covered
by a test.

It is the requirement-level complement to the resvg **pixel** suite
(`feature-rasterize/test-resources/expected.toml`): that proves *rendering fidelity*,
this proves *which parts of the standard are tested*. The two share a design —
a ktoml TOML manifest with graduated enforcement — on purpose.

## Layout

```
docs/conformance/
  README.md                 # this file
  W3C-LICENSE-NOTICE.md     # attribution for the reproduced spec text
  _index.toml               # chapter registry (drives the ingester + rollout)
  svg11/ch<NN>-<slug>.toml  # one catalog per spec chapter
  tools/ingest-svg11.main.kts   # repeatable spec → catalog ingestion
```

The checker, loader, and scanner live in the `:vektor-conformance` module; the
gate is `ConformanceTraceabilityTest`, run by `./gradlew check`.

## Requirement ids

`SVG11.<section>.<ordinal>` — e.g. `SVG11.9.2.09` is the 9th normative statement
in §9.2. Section numbers are frozen in a finalized Recommendation, so ids are
stable across re-ingestion. `<ordinal>` is the position of the statement within
its section in document order.

## Status model (graduated enforcement)

| status | meaning | checker obligation |
|---|---|---|
| `implemented` | built and expected to be tested | **MUST** have a `@covers` test |
| `partial` | implemented with a documented divergence, or incomplete | none (backlog); a marker triggers a graduation notice |
| `not-implemented` | recognized, not yet built/verified | none (backlog) |
| `out-of-scope` | deliberately unsupported | none, but `notes` is required |
| `not-testable` | normative but not mechanically testable here | none, but `notes` is required |

Only `implemented` requirements are enforced, so an ingested chapter can land as
pure backlog without breaking CI. You graduate a requirement to `implemented`
only when you add its test — which is exactly when the checker starts requiring
one. This mirrors the resvg suite's "tagged `fail` until it scores above the
floor, then graduate it" ratchet.

## Marking a test

Add a `@covers` KDoc tag naming one or more requirement ids to the `@Test`:

```kotlin
/**
 * @covers SVG11.9.2.07, SVG11.9.2.08
 */
@Test
fun `rect rx auto mirrors ry and vice versa`() { ... }
```

An inline `// covers: SVG11.9.7.01` is also recognized (useful for data-driven
tests that loop over fixtures). Markers may live in any module's test source set
(`commonTest`, `jvmTest`, …). The markers in the test sources are canonical; the
catalog does not hand-maintain a reverse index.
Every id must exist in a catalog; unknown ids fail the check.

## Adding / graduating requirements

1. Ingest a chapter: run the ingester (below) to seed
   `svg11/ch<NN>-<slug>.toml` with every normative statement as backlog.
2. Triage: set the true `status` per requirement; add `notes` for any
   divergence or exclusion.
3. Cover it: when a requirement is `implemented`, add a `@covers` test (or
   discover the existing test and tag it) in the same change, then run `./gradlew check`.

For a deliberate divergence, including one following SVG2, use `partial` with
notes explaining it; do not mark it as covered, since a marked backlog
requirement is flagged for graduation. Do not lower a status to dodge a coverage
failure: write the test. Do not catalog statements that are not normative.

When the checker fails, its assertion names uncovered requirements, unknown
markers, marked backlog requirements or exclusions missing notes.

## Ingestion

`docs/conformance/tools/ingest-svg11.main.kts` fetches each chapter from `_index.toml`, extracts
normative sentences (uppercase RFC-2119 keywords + "… is an error" statements),
and writes/updates the chapter catalog. It is **idempotent**: an existing id
whose text is unchanged is left untouched (your curated `status`/`notes`
survive); changed text is flagged `needs_review`; a statement that vanished from
the spec is flagged `stale` rather than deleted. Do not hand-edit `text` to fix
drift; re-run the ingester. It is never part of `check` (it needs the network and
is non-deterministic) — run it by hand:

```sh
kotlin docs/conformance/tools/ingest-svg11.main.kts 9   # ingest chapter 9
```
