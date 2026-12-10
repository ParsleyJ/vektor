# Conformance Traceability

How to keep the SVG 1.1 requirement → test mapping honest when you add or change tests.

## What it is

`docs/conformance/svg11/*.toml` catalogs the normative statements of **SVG 1.1
(Second Edition)**, one file per chapter. `ConformanceTraceabilityTest` in
`:vektor-conformance` runs under `./gradlew check` and enforces the mapping. Full
policy lives in `docs/conformance/README.md`; the decision in **ADR-0023**.

## When you write or touch a test

If a test verifies a specific SVG 1.1 normative statement, mark it:

```kotlin
/** @covers SVG11.9.2.09 */
@Test
fun `sharp rect projects to a 4-corner closed path`() { ... }
```

- Multiple ids: `@covers SVG11.9.2.07, SVG11.9.2.08`.
- Data-driven / fixture-loop tests: inline `// covers: SVG11.9.7.01`.
- The id must exist in a catalog file, or the build fails with "unknown id".

## When you implement a new feature

1. Find (or ingest) the relevant chapter catalog.
2. Set the requirement's `status` to `implemented` **and** add a `@covers` test
   in the same change — an `implemented` requirement with no test fails `check`.
3. If VeKTor deliberately diverges from SVG 1.1 (often following SVG2), set
   `status = "partial"` with a `notes` explaining the divergence — do **not**
   add a marker (a marked backlog requirement is flagged for graduation).

## When the checker fails

Read the assertion message — it names each uncovered requirement, dangling
marker, backlog-with-a-marker (graduate it), or exclusion missing `notes`.

## Don't

- Don't lower a requirement's status to dodge a coverage failure — write the test.
- Don't hand-edit `text` to fix drift; re-run the ingester (`docs/conformance/tools/ingest-svg11.main.kts`).
- Don't add a catalog entry for a statement that isn't normative.
