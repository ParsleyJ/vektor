# Checkpoint P4.3 — parser, XML pull, CSS cascade, writer: design

Recorded 2026-12-23 on top of `d64e7ff3`, against the baseline `7ed9e393`. No
code changes yet. This note lists what the move covers, the tests that pin
its behaviour, the slices and the open choices.

Scope:

- `vektor-parser`: the public `VektorParser` (stays where it is) and the
  non-role package `parser.internal` (44 files, 11,362 lines). That package
  holds `SvgParser`, the XML pull tokenizer `XmlPull`, the CSS stylesheet,
  selector and cascade code, conditional processing, element handlers and
  attribute coercion.
- `vektor-core`: the public `writeSvg` (stays where it is) and the non-role
  package `core.writer.internal` (11 files, 1,547 lines).

## Inventory

On `d64e7ff3`, `:vektor-konsist:finalGateTest` fails, as it is meant to, with
194 declarations and 7 packages: `core.geometry.internal`, `core.internal`,
`core.paint.internal`, `core.path.internal`, `core.writer.internal`,
`parser.internal`, `render.internal`.

None of the 194 declarations is in P4.3's area. They are compose, render, the
core style/paint/path model, and core `geometry/Length.kt:7` (`PERCENT_SCALE`).
Everything in this area already sits inside an `*.internal` package, so it
counts only toward the second check. P4.3's share: 0 declarations,
2 packages (`core.writer.internal`, `parser.internal`). `core.internal` holds
only `SvgVocabulary.kt` next to existing `di`/`domain`/`outbound`
subpackages; it is out of scope.

All 241 top-level declarations below are `internal`. There is no
`expect`/`actual` in either package: `vektor-parser` has only `commonMain`,
`commonTest` and `jvmTest`, and the writer lives in core `commonMain` only.

| Group | File (package `parser.internal` unless noted) | Declarations | Proposed role | Why |
|---|---|---|---|---|
| Entry and pipeline | `SvgParser.kt` | `SvgParser` :66, `applyCssCascade` :180, `SvgParserFactory` :572 | domain | Pure: String in, `ParseResult` out. Stage order in `parse` :102–130. |
| XML pull | `XmlPull.kt`, `CharCursor.kt` | `XmlEvent` :34, `XmlAttr` :37, `XmlPull` :59; `CharCursor` :18 | domain (D1) | In-memory tokenizer over a `String`, with its own entity budget. No I/O and no platform type. |
| Parse state | `ParseContext.kt`, `SourceMap.kt` | `ViewportAxis` :29, `StylableAttrs` :49, `MatchInfo` :64, `ParseContext` :82; `sourceLocFor` :13 | domain | Per-document state; `ParseContext.kt:95` owns `val pull: XmlPull = XmlPull(xml)`. |
| CSS | `CssStyleSheet.kt`, `CssSelectorModel.kt`, `CssCascade.kt`, `CssNodeLevelProperties.kt`, `CssFilterFunctions.kt`, `StyleAttributeReader.kt`, `StyleParser.kt` | `parseStyleSheet` :40, `stripStyleAttributeComments` :145; 18 selector-model types; `matchAndMerge` :234; 5; `parseCssFilterFunctions` :53; 3; 2 | domain | Selector precedence and merge rules. |
| Conditional processing | `ConditionalProcessing.kt` | `applyConditionalProcessing` :61, `evaluateConditional` :302, `SUPPORTED_SVG_FEATURES` :387 | domain | Pure pruning over the built tree. |
| Element dispatch | `ElementHandlers.kt` and the `*Handlers.kt` siblings (`FilterHandlers.kt` 9, Filter*, Container, GradientPattern, Metadata, Reference, Text, …) | `ElementHandler` :26, `elementHandlersList` :44, `elementHandlers` :78 | domain (D1 C) | They turn pull events into model nodes. They are rules, not caller adapters. |
| Coercion and names | `NumberCoercion.kt` (18, its own `PERCENT_SCALE` :45), `PaintCoercion.kt` (11), `MarkupNames.kt` (10, `DEFAULT_SYSTEM_LANGUAGE` :11), the other `*Coercion.kt`, `PathDataParser.kt`, `TransformParser.kt`, `TransformOriginParser.kt`, `DataAttributes.kt` | about 150 | domain | String → typed value. |
| Wiring | `parser/internal/di/ParserKoin.kt` | `parserModule`, `ParserKoin` | di (already) | Only its imports :3–4 change. |
| Writer | `core/writer/internal/` (package `core.writer.internal`): `Xml.kt` (7), `Formatting.kt` (10), `NodeWriting.kt` (4), `DefsWriting.kt` (6), `MarkupNames.kt` (6), `ShapeWriting.kt` (5), `Angles`, `Colors`, `NestedSvgWriting`, `StyleWriting`, `TextWriting` (1 each) | `XmlAttribute` :7, `XmlNode` :13, `WriteScope` :28, `serialize` :56, `escapeText` :164, `escapeAttribute` :167, `attr` :175 (Xml.kt); `rootElement` :36, `writeNode` :63, `children` :233, `element` :243 (NodeWriting.kt); `styleAttributes` :77 (StyleWriting.kt) | `core.writer.internal.domain` | Model → String, pure. |

The full declaration list (199 parser, 42 writer) was taken by a scan of
column-0 declarations. Every name sits in one of the files above.

Public API that stays put, with only imports changing:

- `VektorParser.kt` (package `com.parsleyj.vektor`): imports `parser.internal`
  at :6–8 (`DEFAULT_SYSTEM_LANGUAGE`, `SvgParserFactory`, `di.ParserKoin`).
  `parse` :57 calls `parsers.create(...).parse()`. It is the inbound facade
  (ADR-0035 §4), so no `inbound` package is needed.
- `core/SvgWriter.kt`: `SvgWriteResult` :17, `writeSvg` :34–38, imports
  :4–6 (`WriteScope`, `rootElement`, `serialize`).
- `parser/CssPolicy.kt`, `ParseResult.kt`, `UnknownPolicy.kt`,
  `UnsupportedFeatures.kt` are untouched.

Who uses them outside their package (main code):

| Declaration | References |
|---|---|
| `SvgParser`, `SvgParserFactory` | `ParserKoin.kt:3–4`, `VektorParser.kt:7` |
| `DEFAULT_SYSTEM_LANGUAGE` | `VektorParser.kt:6` |
| `evaluateConditional` | KDoc link in core `model/ConditionalProcessing.kt:14` (cross-module; text only) |
| `WriteScope`, `rootElement`, `serialize` | `SvgWriter.kt:4–6` only |
| Writer → core | the writer imports `core.internal.CURRENT_COLOR_KEYWORD` and `FRAGMENT_PREFIX`. A domain package may name a non-role package (`EdgeChecks.kt:279–287` rejects only `di`, adapters and platform prefixes). |

Imports from both packages are core public API, `vektor-build` (`Build`,
`set`), `kotlin.math` and `kotlinx.collections.immutable`. None is in the
domain platform list (`EdgeChecks.kt:69–82`), so the role check passes after
the move.

Konsist, edge and baseline rows that name these files:

| Source | Rows | Keys on | Effect of a move |
|---|---|---|---|
| K-07 `ReadabilityChecks.kt:48` | `CORE_WRITER_PATH = "$CORE_PATH/writer/internal"`, used by `writerMarkupFiles` :50–52 and rows :190, :205, :228–231, :277, :298, :306 | path prefix | Change the constant to `.../writer/internal/domain` in the moving commit; every row follows. |
| K-07 `ParserLiteralSites.kt:18–19` | `PARSER_INTERNAL_PATH`. `parserFile()` :327–338 accepts a path only if it starts with that prefix and has no `/` after it, then returns the bare file name. Rows key on that name: `attributeFiles` :23–41, `decodingFiles` :46–65, `branchSpellings` (e.g. `CssCascade/matchesPseudoClass` :74), `XmlPull/NAMED_ENTITIES` :243, `SvgParser` finalize :301, diagnostics :311–317. | path prefix, then file name | **Delicate.** If the files move and the constant does not, `parserFile()` returns null and every exemption is dropped silently. The constant must change in the same commit. A split across two role directories (D1 B, D4 B) would need `parserFile()` to accept a set of prefixes. |
| `TalkativeCodeTest.kt:434, 475, 494, 515, 534` | fixtures built from `$CORE_WRITER_PATH` / `$PARSER_INTERNAL_PATH` | the constants | Follow automatically. The synthetic `parser.internal.Lexer` fixture at :1083 is a string; unaffected. |
| K-11 `StructureChecks.kt:28–34` | projection and cascade only | — | No parser or writer row. `SvgParserFactory.create` is not an operator. |
| `BoundaryChecks.kt:54–60` | `render.internal.outbound.VektorNestedSvgParser` | — | Unaffected. |
| `edges.tsv` rows 31–33, 37–38 | module-level only (parser → build/core/test-support, render → parser) | module | Unaffected; no row names `parser.internal`. |
| Detekt `config/detekt/baseline.xml` rows 85, 87 | `TooManyFunctions:ConditionalProcessing.kt:com.parsleyj.vektor.parser.internal.ConditionalProcessing.kt`, same for `CssFilterFunctions.kt` | package FQN | Rewrite to `...parser.internal.domain...` in the moving commit (row 92 shows an earlier move doing the same). |
| Detekt baseline, the rest | rows 5, 6, 11, 13, 14, 17, 18, 24, 25, 28, 29, 34, 43, 44, 46, 54, 62, 73–76, 79, 80, 89, 93; analysis baseline rows 8, 11, 32, 33 | file name and signature | Unchanged. The writer has no rows. |
| Conformance | one `@covers SVG11.5.1.01` in `ParseDispatchTest.kt:122`; 32 parser test files carry markers | file found by walking test source sets (`CoverageScanner.kt:107–125`) | The scanner finds markers by walking, not by path. Moved test files keep their markers. |

Living docs that name the paths: `ARCHITECTURE.md:80, 276–278`,
`docs/adding-a-feature.md:25, 32, 77`, `docs/adr/0027-svg-writer.md:62`.
Historical records (`docs/adr/0025-data-attribute-map.md:281–298`,
`verification/ownership-map.md`) stay as they are.

## Hot paths

- **Parse.** `VektorParser.parse` → `SvgParser.parse` (`SvgParser.kt:102–130`):
  advance to the first start tag → root check → data attributes → `parseSvg`
  → `applyDataAttributes` → `applyCssCascade` (skipped under
  `CssPolicy.None`) → `applyConditionalProcessing` → `finalize`. The per-char
  loop is in `XmlPull`. `ctx.pull.` is called about 140 times across 18 files.
  Element dispatch is a table lookup (`ElementHandlers.kt:78`), and
  `matchAndMerge` (`CssCascade.kt:234`) runs per node when a stylesheet
  exists.
- **Write.** `writeSvg` → `rootElement` → `serialize` (`Xml.kt:56`), plus
  escaping per attribute and text node.
- **Boundaries a move could disturb.** None found. There is no `expect`
  boundary, no `inline fun` and no `value class` in either package. Every
  move stays inside one module, and `internal` is module-wide, so call
  sites, visibility and JIT shape are the same. `NodeWriting.kt:142, 186, 227`
  print `${node::class}` only in `error()` on impossible branches.

## Tests and gaps

| What is pinned | Where |
|---|---|
| Handler table covers exactly the supported names, no duplicates, unknown Drop/RecurseChildren, nested `<svg>`, issue with source location | `parser/internal/ParseDispatchTest.kt:27, :122, :153` (package `parser.internal`; moves with it) |
| Source map, style-property linkage | `SourceMapTest`, `StylePropertyLinkageTest` (package `parser.internal`; move with it) |
| Cascade stages, conditional pruning, `<switch>` collapse | `CssCascadeStagesTest`, `ConditionalPruneTest`, `SwitchCollapseTest`, `ConditionalEvaluatorTest`, `ParseTest` |
| DI wiring | `ParserBindingTest`, `ParserModuleGraphTest` (import `SvgParser`, `SvgParserFactory`, `di.parserModule`) |
| Coercion units | 33 more parser `commonTest` files importing `parser.internal.*`, `XmlPullEntityTest` among them (35 with the two above) |
| Writer text | `SvgWriterTest` (13 tests: round trip, writing twice gives the same text, data-attribute order, escaping, unsupported element/property issues, arcs, markers); `jvmTest/SvgWriterWellFormedTest` (8 tests) |
| Corpus round trip | `jvmTest/SvgWriterCorpusRoundTripTest.kt`: parse, write, reparse, compare `structure()`, floor `ROUND_TRIP_FLOOR = 900` (:11, :47) |
| Issue traces, public API | replay `DocumentCases.kt:128–134`: wrong root lenient/strict, mixed.svg lenient, strict, recurse-unknown, css-none, lang-it. `recordParse` :205–220 records issues, element count and the `writeSvg` hash per step; :157–158 and :193–198 hash the edit round trip. |

Gaps a move could hide (S0):

1. **Corpus coverage and issue order.** The corpus test skips files whose
   parse throws (`runCatching … ?: continue`, :33) and files with writer
   issues (:35–37). It compares structure, not text, and passes at any count
   ≥ 900. A change in admission, issue order or serialized text on the
   resvg suite would pass. Close it with a replay case over the whole suite
   that reuses `recordParse` per file: issues in order (severity, message,
   source), element count, `writeSvg` hash and writer issues, plus the
   counts of files round-tripped, skipped on exception and skipped on writer
   issues (D2). `replay.sh compare` then checks base against candidate.
2. **Stylesheet path.** Replay's `mixed.svg` is the only trace through
   `applyCssCascade`. Gap 1 covers it on the suite's `<style>` files.

The slices are package renames with unchanged bodies, so no other gap needs
a test first.

## Slices

| # | Slice | Kind | What moves where | Rows touched | Final gate after (decl. / pkg.) | Rollback seam |
|---|---|---|---|---|---|---|
| S0 | Characterization | delicate (test design) | Gap 1 as a `verification/consumers/replay` case. Main sources unchanged. Recorded on the baseline and on `d64e7ff3`; both must match before S1. | none | 194 / 7 | Test-only commit |
| S1 | Writer | mechanical | All 11 files of `core.writer.internal` → `core.writer.internal.domain`, same names, bodies unchanged. `SvgWriter.kt:4–6` imports. `ADR-0027:62` package name. | K-07 `CORE_WRITER_PATH` (`ReadabilityChecks.kt:48`). No baseline rows. | 194 / 6 | Revert one commit |
| S2 | Parser | delicate (silent exemption loss, size) | All 44 files of `parser.internal` (not `di`) → `parser.internal.domain`, same names, bodies unchanged. The 3 test files in package `parser.internal` move to the same package in `commonTest`. Imports change in `VektorParser.kt:6–7`, `ParserKoin.kt:3–4` and 35 test files. KDoc FQN in core `model/ConditionalProcessing.kt:14`. Links in `ARCHITECTURE.md` and `docs/adding-a-feature.md`. | K-07 `PARSER_INTERNAL_PATH` (`ParserLiteralSites.kt:18–19`). Detekt baseline rows 85 and 87. | 194 / 5 | Revert one commit. Code, the path constant and the two baseline rows change together. |

S1 and S2 are independent; either order works. S2 stays one commit: it is
one package rename, and a partial move would leave `parser.internal` open
and need `parserFile()` changed.

### Final-gate progression

From 194 declarations and 7 packages on `d64e7ff3`: S0 → 194 / 7,
S1 → 194 / 6, S2 → 194 / 5. Left after P4.3: `core.geometry.internal`,
`core.internal`, `core.paint.internal`, `core.path.internal`,
`render.internal`.

### Per-slice evidence

| Group | Checks |
|---|---|
| API and Konsist | `apiCheck` with no `.api` diff (everything moved is `internal`); `:vektor-konsist:test` (role rules, K-07 with the same exemption count, no new baseline rows); `:vektor-conformance:test` |
| JVM tests | `:vektor-core:jvmTest`; `:vektor-build:jvmTest`; `:vektor-parser:jvmTest` (`SvgWriterCorpusRoundTripTest`, `SvgWriterTest`, `ParseDispatchTest`, `CssCascadeStagesTest`). Needs the resvg submodule (Open). |
| Render | `:vektor-render:jvmTest`, then a focused rerun of `*TextLayoutTest`, `*TextPathPlacementTest` and `*FontResolverRenderTest` |
| Slot set | Not needed: neither slice touches projection or splice code. Run it once with F. |
| Platform compiles, core and parser | JVM, Android, iOS simulator arm64, JS, Wasm |
| Formatting | `spotlessCheck` |
| Replay | `replay.sh compare` (`DocumentCases` with the S0 corpus case, `SlotCases`) after S1 and S2 |
| Gate and performance | The final-gate count. `perf.sh` (16 workloads, ABBA) after S2, reading `parse/synthetic-100` and `raster/nested-images`. The D3 microbenchmark before S0 and after S2. |
| Last slice | `./gradlew check -Pcomposition` |

## Performance

`parse/synthetic-100` (`verification/consumers/perf/.../Workloads.kt:45,
:122`, `parseOp` :194) parses 100 circles and rects with presentation
attributes. It exercises `XmlPull`, dispatch, coercion and `finalize`, but
has no `<style>`, so `applyCssCascade` returns early. `raster/nested-images`
(:50, :139) probably parses nested SVG assets per op (Open). No frozen
workload calls `writeSvg`.

Parse is covered; the cascade and the writer are not. As in P4.2, extend the
non-gating `verification/edit-bench.sh` (`EditBench.kt`, public API only, so
it builds against both layouts) with two cases (D3):

- parse of the synthetic document plus a `<style>` block with type, class
  and id selectors;
- `writeSvg` of the parsed synthetic document.

A move-only change should leave both within noise. A regression on the
first alone points at S2's cascade files; on the second, at S1.

## Decisions

| # | Question | Options | Recommendation |
|---|---|---|---|
| D1 | Role of the XML pull layer | A: everything to `parser.internal.domain`; `XmlPull` and `CharCursor` are in-memory tokenizers. B: an XML-cursor port in domain with `XmlPull` in `parser.internal.outbound`, as `verification/ownership-map.md` row O3 sketched. That puts an interface call behind about 140 `ctx.pull.*` sites on the per-event path, needs `parserFile()` to accept two prefixes, and has no second implementation. C: also put the element handlers in `inbound`. They are called by `SvgParser`, not by callers, so `inbound` → domain would invert. | A. ADR-0035 reserves outbound for I/O and platform services; parsing a `String` is neither. B can follow if a streaming source appears. |
| D2 | Form of S0 | A: a replay corpus case as in gap 1, compared with `replay.sh compare`. It builds against both layouts and records every file. B: a JVM test with a checked-in digest of the same data. It is easier to run, but any intentional parser change must rewrite the digest. C: only raise `ROUND_TRIP_FLOOR` to today's exact count. | A. It is the plan's "issue traces" route and keeps frozen fixtures out of the main tree. C alone does not see issue order or text. |
| D3 | Perf coverage | A: extend the non-gating microbenchmark with the two cases above, plus `perf.sh` as listed. B: add gated `parse/style-*` and `write/*` workloads. That reopens the frozen 16-workload policy and needs a new pilot. C: `perf.sh` only. | A. Same reasoning as P4.2 D3. |
| D4 | Shape inside `parser.internal.domain` | A: flat, one package with the same file names. B: subpackages (`domain.xml`, `domain.css`, `domain.coercion`). That adds cross-package imports to most of the 44 files, rewrites `parserFile()` and breaks the bare-name rows in `ParserLiteralSites.kt`. | A. A rename keeps the diff mechanical. B is a separate refactor with its own review. |

## Open

| Item | Status |
|---|---|
| The resvg-suite submodule is not initialized in `wt-t23` (`git submodule status` prints `-d8e06433… vektor-render/test-resources/resvg-suite`). `SvgWriterCorpusRoundTripTest` and the S0 case need it. Slice worktrees need `git submodule update --init vektor-render/test-resources/resvg-suite`. The `candidate` and `baseline` worktrees have it. | Reproduced |
| `SvgWriterCorpusRoundTripTest` hides coverage drops: it skips throwing parses (:33) and writer issues (:35–37) and passes at any count ≥ 900 | Suspected weakness; S0 records it |
| `raster/nested-images` parses its nested SVG assets on each op through `VektorNestedSvgParser` | Suspected; unverified |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |
