# Checkpoint P4.3 — parser, XML pull, CSS cascade, writer: design

Recorded 2026-12-23 on top of `d64e7ff3`, against the baseline `7ed9e393`.
Revision 2 applies the maintainer's D1 ruling. Revision 3 records D4 (B with an adapter
segment), D5 and D6, and the S2 package assignment. No code changes yet. This note lists what
the move covers, the tests that pin its behaviour, the slices and the open
choices.

**Public API.** The ruling can be carried out without changing it. Every
moved declaration is `internal`; `VektorParser` and `writeSvg` keep their
packages and signatures and change only imports.

Scope:

- `vektor-parser`: the public `VektorParser` (stays where it is) and the
  non-role package `parser.internal` (44 files, 11,265 lines).
- `vektor-core`: the public `writeSvg` (stays where it is) and the non-role
  package `core.writer.internal` (11 files, 1,547 lines).

## Inventory

On `d64e7ff3`, `:vektor-konsist:finalGateTest` fails, as it is meant to, with
194 declarations and 7 packages: `core.geometry.internal`, `core.internal`,
`core.paint.internal`, `core.path.internal`, `core.writer.internal`,
`parser.internal`, `render.internal`. None of the 194 declarations is in
P4.3's area (they are compose, render, the core style/paint/path model and
core `geometry/Length.kt:7`). P4.3's share: 0 declarations, 2 packages.
`core.internal` (`SvgVocabulary.kt`) is out of scope. All 241 top-level
declarations below are `internal`; there is no `expect`/`actual` in either
package.

### Classification of `parser.internal`

The test applied: does the code take XML or text (or text-derived values
such as raw attribute maps and CSS declaration strings), or does it take and
return core model types only? Each file was read for its inputs and outputs.

| Class | Files | Grounding | Goes to |
|---|---|---|---|
| Parsing: XML layer (2) | `XmlPull.kt`, `CharCursor.kt` | `XmlPull` :59 tokenizes a `String`, `XmlEvent` :34, `XmlAttr` :37; `CharCursor` :18 | inbound |
| Parsing: parse state, source map, names (4) | `ParseContext.kt`, `SourceMap.kt`, `ViewportAttrs.kt`, `MarkupNames.kt` | `ParseContext` :82 owns `XmlPull` :95 and the per-document captures :122–172; `sourceLocFor` :13; `readViewBoxAttr` :18 reads `ctx`; markup constants :3–12 | inbound |
| Parsing: dispatch and handlers (15) | `ElementHandlers.kt`, `ContainerHandlers.kt`, `ShapeHandlers.kt`, `TextHandlers.kt`, `DefinitionalHandlers.kt`, `GradientPatternHandlers.kt`, `ReferenceHandlers.kt`, `MetadataHandlers.kt`, `FilterHandlers.kt`, `FilterColorHandlers.kt`, `FilterCompositingHandlers.kt`, `FilterConvolveHandlers.kt`, `FilterLightingHandlers.kt`, `FilterSourceHandlers.kt`, `FilterSpatialHandlers.kt` | every entry takes `ParseContext` and reads pull events: `elementHandlers` :78, `parseSvg` :197, `parseNestedSvg` :57 (nested `<svg>` lowering happens while reading), `parseFilter` :28, `filterPrimitiveHandlers` :121 | inbound |
| Parsing: value coercion (13) | the ten `*Coercion.kt` files (`NumberCoercion.kt`, `PaintCoercion.kt`, …), `PathDataParser.kt`, `TransformParser.kt`, `TransformOriginParser.kt` | all `(raw: String) → T?`: e.g. `parseSvgNumber` :71, `parseSvgPaint` :76, `parseSvgPathData` :55, `parseSvgTransform` :34. `BasicShapeCoercion.kt` is text too: `parseSvgBasicShapeClip(raw: String)` :59 | inbound |
| Parsing: CSS (6) | `CssStyleSheet.kt`, `CssSelectorModel.kt`, `CssCascade.kt`, `CssFilterFunctions.kt`, `StyleAttributeReader.kt`, `StyleParser.kt` | `parseStyleSheet` :40; selectors match raw attribute strings (`ElementMatchKey.rawAttributes` :183, `matchesValue` :294); `matchAndMerge` :234 coerces declaration strings through `StyleAttributeReader` :26 | inbound |
| Model manipulation (1) | `ConditionalProcessing.kt` | `applyConditionalProcessing` :61 takes and returns `SvgSvg`; its only other inputs are `ctx.conditionalAttrs` (`Map<NodeId, ConditionalProcessing>`, core type, `ParseContext.kt:156`), `ctx.switchGroups` (`Set<NodeId>`, :172) and `ctx.systemLanguages` (:93), read at :69–70, :143–144, :185–186, :256. `evaluateConditional` :302 and `SUPPORTED_SVG_FEATURES` :387 are pure | domain |
| Mixed (3) | `SvgParser.kt` | parsing: `SvgParser` :66 (pull at :104, :133), `collectCascadeUpdates` :435 and `collectStylableUpdates` :506 (call `matchAndMerge` :518, `parseSvgTransform` :528), `SvgParserFactory` :572. Model: the apply loop in `applyCssCascade` :209–227, `applyGeometryCascadeUpdate` :233 to `applyLineGeometryToDoc` (ends :421), `NodeCascadeUpdate` :544–565 (typed `Style`, `Affine`, `GeometryUpdate` in, `SvgDocument` out) | split: S3 |
| | `DataAttributes.kt` | parsing: `readDataAttributes` :22 reads pull attributes. Model: `applyDataAttributes` :46 takes `SvgSvg` and `ctx.dataAttrs` (:50–55), returns `SvgSvg` | split: S3 |
| | `CssNodeLevelProperties.kt` | parsing: `CascadeResult` :33 (`transform: String`), `coerceGeometryUpdates` :132 (`Map<String, String>` in), `NODE_LEVEL_CSS_PROPERTIES` :199. The typed `GeometryUpdate` :55 is the input of the model pass above | type to domain: S3 |

Counts: 40 parsing, 1 model manipulation, 3 mixed. `di/ParserKoin.kt` is
already a role package.

**Where parsing goes, by ADR-0035.** Inbound: the caller hands text to
`VektorParser`, the inbound facade (§4), which hands it to the parser; the
parser turns it into core model types and calls the domain passes. Outbound
is ruled out: it holds "implementations of the ports `domain` declares" (§1), and
no domain code needs text read for it. Target: `parser.internal.inbound`.

**May inbound build core model types?** Yes. ADR-0035 §2 restricts only
`domain` ("`domain` depends only on the area's own domain and on core model
types") and adapters among themselves ("An adapter never imports a peer
adapter, inbound or outbound."). Nothing limits what else inbound names, and
Konsist agrees: `EdgeChecks.kt:291–300` flags only `di` and a peer adapter
under another prefix.

### S2 package assignment (D4 B with an adapter segment)

Every one of the 44 files goes to exactly one package. Prefix
`com.parsleyj.vektor.parser.internal.inbound.svg`; the five packages are
one adapter for K-19 (prefix `...inbound.svg`), so they may import each
other. Imports between the groups do not constrain the assignment; it
follows the kind of input each file reads. S3 later moves the model-only
code (`ConditionalProcessing.kt`, the apply half of `SvgParser.kt`,
`applyDataAttributes`) to `parser.internal.domain`.

| Package | Files | Reason |
|---|---|---|
| `svg.xml` (3) | `XmlPull.kt`, `CharCursor.kt`, `SourceMap.kt` | The XML layer: tokenizing the document string, the character cursor under it, and mapping pull positions to source locations. |
| `svg.css` (7) | `CssStyleSheet.kt`, `CssSelectorModel.kt`, `CssCascade.kt`, `CssFilterFunctions.kt`, `StyleAttributeReader.kt`, `StyleParser.kt`, `CssNodeLevelProperties.kt` | CSS text: style sheets, selectors and matching, the cascade, filter-function desugaring, `style` attribute declarations (`StyleAttributeReader`, and `StyleParser`, which splits the raw `style` value), and node-level CSS properties coerced from declaration strings. |
| `svg.handlers` (17) | `ElementHandlers.kt`, `ContainerHandlers.kt`, `ShapeHandlers.kt`, `TextHandlers.kt`, `DefinitionalHandlers.kt`, `GradientPatternHandlers.kt`, `ReferenceHandlers.kt`, `MetadataHandlers.kt`, `FilterHandlers.kt`, `FilterColorHandlers.kt`, `FilterCompositingHandlers.kt`, `FilterConvolveHandlers.kt`, `FilterLightingHandlers.kt`, `FilterSourceHandlers.kt`, `FilterSpatialHandlers.kt`, `ParseContext.kt`, `ViewportAttrs.kt` | Element dispatch and handlers: each takes `ParseContext` and reads pull events; `ParseContext` is the per-document parse state they share; `ViewportAttrs` reads viewport attributes through `ctx`. |
| `svg.coercion` (14) | `BasicShapeCoercion.kt`, `ClipCoercion.kt`, `FontCoercion.kt`, `GeometryCoercion.kt`, `MaskMarkerCoercion.kt`, `NumberCoercion.kt`, `PaintCoercion.kt`, `RenderingCoercion.kt`, `StrokeCoercion.kt`, `TextCoercion.kt`, `PathDataParser.kt`, `TransformParser.kt`, `TransformOriginParser.kt`, `MarkupNames.kt` | Value coercion: `(raw: String) → T?` functions for attribute and property values, path data and transforms; `MarkupNames` holds the markup constants they and the handlers share. |
| `svg` root (3) | `SvgParser.kt`, `DataAttributes.kt`, `ConditionalProcessing.kt` | Outside the four groups: the pipeline entry and cascade application, data-attribute reading and application, conditional pruning. Their model halves move to `parser.internal.domain` in S3. |

Counts: 3 + 7 + 17 + 14 + 3 = 44. `di/ParserKoin.kt` stays in
`parser.internal.di`.

### What stays in the domain of `vektor-parser`

`parser.internal.domain` is created and holds three files:
`ConditionalProcessing.kt` (whole, 424 lines), the cascade application split
out of `SvgParser.kt` with `NodeCascadeUpdate` and `GeometryUpdate` (about
230 lines), and `applyDataAttributes` (about 17 lines). It is not empty, so
the package count is unaffected by the question; the final gate counts only
packages outside roles, and `parser.internal` itself becomes empty.

### Writer

`core.writer.internal` (11 files): `Xml.kt` (`XmlNode` :13, `WriteScope` :28,
`serialize` :56, escaping :164–175), `NodeWriting.kt` (`rootElement` :36,
`writeNode` :63), `Formatting.kt`, `DefsWriting.kt`, `MarkupNames.kt`,
`ShapeWriting.kt`, `StyleWriting.kt`, `TextWriting.kt`, `NestedSvgWriting.kt`,
`Angles.kt`, `Colors.kt`. Core model in, `String` out. Its only caller is
`core/SvgWriter.kt:4–6` (`writeSvg` :34–38). It imports
`core.internal.CURRENT_COLOR_KEYWORD` and `FRAGMENT_PREFIX`, a non-role
package any role may name. Placement is D5.

## Dependency direction after the move

| # | Edge that would point the wrong way | Fix |
|---|---|---|
| W1 | domain `applyConditionalProcessing` takes `ctx: ParseContext` (inbound) | Take `conditionals: Map<NodeId, ConditionalProcessing>`, `switchGroups: Set<NodeId>`, `systemLanguages: List<String>` instead; the body uses nothing else of `ctx` (lines above). One caller, `SvgParser.kt:128`. Tests call only `evaluateConditional` and `SUPPORTED_SVG_FEATURES`, which are unchanged. |
| W2 | domain `applyDataAttributes` takes `ctx` | Take `dataAttrs: Map<NodeId, ImmutableMap<String, String>>`. One caller, `SvgParser.kt:118`. |
| W3 | domain cascade application needs `GeometryUpdate`, declared in inbound `CssNodeLevelProperties.kt:55` | Move the type to domain; inbound (`CssNodeLevelProperties`, `CssCascade`, `SvgParser`) imports it from domain, which is the allowed direction. |
| W4 | core `model/ConditionalProcessing.kt:14` KDoc links `parser.internal.evaluateConditional` | Text only, cross-module; rewrite the FQN to `parser.internal.domain`. |

No edge needs a port: the domain passes are called by inbound, never the
reverse, and nothing calls outbound. `di/ParserKoin.kt` importing inbound is
allowed (`di` may import anything). `VektorParser` importing inbound
(`SvgParserFactory`, `DEFAULT_SYSTEM_LANGUAGE`) is a facade import, outside
the role check.

Question for the ADR wording, not for Konsist: the domain passes import
`com.parsleyj.vektor.Build`, `set` and `remove` from vektor-build, the
model's public edit API. §2 says domain depends "only on the area's own
domain and on core model types". Konsist passes them (not a platform
prefix, `EdgeChecks.kt:69–82`). This is the first domain package to name
vektor-build; the ADR edit below covers it.

## Rows and documents that name these files

| Source | Rows | Effect |
|---|---|---|
| K-07 `ReadabilityChecks.kt:48` | `CORE_WRITER_PATH`, used by :50–52, :190, :205, :228–231, :277, :298, :306 | Point it at the D5 package in S1; every row follows. |
| K-07 `ParserLiteralSites.kt:18–19` | `PARSER_INTERNAL_PATH`; `parserFile()` :327–338 accepts a path only directly under that prefix and returns the bare file name. Rows key on file names: `attributeFiles` :23–41, `decodingFiles` :46–65, `CssNodeLevelProperties/...` :77, :247, :252, `ConditionalProcessing/SUPPORTED_SVG_FEATURES` :262, `XmlPull/NAMED_ENTITIES` :243, `SvgParser` :301, :311 | **Delicate.** S2: the constant becomes `.../parser/internal/inbound/svg`; `parserFile()` accepts that root and its subdirectories and returns the path relative to it without `.kt` (`xml/XmlPull`, `SvgParser`), unambiguous by construction; every row is rewritten to those keys, and a Konsist check fails when a row's key names no existing file. S3 adds the domain directory for the rows of the files it moves (`ConditionalProcessing/SUPPORTED_SVG_FEATURES`). If the constant is left behind, every exemption is dropped. Change in the same commit as the files. |
| `TalkativeCodeTest.kt:434, 475, 494, 515, 534` | fixtures built from the two constants | Follow; the fixtures at :494, :515, :534 name inbound files. |
| Detekt `config/detekt/baseline.xml:85, 87` | `TooManyFunctions` on `ConditionalProcessing.kt` and `CssFilterFunctions.kt`, keyed on package FQN | Rewrite to `...parser.internal.inbound.svg.ConditionalProcessing.kt` and `...parser.internal.inbound.svg.css.CssFilterFunctions.kt` in S2; row 85 follows the file to `parser.internal.domain` in S3. Other rows key on file name and signature; the writer has none. |
| `edges.tsv`, `StructureChecks.kt:28–34`, `BoundaryChecks.kt:54–60` | module level or other areas | Unaffected. |
| Conformance | markers found by walking test sources (`CoverageScanner.kt:107–125`) | Unaffected. |

Living docs to update with the moves: `ARCHITECTURE.md:80, 276–278`,
`docs/adding-a-feature.md:25, 32, 77`, `docs/adr/0027-svg-writer.md:62`.

### ADR-0035 and ownership-map edits

- Done in S1: §1 inbound covers code that reads or writes the caller's text
  format; parsing or serializing a text format is not domain work; §2 "A port
  is declared by the domain that calls it." (D6).
- S2: §1 names the parser as the example of an adapter segment with
  subpackages (`parser.internal.inbound.svg` and its four groups are one
  adapter).
- S3: ADR-0035 §2, "core model types" becomes "core model types and
  the model's public edit API (`vektor-build`)". It is needed only once a
  domain package names vektor-build, which S3 creates.
- S2: ADR-0035 §4: `VektorParser` hands caller text to its inbound
  parser rather than calling a use case directly.
- S2: ownership map row O3: owner packages become `parser.internal.inbound.svg`
  (XML pull, handlers, coercion, CSS text and matching, the pipeline) and,
  from S3, `parser.internal.domain` (conditional pruning, cascade and
  data-attribute application), writer in `core.writer.internal.inbound`;
  drop "XML cursor outward" and the outbound adapter.
- S2: ownership map row P2: "Target outbound adapter" becomes "Target
  inbound".

## Hot paths

- **Parse.** `VektorParser.parse` → `SvgParser.parse` (`SvgParser.kt:102–130`):
  first start tag → root check → data attributes → `parseSvg` →
  `applyDataAttributes` → `applyCssCascade` (skipped under `CssPolicy.None`)
  → `applyConditionalProcessing` → `finalize`. The per-char loop is in
  `XmlPull`; `ctx.pull.` is called about 140 times across 18 files. All of it
  stays in one adapter (`inbound.svg`); the subpackages change only
  package names, and `internal` is module-wide.
- **Write.** `writeSvg` → `rootElement` → `serialize` (`Xml.kt:56`).
- **Boundaries.** No `expect`, no `inline fun`, no `value class` in either
  package; every move stays inside one module and `internal` is module-wide.
  The S3 splits replace a private call with an internal one across files; the
  JIT sees the same shape.

## Tests and gaps

| What is pinned | Where |
|---|---|
| Handler table, unknown policy, nested `<svg>`, issue location | `parser/internal/ParseDispatchTest.kt:27, :122, :153` |
| Source map, style-property linkage | `SourceMapTest`, `StylePropertyLinkageTest` |
| Cascade, pruning, `<switch>` collapse | `CssCascadeStagesTest`, `ConditionalPruneTest`, `SwitchCollapseTest`, `ConditionalEvaluatorTest`, `ParseTest` |
| DI wiring | `ParserBindingTest`, `ParserModuleGraphTest` |
| Coercion units | 30 parser test files import `parser.internal.*` |
| Writer text | `SvgWriterTest` (13), `jvmTest/SvgWriterWellFormedTest` (8) |
| Corpus round trip | `jvmTest/SvgWriterCorpusRoundTripTest.kt`, `ROUND_TRIP_FLOOR = 900` (:11, :47) |
| Issue traces, public API | replay `DocumentCases.kt:128–134`, `recordParse` :205–220 |

Gap closed by S0: the corpus test skips throwing parses (:33) and files with
writer issues (:35–37) and compares structure, not text, at any count ≥ 900;
replay's `mixed.svg` is the only trace through `applyCssCascade`. S0 adds a
replay case over the whole resvg suite (issues in order, element count,
`writeSvg` hash, writer issues, and the three file counts). It is being
implemented separately.

**Pre-move recording (D2 dependency).** Every D2 option can record the
pre-move output from the untouched candidate `d64e7ff3` (code identical to
`800adbb5`, which adds only this note):

- A, replay case: yes. `replay.sh` builds the harness from the running tree
  against `-PvektorRoot=<root>` (`replay.sh:100`) and records from a clean
  checkout of that root's HEAD (:125). Compare with `d64e7ff3` passed as the
  expected baseline, since `DEFAULT_BASELINE` is `7ed9e393` (:48).
- B, JVM test with a digest: yes, if it uses only `VektorParser` and
  `writeSvg`; it then runs on a `d64e7ff3` checkout to produce the digest.
- C, exact floor: yes; run the existing corpus test on `d64e7ff3` and read
  the count.

So the moves need not wait for S0; S0 compares against `d64e7ff3` when it
lands, and no move merges before that comparison passes. All need the resvg
submodule (Open).

## Slices

| # | Slice | Kind | What moves where | Rows touched | Final gate after (decl. / pkg.) | Rollback seam |
|---|---|---|---|---|---|---|
| S0 | Characterization | delicate (test design) | Replay corpus case (D2 A), done separately. Main sources unchanged. | none | 194 / 7 | Test-only commit |
| S1 | Writer | mechanical | **Done and merged.** All 11 files of `core.writer.internal` → `core.writer.internal.inbound` (D5), same names and bodies; shared ADR-0035 wording. | `CORE_WRITER_PATH` | 194 / 6 | Revert one commit |
| S2 | Parser move | delicate (silent exemption loss, size) | All 44 files → `parser.internal.inbound.svg` and its four subpackages per "S2 package assignment", bodies unchanged (`ConditionalProcessing.kt` included; S3 moves it to domain). The test files in package `parser.internal` move to the package of what they test; the other parser tests re-import. `VektorParser.kt`, `ParserKoin.kt`, W4, living docs, ADR-0035 and ownership-map edits above. | `PARSER_INTERNAL_PATH` → `inbound/svg`, rows keyed on `dir/File`, row-existence check; Detekt rows 85, 87 | 194 / 5 | Revert one commit; code, constant and baseline rows change together |
| S3 | Domain extraction | delicate (body extraction, signatures) | **Done.** `ConditionalProcessing.kt` → `parser.internal.domain` with W1; `ConditionalEvaluatorTest` imports domain. Out of inbound `SvgParser.kt`: the apply loop, the geometry appliers and `NodeCascadeUpdate` → domain `CascadeApplication.kt` as `applyCascadeUpdates(root, updates)`; `GeometryUpdate` (W3) → the same file. `applyDataAttributes` → domain `DataAttributeApplication.kt` with W2. Inbound keeps `applyCssCascade` (collect, then call domain) and `readDataAttributes`. | `parserFile()` also accepts the domain directory, so the `ConditionalProcessing` row matches there; Detekt row 85 follows the file (check K-07 count) | 194 / 5 | Revert one commit |

S3 evidence: the moved declarations differ from their originals (indentation
ignored) only by the W1 and W2 parameters, `NodeCascadeUpdate` going from
private to internal, and KDoc links that named the old location. W1 threads
the three values through the private walkers, so the `collectRemovals`
dispatcher is gone (it would exceed `LongParameterList`); its two callers pick
the walker directly. A parse allocates what it did before. The domain imports nothing from
inbound or di. K-07 stays at 671 exempted sites and 0 findings, Detekt row 85
follows the file, the final gate reads 194 / 5, and replay passes.

S1 is done. S3 follows S2. S2 stays one commit: a partial
move would leave `parser.internal` open and `parserFile()` half changed.
S2 stays a pure rename. S3 is separate because it is the only slice that edits bodies or signatures; its review is
a diff of moved lines.

### Final-gate progression

From 194 / 7 on `d64e7ff3`: S0 → 194 / 7, S1 → 194 / 6 (done), S2 →
194 / 5, S3 → 194 / 5. S2 empties `parser.internal`; its new packages sit
under `inbound`, which the final gate counts as inside the roles
(`isOutsideRolePackages`, `EdgeChecks.kt`: any package whose `internal`
segment is followed by a role segment). S3 adds `parser.internal.domain`,
also a role package, so the count stays 5. New role packages:
`parser.internal.inbound.svg` and its four subpackages,
`parser.internal.domain` and `core.writer.internal.inbound`. Left after P4.3:
`core.geometry.internal`, `core.internal`, `core.paint.internal`,
`core.path.internal`, `render.internal`.

### Per-slice evidence

| Group | Checks |
|---|---|
| API and Konsist | `apiCheck` with no `.api` diff; `:vektor-konsist:test` (role rules with no new finding, K-07 with the same exemption count, no new baseline rows); `:vektor-conformance:test` |
| JVM tests | `:vektor-core:jvmTest`; `:vektor-build:jvmTest`; `:vektor-parser:jvmTest` (corpus round trip, `SvgWriterTest`, `ParseDispatchTest`, `CssCascadeStagesTest`, `ConditionalPruneTest`). Needs the resvg submodule. |
| Render | `:vektor-render:jvmTest`, then `*TextLayoutTest`, `*TextPathPlacementTest`, `*FontResolverRenderTest` |
| Slot set | Not needed: no slice touches projection or splice code. Run it once with F. |
| Platform compiles | JVM, Android, iOS simulator arm64, JS, Wasm for core and parser |
| Formatting | `spotlessCheck` |
| Replay | `replay.sh compare` (with the S0 case, expected baseline `d64e7ff3`) after S1, S2 and S3 |
| Gate and performance | The final-gate count. `perf.sh` (16 workloads, ABBA) after S3, reading `parse/synthetic-100` and `raster/nested-images`. The D3 microbenchmark before S1 and after S3. |
| Last slice | `./gradlew check -Pcomposition` |

## Performance

`parse/synthetic-100` (`verification/consumers/perf/.../Workloads.kt:45,
:122`, `parseOp` :194) exercises `XmlPull`, dispatch, coercion and
`finalize`, but has no `<style>`, so `applyCssCascade` returns early.
`raster/nested-images` (:50, :139) probably parses nested SVG assets per op
(Open). No frozen workload calls `writeSvg`. D3 A adds two non-gating
microbenchmark cases (parse with a `<style>` block; `writeSvg` of the parsed
document), implemented separately. A regression on the first alone points
at S2 or S3's cascade code; on the second, at S1.

## Decisions for the maintainer

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Where parsing lives | **Decided by the maintainer:** none of the earlier A/B/C. Parsing is not a domain responsibility: all parsing (XML layer and SVG element handlers) moves out of the domain; the domain keeps only the library's own object model and manipulates that. Start the move. | Carried out as `parser.internal.inbound` (parsing) and `parser.internal.domain` (model passes), above. |
| D2 | Form of S0 | A: a replay corpus case as in the gap above, compared with `replay.sh compare`. It builds against both layouts and records every file. B: a JVM test with a checked-in digest of the same data. It is easier to run, but any intentional parser change must rewrite the digest. C: only raise `ROUND_TRIP_FLOOR` to today's exact count. | Decided: A. |
| D3 | Perf coverage | A: extend the non-gating microbenchmark with the two cases above, plus `perf.sh` as listed. B: add gated `parse/style-*` and `write/*` workloads. That reopens the frozen 16-workload policy and needs a new pilot. C: `perf.sh` only. | Decided: A. |
| D4 | Shape inside `parser.internal.inbound` (re-framed for D1) | A: flat, one package with today's 43 file names. `parserFile()` takes the two role prefixes, each flat; every file-name row stays; no new imports inside inbound (same package). B: four subpackages for the XML layer (`XmlPull`, `CharCursor`, `SourceMap`), CSS (six CSS files, `CssNodeLevelProperties`), handlers (15 handler files, `ParseContext`, `ViewportAttrs`) and coercion (13 coercion files, `MarkupNames`). Directly under `inbound` (`inbound.xml`, …) Konsist does **not** allow it: K-19 reads the first segment after the role as the adapter's name (`EdgeChecks.kt:66`, `rolePattern`), so `inbound.xml`, `inbound.css`, `inbound.handlers`, `inbound.coercion` and the bare `inbound` root would be five adapters, and `rolePackageImports` reports every import between them as `adapter-imports-adapter` (`EdgeChecks.kt:296`; the fixture at `TalkativeCodeTest.kt:839` pins `inbound.gesture` → `inbound.keyboard` as a finding). The groups call each other (handlers read `XmlPull` and call coercion; CSS calls coercion; `SvgParser` calls handlers and CSS), so that layout cannot pass. Under one adapter segment, `inbound.svg.{xml,css,handlers,coercion}`, all five packages share the prefix `...inbound.svg` and are one adapter. Either way `parserFile()` must accept subdirectories and key rows on `dir/File`; most files gain imports. | **Decided: B with an adapter segment: `parser.internal.inbound.svg.{xml,css,handlers,coercion}`**, root files in `parser.internal.inbound.svg`; K-19 unchanged. Assignment in "S2 package assignment" above. |
| D5 | Where the writer lives (not named by the ruling) | A: `core.writer.internal.domain`, as revision 1 proposed: a pure function of the model. It contradicts the principle behind D1 (text format work is not domain). B: `core.writer.internal.inbound`, the mirror of the parser: `writeSvg` is the caller-facing entry and the writer turns the caller's document into the caller's text. Needs the ADR-0035 §1 wording above. C: `core.writer.internal.outbound` behind a `DocumentSerializer` port in a core domain package. Outbound is for ports domain declares and uses (§1); no domain code calls the writer, so the port would have one implementation and no domain consumer, and string building is not I/O. D: move the writer to vektor-parser beside the parser. `writeSvg` is core public API, so this changes the public surface; excluded. | Decided: B. It applies D1's rule to the other direction of the same format, needs no port, and shares S2's ADR edit. A, B and C cost the same in S1 (a rename and `CORE_WRITER_PATH`). |
| D6 | Whether core declares a parser port | A: no port in core; render keeps `NestedSvgParser`, and ADR-0035 §2 gains "A port is declared by the domain that calls it." B: a parser port in core. See `p4-3-domain-study.md`. | Decided: A. |

## Open

| Item | Status |
|---|---|
| The resvg-suite submodule is not initialized in a fresh worktree (`git submodule status` prints `-d8e06433… vektor-render/test-resources/resvg-suite`). The corpus test and S0 need it: `git submodule update --init vektor-render/test-resources/resvg-suite` in slice worktrees. | Reproduced |
| `SvgWriterCorpusRoundTripTest` hides coverage drops (:33, :35–37, floor ≥ 900) | Suspected weakness; S0 records it |
| `raster/nested-images` parses its nested SVG assets on each op through `VektorNestedSvgParser` | Suspected; unverified |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |

## Outcome

All four slices landed. S1 and S2 are pure package moves; S3 is the only
slice that changed bodies or signatures, as planned. `apiCheck` was clean at
every slice, so the public API is unchanged.

| Slice | Final gate | Notes |
|---|---|---|
| S0 | 194 / 7 | Replay corpus case over the resvg suite (issues in order, `writeSvg` hash, counts); oracle regenerated at `7ed9e393` |
| S1 | 194 / 6 | Writer → `core.writer.internal.inbound`; ADR-0035 wording on text formats and on who declares a port |
| S2 | 194 / 5 | 44 parser files → `parser.internal.inbound.svg` and its four subpackages; K-07 rows keyed on `dir/File` with a row-existence check (671 exempted sites, 0 findings, before and after); detekt rows 85 and 87 rewritten |
| S3 | 194 / 5 | Model passes → `parser.internal.domain` (see "S3 evidence"); detekt row 85 follows the file |

Every slice passed gate 1 (final gate excepted), the platform compiles,
`spotlessCheck` and replay. S2 and S3 also passed both negative controls.
Gate 1's unqualified `detekt` runs every module's `detekt`, which the
convention plugin hangs `detektMainJvm` and `detektMainAndroid` off, so the
full-analysis rules (`LongParameterList` and the rest of
`detekt-analysis.yml`) ran at every slice. The merged result
passes replay and both negative controls. `check -Pcomposition`, run per
module, fails only on the known JS browser tests (compose 106 of 172, samples
9 of 108, the same as after P4.2); JVM, iOS and Wasm tests pass.

S3 first kept W1's three values in a small holder class. `perf.sh` flagged a
deterministic +24 bytes per parse on `parse/synthetic-100`, so the walkers
take the values as parameters instead, and the `collectRemovals` dispatcher
went to stay within `LongParameterList`.

Performance, JVM, against the pre-move candidate `d64e7ff3`:

- `perf.sh` after S3: all 16 workloads PASS. `parse/synthetic-100` time
  x0.99, alloc x1.0000; `raster/nested-images` time x1.01, alloc x1.00.
- Microbenchmark (D3) medians: `parse-style` 298.0 µs against 298.1 µs,
  `write` 94.1 µs against 97.5 µs; the six edit cases within noise.
