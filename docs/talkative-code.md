# Talkative Code in VeKTor

The agent-facing rules live in `.claude/rules/talkative-*.md`. Konsist scans
`src/main`, `src/*Main`, `src/test`, `src/*Test` and `src/testFixtures` in
vektor-core, vektor-build, vektor-build-ksp, vektor-parser, vektor-render,
vektor-compose, vektor-conformance, vektor-konsist, vektor-test-support,
vektor-samples, androidApp, desktopApp and webApp, plus the published-artifact
consumers `verification/consumers/jvm-kotlin`, `verification/consumers/replay` and
`verification/consumers/perf`. `jvm-java` is not scanned. This includes platform actuals,
the KSP processor, and the conformance and test harnesses. Generated outputs
(including KSP) and vendored submodules live outside these authored roots.
Gradle build logic and the Swift iOS launcher are outside the Kotlin source-set
scan. The Kotlin/Native sample sources are included.

## Rule scope for tests, samples and demo apps

The kit's core spec and Kotlin appendix govern applicability. A demo remains
runnable application code: it teaches the same contracts as the library. Rules
cover test helpers and harnesses as well as tests unless noted below. In
particular, `vektor-test-support` publishes shared contracts to other modules
from its main source set, so K-01 applies there.

| Rule | Tests | Samples / demo apps | Scope reason |
| --- | --- | --- | --- |
| K-01 | Out | In | `CLAUDE.md` exempts test source sets from explicit API: test methods are framework entry points, not exported API. |
| K-02 | In | In | Null assertions and untyped Java boundaries can fail in any code; test assertions can unwrap explicitly. |
| K-03 | In | In | A literal flag obscures intent just as much at a test or demo call site. |
| K-04 | In | In | Shared fixtures and demo APIs should state their read-only collection contract. |
| K-05 | In | In | Module-visible fixtures and demo contracts need named fields; private tuples retain the kit exemption. |
| K-06 | Review | Review | Domain absence needs semantic review; a deliberately nullable fixture does not model a domain state. |
| K-07 | Out | In | The kit exempts test fixtures. VeKTor treats literals in `src/test`, `src/*Test` and `src/testFixtures` as fixture data. Main sources, including `vektor-test-support`, samples and apps, are still checked. |
| K-08 | In | In | Positional destructuring of domain objects risks silently swapping values in assertions as well as application code. |
| K-09 | In | In | Positive Boolean names and explicit guards make both tests and demos readable. |
| K-10 | In | In | Brace layout applies to every conditional and loop regardless of source set. |
| K-11 | In | In | Named domain operations help tests and demos stay readable; standard value operators keep their exemptions. |
| K-12 | In | In | Predictable member order helps readers find test state and demo entry points. |
| K-13 | In | In | Test and demo companions need the same separation of constants/factories from operations. |
| K-14 | In, except JVM parity inspection | In | Domain and demo logic should remain statically analyzable. `BuildDslParityTest` inspects compiled JVM signatures as the subject of the test; only its `Method` and `Modifier` imports are exempt. |
| K-15 | In | In | Empty/broad catches can hide test failures; the kit permits broader catches only at genuine outer application boundaries. |
| K-16 | In, except `runBlocking` | In | The kit's `runBlocking` ban is production-only; tests may bridge a synchronous runner to suspending code. Unscoped work and ambient dispatchers still hinder repeatable tests. |
| K-17 | In | In | Tests and demos should use injected time, randomness and IDs for reproducible behavior. |
| K-18 | In | In | VeKTor extension beyond the kit: no source set is exempt, because a stale ticket reference misleads in tests and demos as much as in the library. |
| K-19 | In | In | VeKTor extension: role packages keep their direction in every source set. |
| K-20 | In | In | VeKTor extension: a test reaching another module's internals is an edge like any other. Friend grants open main compilations only, so friend-opened symbols are checked in main sources. |

Kotlin 2.4.21 does not have Kotlin 2.5's name-based destructuring. Access domain
properties explicitly. Map iteration (`for ((key, value) in map)`), Map.Entry
and private/local Pair destructuring are exempt. Use sealed result types or
the parser's existing `SvgIssue` mechanism for typed domain failures; do not
introduce Arrow. K-15 checks only empty and broad catches.

For collection returns, `List`, `Set`, `Map`, and immutable collection types are
acceptable. Public/internal `Iterable`, `Collection`, `Sequence` and mutable
collection returns require a `// allowlist: <reason>` comment immediately above
the declaration. Use this only when streaming is part of the API contract.

## Enforcement details

`./gradlew check` (including `./gradlew :check`) runs the JVM-only `vektor-konsist`
suite. The harness pins Konsist 1.0.0-beta.1 and uses the Kotlin 2.4.21 parser.
Checks use syntax, not the compiler's type resolver. Review
inferred API types, type aliases that hide banned types, indirect platform
values, reflection without imports, and cancellation propagation separately.
K-02 flags inferred local or member properties initialized directly from obvious
Java references (explicitly imported/qualified classes or parameters declared
with those types); review actual nullability and validate it at the boundary.
K-03 checks literal arguments, including parenthesized ones. Where Java prevents
named arguments, prefer a clearly named Kotlin wrapper or a named value.

- **K-01:** Require explicit visibility and types on applicable non-private
  declarations, including `internal`, even in `vektor-build-ksp` and
  `vektor-conformance`, which lack `explicitApi()`. Require result types on
  expression-body functions and properties; block-body functions may omit
  `Unit`. Skip overrides, private and local scopes, enum entries, init blocks,
  accessors, primary constructors and ordinary constructor parameters. As in
  `explicitApi()`, visibility can be implicit on properties directly owned by
  data, value and annotation classes; regular constructor properties still need
  explicit visibility.
- **K-05:** Only the existing `BasicShape.Polygon.points` primary-constructor
  property keeps `ImmutableList<Pair<Length, Length>>`. A named vertex type
  would change the public constructor, property and generated data-class API.
- **K-07:** Exempt numeric `0`, `1`, `-1`, `2`, `0.5` (including numeric suffixes
  and equivalent bases), `const val` initializers, enum entries, annotation
  values and `@Preview` declarations. Character and Boolean literals are out of
  scope for K-07. Keep whitespace, punctuation-only template formatting (such
  as `"$file:$line"`), simple punctuation join separators and quote delimiters in
  `removeSurrounding` inline. Exempt inline string messages passed to `error`, `require`,
  `check`, `requireNotNull`, `checkNotNull` or exception constructors (recognized
  by names ending in `Exception`, `Error` or `Throwable`), and only the `message`
  argument of the project's `schemaError` and `SvgIssue`. The shared assertion
  helpers in `vektor-test-support` may keep failure messages inline at their
  scoped `message` arguments; expected values and other literals remain checked.
  Numeric-only geometry exceptions: `ArcGeometry.kt` for SVG endpoint-to-center
  formulas; `ArcToCubic.kt` for arc-to-Bézier conversion; `ShapeGeometry.kt` for
  parametric primitive geometry. See `geometryFiles` for exact paths.
  The `dataTableFiles` allowlist exempts string and numeric literals in
  `CssNamedColors.kt` (CSS color table) and `FilterTransferTables.kt`
  (spec-formula coefficients). `isExemptInlineData` also lists the specific
  coverage-scanner paths, Compose matrix indices, vertical-text Unicode ranges
  and debug palette declarations that read better inline. The two `Build.marker`
  size defaults stay inline because KSP copies their source expressions verbatim.
  In `BuildTwinsProcessor.kt`, generated Kotlin fragments, the signature-reader
  pattern and generator diagnostics stay inline at the scoped sites in the check;
  processor configuration, annotation keys and numeric literals are still checked.

  **Core and parser conventions:** `vektor-core` owns the writer-side spelling
  of SVG/XML/CSS vocabulary. Use `PresentationProps.kt` for CSS presentation names,
  core's internal declarations for tokens used across core (such as `#` in
  fragment references), and writer-internal names for tokens shared only by
  writer code. The writer and parser are separate Kotlin modules: the parser
  cannot import core's `internal` vocabulary. Follow the same wire spelling in
  the parser's own internal dispatch or decoding table; keep any reusable
  parser-side name there, without publishing vocabulary or bypassing visibility.

  K-07 leaves spellings inline at the declaration site when a constant would
  only echo the name: the `cssName` field of top-level `StyleProp` rows, direct
  XML name arguments to writer builders, and the explicit spelling mappings in
  the writer's unit, alignment, spread, shape-rendering, dropped-element and
  XML escape tables. These exemptions are scoped to the exact core files and
  syntax; attribute values, computed names, and ordinary string comparisons
  still get checked. Structural characters and diagnostic prose stay inline,
  including the scoped writer warning and document-validation helpers. Name
  SVG defaults, unit conversions, limits and tolerances by purpose; preserve
  units, numeric types and serialized bytes.

  In the writer's `Xml.kt`, keep `="`, `/>` and `</` whole in the `appendNode`
  append chain. In the parser, `ParserLiteralSites.kt` scopes exemptions to
  direct element and CSS handler rows, named XML reads in the handlers, and
  literal-to-model decoder mappings (or explicitly listed dispatch branches).
  It also scopes the predefined XML entities, SVG feature URIs, CSS geometry
  property names, length suffixes, CSS filter matrix coefficients and inline
  diagnostics to their declaration or message sites. Defaults, computed names,
  ordinary comparisons and non-message diagnostic arguments still get checked.

  **Samples and apps:** `SampleLiteralSites.kt` keeps the example itself intact:
  complete raw SVG in top-level `*_SVG` payloads in the samples' `*Svgs.kt`
  files; direct geometry, paint and SVG text in the two programmatic scenes
  (including the dash scene's base stroke); and display copy at the named
  catalog, Compose label/accessibility and desktop window title sites. Name
  operational literals such as IDs and references, animation timing, navigation
  keys and layout settings. These are syntax- and path-scoped exemptions, not a
  waiver for sample or app files.
- **K-08:** Exempt recognizable map/entry and private pair forms using explicit
  types, common factories and file-local bindings. When the type cannot be
  recognized, use property access rather than adding a broad exclusion.
- **K-09:** Check `isNot` and `no` at word boundaries on explicit Boolean types
  and obvious Boolean expressions. Overrides keep the upstream name.
- **K-10:** `else if` chains are allowed; each actual body must be braced with
  its statements off the brace lines. This also covers `do`/`while` bodies.
- **K-11:** Standard equality, hashing and ordering operators are exempt.
  `plus`, `minus`, `times` and `div` members of data and value classes are
  exempt when the parameter and return types match the owning type (e.g.
  `Affine.times(Affine): Affine`). `unaryMinus` must return the owning type.
  Stdlib `to` is not a custom infix declaration. The exact public
  `context(TextScope) String.unaryPlus()` and `invoke` signatures on
  `ExpandUses`, `ProjectGeometry`, `ToCanvas` and `CascadeStyle` retain
  their operator modifiers for source compatibility with existing DSL and
  projection calls. `operator fun invoke` is also allowed on a stateless
  class whose only function member it is: no `var` or `lateinit` in the body
  or primary constructor, no receiver or context parameters, no function type
  parameters, and explicit `public` or `internal` visibility.
- **K-12/K-13:** Preserve the relative order of properties and `init` blocks
  when moving other members. Nested types and enum entries are outside member
  ranking; protected methods sort with non-private methods. The companion check accepts
  `const val`, initialized uppercase `val` without custom getters/delegates,
  and initialized, non-delegated `val` with no custom getter and an explicit
  `com.parsleyj.vektor.core.model.Attribute` type. These descriptors are
  immutable handles, even when they describe editable SVG attributes. The
  check accepts factory names beginning with `from`, `parse`, `of`, `create`,
  `empty` or `decode` at a word boundary. The existing public `Affine`
  factories, `NodeId.mint()` and `SvgDocument.placeholder()` also qualify by
  exact companion signature (owner, name, parameter types and return type). So do
  `CssPolicy.None`, `CssPolicy.Inline` and `CssPolicy.Inline(MediaSituation)`, which
  keep the names of the enum entries they replace.
  Review that values are immutable and functions really construct or parse.
- **K-15:** `ImageDecoding.skiko.kt` is a broad-catch exception because it adapts
  a platform decoder's failures to a nullable return. In
  `render/internal/outbound/NestedSvgBindings.kt`, only the single catch around
  the nested SVG parse in `VektorNestedSvgParser.parse` may translate parser
  exceptions to `NestedParse.Unparseable` (an unresolved image); the parser
  has no single documented exception for this boundary. Invalid UTF-8 is
  handled separately as `CharacterCodingException`. In
  `core/internal/domain/LoadImage.kt`, only the catch directly around
  `readBytes(source, href)` and `codec.decode(bytes)` in `loadImage` may turn a
  failure into an unresolved image: behind both is application code that can
  throw anything, and a browser error is not even an `Exception`. The catch before it
  rethrows a Kotlin `Error`. Because this catch also takes a `CancellationException`,
  its first statement must be `currentCoroutineContext().ensureActive()`: a cancelled
  caller ends cancelled, whatever was thrown. The `try` must not report a warning
  itself, or a failing callback would count as a failed image. Empty catches still fail.
   Apart from the JVM parity inspection above, there are no K-14 boundary
   exceptions. K-16 has no boundary exceptions. The only K-17 boundary is the JVM
   benchmark's monotonic-clock adapter, `SystemMonotonicClock.nanos` in
   `verification/consumers/perf`, whose body is exactly `System.nanoTime()`: elapsed
   time is the measurement itself, and the harness receives the clock by injection.
   Add exceptions only
   for genuine boundaries and put a reason beside each exact path.
- **K-17:** Ban `Clock.System`, `System.currentTimeMillis()`, `System.nanoTime()`,
  `TimeSource.Monotonic`, `Instant.now()`, `Random.Default`, `Random.Companion`,
   `Random.next*`, `Math.random()`, `UUID.randomUUID()`, `Uuid.random()`,
   zero-argument `shuffle()`/`shuffled()`/`random()`, unseeded `Random()`,
   `SecureRandom` and `ThreadLocalRandom`. Pass an injected `Random` to
   collection operations that need one.
- **K-18 (VeKTor extension beyond G-01..G-17):** No comment (`//`, `/* */` or
  KDoc) may carry an issue/ticket reference: `#<digits>` (also `#184a`), `issue #N`,
  `gotcha #N`, `arch-review`, `MSK-<n>` or a finding code `TXT-n`, `STR-n`, `PAI-n`,
  `FLT-n`, or an internal requirement tag: `AC` or `R`, an optional hyphen,
  digits and an optional lowercase letter, at word boundaries (e.g. `AC10`,
  `AC-3`, `R29b`). Comments state the fact; history lives in the changelog,
  ADRs and git. Main-source strings are also scanned for
  requirement tags only, so `"&#13;"` and `"#fff"` stay legal.
  Bare `#N` is skipped after `&`, a word character, a quote or `(` (entities,
  `url(#id)`) and when more hex digits follow (`#008000`, `#3366cc`).
  Limitation: a bare all-digit `#222` or `#080` is read as a colour when a colour
  word (colour, fill, stroke, background, hex, rgb) precedes it on the same line;
  otherwise it counts as a reference. Production main findings cannot be baselined.
- **K-19 (VeKTor extension):** Role packages follow ADR-0035 by package name. A
  package segment `internal.domain`, `internal.inbound`, `internal.outbound` or
  `internal.di` gives the role; the lowercase segment after `inbound`/`outbound`
  names one adapter. Domain code may not import or fully qualify an adapter package or a
  platform, UI, DI or I/O namespace (`android.`, `androidx.`, `org.jetbrains.compose.`,
  `org.koin.`, Skia/Skiko, `java.io.`/`nio.`/`net.`, `javax.`, `kotlinx.browser.`,
  `platform.`). An adapter may not name another adapter. `di` may name anything;
  no other role may name `di`. Main code names `org.koin.` only from `di`, and
  names `di` from outside the roles only in a package without an `internal`
  segment.
  `FinalGateTest` checks the layout of the library modules (those with an API
  dump): every main-source package with an `internal` segment continues with
  `domain`, `inbound`, `outbound` or `di` right after it (deeper subpackages of a
  role package are fine), so nothing lives directly in `<area>.internal` or in
  another `<area>.internal.<x>`. It also reports every main-source top-level
  `internal` declaration in a package without an `internal` segment, and every
  library with an API dump that is not scanned. Application, harness and tooling
  modules are out of scope. It has no baseline.
- **K-20 (VeKTor extension):** Every cross-module edge is declared in the edge
  manifest. See the section below.

## Baseline workflow

Run `./gradlew :vektor-konsist:test` to check the baselines. Main source sets in
the five published libraries, vektor-build-ksp and vektor-conformance must stay
baseline-free; findings there fail even in regeneration mode. Test sources,
test-only support, samples and their demo launchers may carry the migration debt.
Both new findings
and stale entries fail the test. Keys combine the repo-relative path, enclosing
declarations, the finding kind, a fingerprint of relevant syntax and an
occurrence number for duplicates. Line numbers appear in diagnostics only.

After fixing existing violations, remove their stale entries. To regenerate all
baselines in one command:

```sh
./gradlew :vektor-konsist:test -PupdateKonsistBaselines
```

Review the diff for unexpected growth and run again without the flag. A missing
or empty file means the rule has no grandfathered findings.

## Edge manifest

`config/konsist/edges.tsv` lists every edge between scanned modules. It is
separate from the `K-*.txt` baselines and is never rewritten by
`-PupdateKonsistBaselines`. The first line is the header; each row has eight
tab-separated, non-empty fields, sorted by the first six, which form the key:

| Field | Meaning |
| --- | --- |
| consumer, provider | Module paths, e.g. `vektor-build`, `verification/consumers/replay` |
| sourceSet | Consumer source set (`commonMain`, `jvmTest`, `main` for a bare `dependencies {}`), or `-` |
| variant | Gradle configuration for `module`, compile task for `friend-grant`, else `-` |
| signature | Qualified provider symbol, the compiler flag for `friend-grant`, or `-` |
| access | `module`, `friend-grant`, `internal` or `string` |
| owner | Accountable owner id from the list below |
| reason | Why the edge exists |

Owners:

- `O1`: core model and edits.
- `O2`: build DSL, edit lenses, reorder and KSP processor.
- `O3`: parser and writer.
- `O4`: scene projection, style, hit testing and slot splice.
- `O5`: projection and document caches.
- `O6`: assets, image decoding and encoding.
- `O7`: rasterization, text, masks and effects.
- `O8`: Compose display, slots and interaction.
- `O9`: dependency assembly and containers.
- `O10`: test support and tooling.
- `O11`: samples and application hosts.

Access kinds:

- `module`: a `projects.x`, `project(":x")` or `com.parsleyj:vektor-x:` dependency
  in a scanned `build.gradle.kts`, read as text.
- `friend-grant`: a `-Xfriend-paths`, `-Xfriend-modules`, `-friend-modules` or
  `associateWith(` literal. The provider is the script's single `project(":x")`;
  the variant is the nearest preceding `"compile..."` task name.
- `internal`: a source file using another module's declaration that sits in an
  `internal` package or, where a friend grant opens the provider, carries the
  `internal` modifier. The signature drops `.Companion`.
- `string`: added by hand. It holds while the consumer's main sources contain the
  exact literal `"<signature>"` and the provider declares that name.

Each access kind is a separate `K-20` test. New (undeclared) and stale (declared,
no longer found) rows both fail. To add an edge, add the row the failure prints,
with an owner and a reason; to remove one, delete the row. A detector that
misfires can be withdrawn by putting `@Ignore("reason")` on its test: Gradle
reports it skipped, its rows stay in the manifest, and work touching that access
kind waits until the detector is repaired.

Known limits, all syntactic (there is no type resolution):

- A friend member (a property or function inside a class) matches by simple name
  when the file also names its class and no public declaration in the provider
  shares the name. It can report a same-named local or consumer symbol (the
  `SvgDocument.parentOf` row is such a match) and misses a member reached only
  through an inferred type.
- Members of an internal class are reported through the class, not one by one.
- Same-package and star-imported top-level names count when the provider declares
  that exact qualified name. Typealiases and import aliases are not followed.
- A string edge built from a template (`"$PACKAGE.$NAME"`) cannot be checked.
- Build scripts are parsed as text: dependencies added through helper functions,
  variables or `buildSrc` conventions are not seen.
