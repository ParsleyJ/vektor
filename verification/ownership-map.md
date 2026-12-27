# VeKTor ownership map (reviewed)

Draft revision: `5217aff3e9d73c4e50f4b3d00abccef82530e36a`. Reviewed at: `b5599989b74b20132eff18fcdf51a5d0aab0d4e0`. The only Kotlin/Gradle changes between the two are under `vektor-konsist/src/test` and the new `verification/consumers` build (§1.5), so every main-source line reference below holds at both revisions.
Method: static reading of the Gradle scripts, source trees, committed API dumps and, for Q2, the Compose runtime bytecode (androidx `runtime-desktop` 1.12.1, the runtime that `composeMultiplatform = "1.12.2"` resolves, `gradle/libs.versions.toml:17`). No Gradle task was run.
Sections 1–4 describe the code as it is. Section 6 assigns owners for the refactor's target design (ADR-0035 role packages, ADR-0029 stage verbs).
Re-checked on 2026-12-24, after the moves into role packages (ADR-0035): every row, path, line reference and file count below was read again and points at the tree of that date, not at the two revisions above. Items settled since the review stay, marked **Resolved**.

## Review

| Checked | Scope | Result |
| --- | --- | --- |
| §1.1 project edges | All 24 rows against every `build.gradle.kts` | All 24 correct. One production edge to a test library was missing (§1.1 row 25) |
| Test, KSP, friend and plugin edges | Every `plugins {}` block, `*Test.dependencies`, `ksp(...)`, `-Xfriend-*`, `associateWith`, `testFixtures` | 10 plugin edges, 6 test-library edge groups, 1 KSP name edge, the friend symbol set and 1 out-of-tree composite build added (§1.1b, §1.2, §1.3.1, §1.4, §1.5) |
| §3 invariant rows | 26 of 42 draft rows (62 %) re-read: all of §3.3, §3.4, §3.5, §3.8, row R1 and all of §3.7 | 7 rows corrected (J3, J4, S1, A2, R1, C6, K1); 3 rows added for areas the draft left out (W1, F1, E1) |
| §4 state rows | All core projection, render cache, decoder and compose rows | 1 missing (`WriteScope`); a category column added (Q6) |
| §5 open questions | 9 | 6 settled by the code (Q1, Q3, Q5, Q6, Q7, Q8/Q9 as rulings); Q2 settled by bytecode reading, characterisation test specified; Q4 needs one listing |

Total corrections: 14 (C-01 to C-14). The ones that matter most:

| ID | Where | Correction |
| --- | --- | --- |
| C-01 | §1.1 | `vektor-test-support` exports `kotlin.test` from **commonMain** (`vektor-test-support/build.gradle.kts:48`): a production-configuration edge to a test library |
| C-02 | §1.1b | Test-library edges (`kotlin.test`, coroutines-test, `compose.uiTest`, desktop runtime, ktoml) were omitted |
| C-03 | §1.2 | The only plugin edges listed were the convention plugin's. Added: KSP, Mokkery (test-only use), Compose, serialization, Kotlin JVM/MPP, Android application, root BCV/detekt/spotless |
| C-04 | §1.3.1 | The friend grant is all of `vektor-core`'s internals at compiler level. The functions actually used are now listed. **Resolved**: `config/konsist/edges.tsv` lists the grant and those functions, and K-20 checks them |
| C-05 | §1.4 | KSP couples to `DslTwin` by a string literal, an edge that no import or Gradle declaration shows |
| C-06 | J4 | "Never serves a stale culled null" holds only across buckets. `parentCtm` is not a key axis, so after an ancestor transform changes, an unchanged child can hit a null culled under the old CTM. **Resolved** by `8684351a`: the parent CTM and the root viewBox joined the key (J2, J4) |
| C-07 | J3 | The epoch covers 8 definition kinds, not the 3 the `ProjectionCache` KDoc names (`ProjectionCache.kt:174-178`, doc drift). It is a 32-bit hash, so a collision can under-invalidate. **Resolved**: the epoch holds the definitions and compares them by value, it also covers the targets of `<textPath>`, `<tref>` and `<feImage>`, and the KDoc says so |
| C-08 | R1 | The document cache ignores the caller's `imageDecoder`; a hit skips the asset-load and pipeline issue reports; the viewport key is always `null`; `dependsOnFonts` is always false with a custom decoder |
| C-09 | C6 | The unloaded seed is shown only on first composition. After a key change the previous loaded document stays until the new load assigns, and a stale load can still assign (Q2). **Resolved**: by `7ed9e393` for the stale assignment; the state is now remembered per document, so a new document shows its own projection in the composition that brings it |
| C-10 | S1 | Mask and filter are kept by same-id wrapper recursion; blend is kept only on path envelopes; image and text envelopes keep only opacity and clip |
| C-11 | A2 | The platform decoder is tried before SVG sniffing; nested parse errors are swallowed by `catch (_: Exception)`; every nested document fills a document-cache LRU slot. **Resolved** for the slot: nested documents go through `NoProjectionCache`, which keeps nothing |
| C-12 | K1 | `RenderKoin` binds the public `VektorParser.Default` and `VektorPipeline.Default`, so the core projection cache is shared with render through an instance, not a Koin lookup |
| C-13 | §1.5 | `verification/consumers` is a composite build that substitutes five library modules. Konsist scans `jvm-kotlin`, `replay` and `perf`, not `jvm-java`, which has no Kotlin source |
| C-14 | §4 | `WriteScope.issues` (`writer/internal/inbound/Xml.kt:40`) was missing |

## 1. Module edges

`settings.gradle.kts:36-48` includes 13 projects. `build-logic` is an included build (`settings.gradle.kts:5`). The Xcode project `iosApp/` is not a Gradle module; it links the `vektor-samples` framework and hosts `MainViewController` from `vektor-samples/src/iosMain` (`iosApp/iosApp/ContentView.swift`).

### 1.1 Declared project dependencies

| # | Consumer | Provider | Configuration | Source set | Declared at |
| --- | --- | --- | --- | --- | --- |
| 1 | vektor-core | vektor-test-support | implementation (test) | commonTest | `vektor-core/build.gradle.kts:39` |
| 2 | vektor-core | vektor-build | implementation (test) | commonTest | `vektor-core/build.gradle.kts:40` |
| 3 | vektor-build | vektor-core | api | commonMain | `vektor-build/build.gradle.kts:38` |
| 4 | vektor-build | vektor-test-support | implementation (test) | commonTest | `vektor-build/build.gradle.kts:44` |
| 5 | vektor-build | vektor-build-ksp | ksp (`kspCommonMainMetadata`) | commonMain (generated) | `vektor-build/build.gradle.kts:224` |
| 6 | vektor-parser | vektor-core | implementation | commonMain | `vektor-parser/build.gradle.kts:23` |
| 7 | vektor-parser | vektor-build | implementation | commonMain | `vektor-parser/build.gradle.kts:24` |
| 8 | vektor-parser | vektor-test-support | implementation (test) | commonTest | `vektor-parser/build.gradle.kts:33` |
| 9 | vektor-render | vektor-core | api | commonMain | `vektor-render/build.gradle.kts:48` |
| 10 | vektor-render | vektor-parser | api | commonMain | `vektor-render/build.gradle.kts:57` |
| 11 | vektor-render | vektor-test-support | implementation (test) | commonTest | `vektor-render/build.gradle.kts:73` |
| 12 | vektor-render | vektor-build | implementation (test) | commonTest | `vektor-render/build.gradle.kts:74` |
| 13 | vektor-render | vektor-build | implementation (test) | jvmTest | `vektor-render/build.gradle.kts:77` |
| 14 | vektor-render | vektor-parser | implementation (test) | jvmTest | `vektor-render/build.gradle.kts:88` |
| 15 | vektor-compose | vektor-render | api | commonMain | `vektor-compose/build.gradle.kts:23` |
| 16 | vektor-compose | vektor-test-support | implementation (test) | commonTest | `vektor-compose/build.gradle.kts:32` |
| 17 | vektor-compose | vektor-build | implementation (test) | commonTest | `vektor-compose/build.gradle.kts:33` |
| 18 | vektor-samples | vektor-compose | implementation | commonMain | `vektor-samples/build.gradle.kts:25` |
| 19 | vektor-samples | vektor-build | implementation | commonMain | `vektor-samples/build.gradle.kts:26` |
| 20 | vektor-test-support | vektor-core | api | commonMain | `vektor-test-support/build.gradle.kts:33` |
| 21 | vektor-test-support | vektor-build | api | commonMain | `vektor-test-support/build.gradle.kts:43` |
| 22 | androidApp | vektor-samples | implementation | main | `androidApp/build.gradle.kts:15` |
| 23 | desktopApp | vektor-samples | implementation | main | `desktopApp/build.gradle.kts:10` |
| 24 | webApp | vektor-samples | implementation | commonMain | `webApp/build.gradle.kts:23` |
| 25 | vektor-test-support | `kotlin.test` (external) | **api** | **commonMain** | `vektor-test-support/build.gradle.kts:48` (C-01) |

Row 25 is external but listed because it puts a test library on the production classpath of a module that other modules consume only from test source sets. Every consumer of `vektor-test-support` is a `*Test` source set (rows 1, 4, 8, 11, 16), so the leak stays inside tests today.

Main-configuration graph, ignoring test edges: `vektor-test-support → {vektor-core, vektor-build, kotlin.test}`, `vektor-build → vektor-core`, `vektor-parser → {vektor-core, vektor-build}`, `vektor-render → {vektor-core, vektor-parser}`, `vektor-compose → vektor-render`, `vektor-samples → {vektor-compose, vektor-build}`, `{androidApp, desktopApp, webApp} → vektor-samples`.

### 1.1b Test-library edges (C-02)

| Consumer | Library | Source set | Declared at |
| --- | --- | --- | --- |
| core, build, parser, render, compose, samples | `libs.kotlin.test` | commonTest | `vektor-core/build.gradle.kts:34`, `vektor-build/build.gradle.kts:42`, `vektor-parser/build.gradle.kts:30`, `vektor-render/build.gradle.kts:70`, `vektor-compose/build.gradle.kts:29`, `vektor-samples/build.gradle.kts:40` |
| core, build, parser, render, compose | `libs.kotlinx.coroutinesTest` | commonTest | `vektor-core/build.gradle.kts:36`, `vektor-build/build.gradle.kts:43`, `vektor-parser/build.gradle.kts:31`, `vektor-render/build.gradle.kts:71`, `vektor-compose/build.gradle.kts:30` |
| compose, samples | `compose.uiTest` (opt-in experimental) | commonTest | `vektor-compose/build.gradle.kts:35`, `vektor-samples/build.gradle.kts:42` |
| render, compose, samples | `compose.desktop.currentOs` | jvmTest | `vektor-render/build.gradle.kts:82`, `vektor-compose/build.gradle.kts:40`, `vektor-samples/build.gradle.kts:45` |
| render | `libs.ktoml.core` | jvmTest | `vektor-render/build.gradle.kts:78` |
| konsist, conformance | `libs.kotlin.testJunit` | test | `vektor-konsist/build.gradle.kts:10`, `vektor-conformance/build.gradle.kts:18` |

There are no `testFixtures` source sets, although Konsist globs for them (`vektor-konsist/build.gradle.kts:23`). No `associateWith` is used anywhere; `vektor-build/build.gradle.kts:59` records why the friend wiring is manual.

### 1.2 Plugin edges

| Consumer | Plugin | Effect on edges | Declared at |
| --- | --- | --- | --- |
| every module | build-logic included build | plugin classpath | `settings.gradle.kts:5` |
| core, build, parser, render, compose, samples, test-support | `convention.kmp-library` | targets, `explicitApi()`, detekt tasks | `vektor-core/build.gradle.kts:4`, `vektor-build/build.gradle.kts:13`, `vektor-parser/build.gradle.kts:4`, `vektor-render/build.gradle.kts:5`, `vektor-compose/build.gradle.kts:4`, `vektor-samples/build.gradle.kts:4`, `vektor-test-support/build.gradle.kts:12` |
| vektor-build | `ksp` | generated commonMain source dir (`vektor-build/build.gradle.kts:36`) | `vektor-build/build.gradle.kts:14` |
| core, parser, render | `mokkery` (compiler plugin; only `*Test` sources import `dev.mokkery`) | test-only mocking | `vektor-core/build.gradle.kts:6`, `vektor-parser/build.gradle.kts:6`, `vektor-render/build.gradle.kts:9` |
| render, compose, samples, webApp, desktopApp, androidApp | `composeMultiplatform` + `composeCompiler` | Compose compiler on main and test | `vektor-render/build.gradle.kts:6-7`, `vektor-compose/build.gradle.kts:5-6`, `vektor-samples/build.gradle.kts:5-6`, `webApp/build.gradle.kts:5-6`, `desktopApp/build.gradle.kts:5-6`, `androidApp/build.gradle.kts:5-6` |
| vektor-samples | `kotlinSerialization` | serializable nav keys | `vektor-samples/build.gradle.kts:8` |
| build-ksp, conformance, konsist, desktopApp | `kotlinJvm` | JVM-only module | `vektor-build-ksp/build.gradle.kts:4`, `vektor-conformance/build.gradle.kts:7`, `vektor-konsist/build.gradle.kts:2`, `desktopApp/build.gradle.kts:4` |
| webApp | `kotlinMultiplatform` (no convention plugin) | js + wasmJs only | `webApp/build.gradle.kts:4` |
| androidApp | `androidApplication` | Android host | `androidApp/build.gradle.kts:4` |
| root | 8 plugins `apply false`; `spotless`, `detekt`, `binaryCompatibilityValidator` applied | `apiCheck` on five modules (`build.gradle.kts:186-193`) | `build.gradle.kts:10-24` |

The convention plugin is defined at `build-logic/src/main/kotlin/convention.kmp-library.gradle.kts`. It supplies the target set (lines 44-87), `explicitApi()` (52), the composition-test filter (100-108) and the per-module Analysis-API detekt tasks (138-195).

### 1.3 Compiler friend-path wiring

All in `vektor-build/build.gradle.kts`; every row grants `vektor-build` access to all `vektor-core` internals. Wired by `configureFriendPath` (86-98) inside `afterEvaluate` (100-218).

| Consumer compilation (source set) | Provider artifact | Flag | Declared at |
| --- | --- | --- | --- |
| `compileKotlinJvm` (jvmMain) | `vektor-core` `jvmJar` | `-Xfriend-paths` | `vektor-build/build.gradle.kts:105-117` |
| `compileKotlinMetadata` (commonMain) | `vektor-core` `allMetadataJar` | `-Xfriend-paths` | `vektor-build/build.gradle.kts:121-133` |
| `compileKotlinJs` (jsMain) | `vektor-core` js klib | `-Xfriend-modules` | `vektor-build/build.gradle.kts:137-149` |
| `compileKotlinWasmJs` (wasmJsMain) | `vektor-core` wasmJs klib | `-Xfriend-modules` | `vektor-build/build.gradle.kts:152-164` |
| `compileKotlinIosArm64` (iosMain) | `vektor-core` iosArm64 klib | `-friend-modules` | `vektor-build/build.gradle.kts:167-179` |
| `compileKotlinIosSimulatorArm64` (iosMain) | `vektor-core` iosSimulatorArm64 klib | `-friend-modules` | `vektor-build/build.gradle.kts:182-195` |
| `compileAndroidMain` (androidMain) | `vektor-core` Android compile jar | `-Xfriend-paths` | `vektor-build/build.gradle.kts:205-217` |

`evaluationDependsOn(":vektor-core")` (`vektor-build/build.gradle.kts:19`) makes those core tasks resolvable at configuration time. Test compilations get no friend flags.

#### 1.3.1 Friend symbols actually used (C-04)

`vektor-build` is the only module that imports a `core.*.internal` package: `core.model.internal.domain`, the document kernels. The parser, render and compose main sources import none. The first two symbols are members of `SvgDocument`; the others are top-level functions in `vektor-core/src/commonMain/kotlin/com/parsleyj/vektor/core/model/internal/domain/`. Each has a row in `config/konsist/edges.tsv`.

| Symbol | Declared at | Used by vektor-build at |
| --- | --- | --- |
| `SvgDocument.parentOf` | `model/SvgDocument.kt:32` | Name match only: `SvgReorder.kt:65` calls the public extension of the same name (`SvgEdits.kt:117`) |
| `SvgDocument.fromRoot` (companion) | `model/SvgDocument.kt:420` | `Build.kt:643,664` |
| `setAttrInternal` | `DocumentAttributeEdits.kt:19` | `SvgEdits.kt:33,61` |
| `nodeIdForSvgId` | `DocumentAttributeEdits.kt:45` | `SvgEdits.kt:61,76` |
| `getAttrInternal` | `DocumentAttributeEdits.kt:55` | `SvgEdits.kt:44,76` |
| `appendInternal` | `DocumentEdits.kt:17` | `SvgEdits.kt:89` |
| `removeInternal` | `DocumentEdits.kt:43` | `SvgEdits.kt:98` |
| `replaceInternal` | `DocumentEdits.kt:69` | `SvgEdits.kt:111` |
| `moveInternal` | `DocumentEdits.kt:100` | `SvgReorder.kt:22` |
| `parentContainerInternal` | `DocumentEdits.kt:168` | `SvgEdits.kt:117` |
| `indexInParentInternal` | `DocumentEdits.kt:178` | `SvgEdits.kt:123` |

The grant also opens the `internal` node constructors that `Build.kt` and `BuildDsl.kt` call (26 distinct ones, `checkpoints/p4-1-design.md`). K-20 does not report constructor calls, so they have no rows in the manifest.

`vektor-core` itself also calls `setAttrInternal` from `LoadAssets` (`core/internal/domain/LoadAssets.kt:149,179,201`) and `removeInternal` from the page views (`model/SvgPages.kt:116`), which are same-module uses.

### 1.4 Task, file-input and name edges

| Consumer | Provider / input | Kind | Declared at |
| --- | --- | --- | --- |
| `vektor-build` compilation, KSP, detekt, sources jars | `kspCommonMainKotlinMetadata` | task dependency | `vektor-build/build.gradle.kts:226-230` |
| `BuildTwinsProcessor` | `vektor-build` `internal annotation class DslTwin` (`vektor-build/src/commonMain/kotlin/com/parsleyj/vektor/build/internal/inbound/DslTwin.kt:9`) | **name edge by string literal** (C-05) | `vektor-build-ksp/src/main/kotlin/com/parsleyj/vektor/buildksp/BuildTwinsProcessor.kt:18` |
| root `check` | `spotlessCheck`, `:vektor-konsist:check`, five `apiCheck`s, every convention module's `detekt*` | task dependency | `build.gradle.kts:220-231`, `convention.kmp-library.gradle.kts:182-195` |
| `vektor-konsist` test | sources, API dumps and build scripts of 16 scanned modules (7 "production", `vektor-konsist/build.gradle.kts:15-17`; 3 consumer builds, `:18-19`; 6 more, `:20-22`); `config/konsist/K-*.txt` and `edges.tsv` | task inputs | `vektor-konsist/build.gradle.kts:28-60` |
| `vektor-conformance` test | `docs/conformance/svg11/*.toml`; every module's test sources | file-system reads | `vektor-conformance/src/main/kotlin/com/parsleyj/vektor/conformance/CatalogLoader.kt:62`, `CoverageScanner.kt:110`; the same files as task inputs, `vektor-conformance/build.gradle.kts:23-41` |
| detekt (root) | every convention module's `src/*Main` except test-support | source input | `build.gradle.kts:110-130` |
| detekt (per module, Analysis API) | module compilation classpath | task input | `convention.kmp-library.gradle.kts:138-195` |

### 1.5 Out-of-tree composite build (C-13)

`verification/consumers` is a separate Gradle build (`verification/consumers/settings.gradle.kts:11`), started with `-PvektorRoot=<worktree>`. It is not one of the 13 projects. Konsist scans `jvm-kotlin`, `replay` and `perf`, but not `jvm-java`.

| Consumer | Provider | Kind | Declared at |
| --- | --- | --- | --- |
| consumers build | worktree root | `includeBuild` + substitution of `vektor-core`, `vektor-build`, `vektor-parser`, `vektor-render`, `vektor-compose` | `verification/consumers/settings.gradle.kts:58-62` |
| consumers build | worktree `gradle/libs.versions.toml` | version catalogue | `verification/consumers/settings.gradle.kts:54` |
| `:jvm-kotlin` | vektor-render, vektor-build, `compose.uiText` | implementation | `verification/consumers/jvm-kotlin/build.gradle.kts:23-28` |
| `:jvm-java` | vektor-parser, vektor-build | implementation | `verification/consumers/jvm-java/build.gradle.kts:13-14` |
| `:replay` | vektor-render, vektor-build, `compose.uiText`, serialization-json | implementation | `verification/consumers/replay/build.gradle.kts:23-28` |
| `:perf` | vektor-render, vektor-build, vektor-compose, Compose runtime, ui, foundation and uiText, coroutines, serialization-json | implementation | `verification/consumers/perf/build.gradle.kts:25-34` |
| `:perf` | `composeCompiler` | compiler plugin (benchmark composables) | `verification/consumers/perf/build.gradle.kts:5` |

The replay and performance harnesses import only public symbols (`spliceSlots`, `VektorRasterizer`, `VektorParser`, `writeSvg`, edit lenses, and in `:perf` the `Vektor` composable).

## 2. Packages per module

"Public API" means the package contributes declarations to the committed `api/*.api` dumps. Test source sets are not listed. Package file counts are of the files git tracks in all main source sets, 2026-12-24.

### vektor-core

| Package | Files | Description | Surface |
| --- | --- | --- | --- |
| `com.parsleyj.vektor.core` | 5 | `VektorPipeline`, `loadAssets`/`AssetResolver`/`ImageDecoder`/`ImageRef`, issues, `writeSvg` (`SvgWriter.kt:47`), a11y accessors (`A11y.kt:18,32`) | Public API |
| `core.internal.di` | 1 | `CoreKoin` and its modules | Internal container |
| `core.internal.domain` | 9 | `LoadAssets`, `loadImage`, the `AssetSource` and `ImageCodec` ports, `FlowAbort` with its platform actuals, `SvgVocabulary` constants | Internal |
| `core.internal.outbound` | 1 | Adapters from `AssetResolver` and `ImageDecoder` to the ports | Internal |
| `core.geometry` | 6 | `Point`, `Rect`, `Size`, `Length`, `Affine`, `PreserveAspectRatio`, viewBox fit | Public API |
| `core.geometry.internal.domain` | 1 | Float helpers | Internal |
| `core.model` | 15 | `SvgNode` hierarchy, `SvgDocument`, `NodeId`, `Attribute`, pages | Public API plus internal members |
| `core.model.internal.domain` | 7 | Edit kernels, document rebuild, node rewriters, id index, attribute factory | Internal; the kernels are open to `vektor-build` (§1.3.1) |
| `core.paint` | 3 | Paint model, `Color` | Public API |
| `core.paint.internal.domain` / `.internal.inbound` | 4 / 2 | Paint projection, gradient and pattern resolution / CSS colour parsing | Internal |
| `core.path` | 5 | `PathData`, length functions, arcs, marker vertices | Public API |
| `core.path.internal.domain` | 3 | Path and stroke bounds, flattening, shape builders | Internal |
| `core.projection` | 8 | `Renderable` and its kinds, clip, mask and filter specs, `hitTest`, `SlotSplice` | Public API |
| `core.projection.internal.domain` | 31 | `ExpandUses`, the limits on what references create, projection walk, per-concern projections, `FilterGraphBuilder`, `ProjectionCache`, defs epoch, culling, hit tests per shape, `ToCanvas` | Internal |
| `core.style` | 23 | `Style`, property value types, `ResolvedStyle` | Public API |
| `core.style.internal.domain` | 3 | `CascadeStyle`, presentation-property table and accumulator, style defaults | Internal |
| `core.writer.internal.inbound` | 13 | SVG serialization | Internal |

### Other modules

| Module | Package | Files | Description | Surface |
| --- | --- | --- | --- | --- |
| vektor-build | `com.parsleyj.vektor` | 4 | `Build`, viewport helpers, edit lenses, reorder | Public API |
| vektor-build | `com.parsleyj.vektor.build` | 6 (+ KSP output) | DSL scopes | Public API plus internal |
| vektor-build | `com.parsleyj.vektor.build.internal.inbound` | 1 | `DslTwin` | Internal |
| vektor-parser | `com.parsleyj.vektor` | 1 | `VektorParser` | Public API |
| vektor-parser | `com.parsleyj.vektor.parser` | 5 | `CssPolicy`, `MediaSituation`, `UnknownPolicy`, `ParseResult`, `unsupportedFeatures` | Public API |
| vektor-parser | `com.parsleyj.vektor.parser.internal.di` | 1 | `ParserKoin` and its module | Internal container |
| vektor-parser | `com.parsleyj.vektor.parser.internal.inbound.svg` (+ `xml`, `css`, `handlers`, `coercion`) | 49 | XML pull cursor, admission, handlers, CSS cascade, source map | Internal |
| vektor-parser | `com.parsleyj.vektor.parser.internal.domain` | 3 | Conditional pruning, cascade application, data-attribute application | Internal |
| vektor-render | `com.parsleyj.vektor` | 4 | `VektorRasterizer`, `FontResolver`, `ImageFormat`, `RasterizeResult`, `ImageBitmap.encode` | Public API plus internal |
| vektor-render | `com.parsleyj.vektor.render` | 5 | `TreeRenderer`, `PreparedSvg`, `DefaultImageDecoder`, `reportUnresolvedFonts`, clip paths | Public API |
| vektor-render | `com.parsleyj.vektor.render.internal.di` | 1 | `RenderKoin`, its modules and the nested-SVG factories | Internal container |
| vektor-render | `com.parsleyj.vektor.render.internal.domain` | 14 | `ResolveNestedSvg`, `EmbeddedPictureCount`, `ProjectDocument`, `ReuseProjection` and the ports they call, effect triage and layer geometry, the Android effect plan, dropped Android effects and their warnings, colour and angle constants | Internal |
| vektor-render | `com.parsleyj.vektor.render.internal.inbound` | 1 | `SvgAwareImageDecoder`, the image decoder that calls `ResolveNestedSvg` | Internal |
| vektor-render | `com.parsleyj.vektor.render.internal.outbound` | 42 (commonMain + androidMain + skikoMain) | `ComposeCanvasRenderer`, text layout and drawing, font matching, brushes, image decoding and encoding, headless measurer, `PathTranslator`, effect and mask layers, dropped-effect report, adapters of the domain ports, `LoadFailures` (which calls of a load threw) | Internal |
| vektor-compose | `com.parsleyj.vektor.compose` | 10 | `Vektor`, `rememberSvgPainter`, `VektorViewState`, `SvgIssues`, slot, pointer, link and overlay types, `documentToCanvas` | Public API |
| vektor-compose | `com.parsleyj.vektor.compose.internal.inbound` | 13 | Slot host and input, pointer dispatch, tap and link boxes, prepared state, content fit, overlay drawing, instrumentation | Internal |
| vektor-compose | `com.parsleyj.vektor.compose.internal.domain` | 4 | Pointer capture, pointer mapping, overlay placement, view zoom | Internal |
| vektor-samples | `.samples` / `.samples.slots` | 48 / 14 | Demo app and slot demos | Mostly internal |
| vektor-test-support | `com.parsleyj.vektor.testsupport` | 6 | `svgDoc`, assertions, `IssueRecorder` | Public (test-only) |
| vektor-build-ksp | `com.parsleyj.vektor.buildksp` | 1 | `BuildTwinsProcessor` | Public provider |
| vektor-conformance | `com.parsleyj.vektor.conformance` | 3 (`src/main`) | `CatalogLoader`, `CoverageScanner`, `Requirement` | Tooling |

Hosts: `androidApp` (`MainActivity`), `desktopApp` (`main`), `webApp` (`webApp/src/webMain/kotlin/com/parsleyj/vektor/main.kt`), `iosApp` (Swift `ContentView`).
Every `internal` package of the five library modules is now one of the four roles `domain`, `inbound`, `outbound` and `di`, or a subpackage of one (ADR-0035). The tooling and host modules have none.

## 3. Invariants

Row IDs (D, P, J, S, A, R, C, K, plus W, F, E for the added rows) are referenced from §6. **Allowed symbols** are the declarations callers may use to reach the invariant; anything else that reaches it is an edge to justify in the manifest. **Fallback** names what restores baseline behaviour if the new owner misbehaves. "State" names mutable state only (§4).

### 3.1 Document model and edits

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| D1 | A document is an immutable value: every edit returns a new `SvgDocument`, untouched subtrees stay reference-equal | `SvgDocument` (`core/model/SvgDocument.kt:29`), kernels in `model/internal/domain/` (`DocumentAttributeEdits.kt:19-64`, `DocumentEdits.kt:17-178`) | build lenses; `applyCascadeUpdates` (`parser/internal/domain/CascadeApplication.kt`); `loadAssets` | None; persistent maps + `Lazy` | New instance per edit | `SvgDocumentTest`, `SvgDocumentBoundsTest`, `SvgReorderTest`, `DataAttributeEditTest` | Public: `SvgDocument` reads, lenses in `SvgEdits.kt:29-108`, `SvgReorder.kt:18-54`. Friend: the symbols in §1.3.1 | Delegate back to the `*Internal` kernels in `DocumentAttributeEdits.kt` and `DocumentEdits.kt` | `SvgDocument` has no `equals` override: identity equality, which R1 and C6 rely on |
| D2 | `parentOf`/`childIndexOf` stay consistent across set/append/remove/replace/move | same kernels, `rebuildRoot` (`model/internal/domain/DocumentRebuild.kt:62`) | `SvgEdits.kt`, `SvgReorder.kt` | Persistent maps patched per edit | Structural edit rebuilds the ancestor path | `SvgDocumentTest`, `SvgReorderTest` | Friend: `appendInternal`, `removeInternal`, `replaceInternal`, `moveInternal`, `parentContainerInternal`, `indexInParentInternal` | Delegate back to the `*Internal` kernels | `moveInternal` detaches then inserts (`DocumentEdits.kt:100-111`; `detachForMove` 119, `insertChildInternal` 143) |
| D3 | The SVG-id index is first-occurrence-wins and is carried over only when an edit cannot re-point an id | `SvgIdIndex` (`model/internal/domain/SvgIdIndex.kt:8-63`), `svgIdLazy` (`model/SvgDocument.kt:34`) | `nodeIdForSvgId` (`DocumentAttributeEdits.kt:45`), `getElementById` (`model/SvgDocument.kt:81`), typed accessors (90-380) | `Lazy<Map>` per document | Rebuilt when id sequences differ | `SvgIdIndexCarryTest`, `ElementIndexTest` | Public: `getElementById`. Internal: the typed accessors (`clipPathById` and its siblings). Friend: `nodeIdForSvgId` | Delegate back to `SvgIdIndex` build from scratch (always correct, slower) | |
| D4 | Attribute reads/edits are type-checked against the node first | `Attribute.narrow` (`model/Attribute.kt:42`), `setAttrInternal` (`DocumentAttributeEdits.kt:19`), `getAttrInternal` (55) | build `set`/`get` (`SvgEdits.kt:29,41,57,73`); `loadAssets` | None | n/a | `TypedByIdAccessorsTest`, `SvgNodeTest` | Public: `SvgDocument.set`/`get`. Friend: `setAttrInternal`, `getAttrInternal` | Delegate back to `setAttrInternal`/`getAttrInternal` | Mismatch throws `IllegalArgumentException` |
| D5 | DSL construction yields exactly one root and fresh node ids, equivalent to handwritten factories | `Build` (`vektor-build/.../Build.kt:105`), `build/BuildDsl.kt` | samples, test-support, tests | Builder scopes (§4) | Consumed by `Build.document` (`Build.kt:643,657`) | `BuildTest`, `BuildDslParityTest`, `DetachedFragmentBuildersTest`, `BuildSourceGuardTest` | Public: `Build`, DSL scopes, generated twins. Friend: `fromRoot` | Delegate back to `SvgDocument.fromRoot` with handwritten factories | Twins generated by KSP through the §1.4 name edge |
| D6 | Reorder keeps sibling order and index arithmetic correct; a no-op returns the same document | `SvgReorder.kt:18-73` | samples, editors | None | n/a | `SvgReorderTest` | Public: `move`, `bringToFront`, `sendToBack`, `raise`, `lower` | Delegate back to `moveInternal` | No-op identity at 69-71 |

### 3.2 Parsing, admission and serialization

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P1 | Parse runs XML scan, tree build, CSS cascade, conditional pruning, document wrap, in that order | `SvgParser.parse` (`parser/internal/inbound/svg/SvgParser.kt:101-135`) | `VektorParser.parse` (`VektorParser.kt:57`) | `ParseContext` per parse | n/a | `ParseTest`, `CssCascadeStagesTest`, `ConditionalPruneTest`, `SwitchCollapseTest` | Public: `VektorParser.parse`, `ParseResult`, `CssPolicy`, `MediaSituation`, `UnknownPolicy` | Delegate back to `SvgParser.parse` via `SvgParserFactory` (`parser/internal/di/ParserKoin.kt:15-18`) | `data-*` attributes are applied between the tree build and the cascade (117) |
| P2 | The XML cursor advances monotonically; entity expansion is bounded | `XmlPull` (`XmlPull.kt:59-108`) | `SvgParser`, handlers | Cursor fields, `expansionBudget` | n/a | `XmlPullEntityTest`, `SourceMapTest` | Internal only: `XmlPull` event API | Delegate back to `XmlPull` | Target inbound |
| P3 | Issues accumulate in emission order; lenient returns partial, strict throws on first error | `ParseContext`, `SvgParser.finalize` (145-156) | `VektorParser.parse`, `rasterizeSvg` | Issue list | n/a | `ParseTest`, `UnsupportedFeaturesTest` | Public: `ParseResult.issues`, `unsupportedFeatures` | Delegate back to `SvgParser.finalize` | |
| P4 | CSS is resolved at parse time; `CssPolicy.None` disables it; no selector survives into the document | `matchAndMerge` (`CssCascade.kt:234`), `applyCssCascade` (`SvgParser.kt:185`), applied by `applyCascadeUpdates` (`parser/internal/domain/CascadeApplication.kt:41`) | `SvgParser.parse` | Scratch folders | n/a | `CssCascadeStagesTest`, `CssStyleBlockParseTest`, `CssAttributeOperatorSelectorTest`, `MediaConditionTest`, `MediaSituationTest` | Public: `CssPolicy`, `MediaSituation` | Delegate back to `matchAndMerge` | Media conditions are checked at parse time too (`MediaConditions.kt`) |
| P5 | `<switch>` and conditional attributes are resolved after cascade, before document construction | `applyConditionalProcessing` (`parser/internal/domain/ConditionalProcessing.kt:62`) | `SvgParser.parse` (128) | None | n/a | `ConditionalEvaluatorTest`, `ConditionalPruneTest` | None public | Delegate back to `applyConditionalProcessing` | |
| W1 | Serialization is a pure function of the document; dropped constructs are reported, not thrown | `writeSvg` (`core/SvgWriter.kt:47`), `WriteScope` (`writer/internal/inbound/Xml.kt:36`) | public callers, replay harness | `WriteScope.issues` per call | n/a | `SvgWriterTest`, `SvgWriterProjectionTest`, `SvgWriterCorpusRoundTripTest`, `SvgWriterWellFormedTest` (all in vektor-parser tests) | Public: `writeSvg`, `SvgWriteResult` | Delegate back to `writeSvg` | Added row: area 3 names `SvgWriter`; the draft had no row |

### 3.3 Projection pipeline and caches

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| J1 | Stage order ExpandUses → CascadeStyle → ProjectGeometry is encoded only in `renderTree` | `VektorPipeline.renderTree` (`core/VektorPipeline.kt:80-89`) | render, compose, samples | None | n/a | `StageOrderContractTest` | Public: `VektorPipeline.renderTree`, `intrinsicBounds` (102), `toCanvas` (130) | Delegate back to `VektorPipeline.renderTree` | Order not in Koin |
| J2 | Subtree memo key is (post-cascade node, defs epoch, viewport bucket, parent CTM when the walk reads it, nearest viewport); null results are real entries; a part that holds a decoded picture or the text of one is never an entry; LRU bounded by number and by bytes | `ProjectionCache` (`projection/internal/domain/ProjectionCache.kt:55-162`), key 222 | `BasicShapesProjectGeometry.project` (`ProjectGeometry.kt:184-217`) | `map`, `lock`, `missCount` | Key change, LRU eviction | `IncrementalProjectionTest`, `ProjectionCacheLimitTest`, `PictureEditProjectionTest`, `PictureReleaseTest`, `DataCacheTest`, `CtmEditProjectionTest` | Internal only: `ProjectionCache.getOrComputeNullable` (109), `ProjectionKey` | Delegate back to `projectUncached` (`ProjectGeometry.kt:229`), i.e. capacity 0 | Defaults: 16 384 entries, 64 MB by `sizeInBytes`. Bypassed when `visited` is non-empty (`ProjectGeometry.kt:191-193`) and for the parts in `PictureParts`. The parent CTM is `null` in the key unless `ProjectionContext.readsParentCtm` holds (208-212) |
| J3 | The defs epoch changes when a node that another node's projection reads by id changes, so a value-equal referencing subtree misses | `DefsEpoch` (`projection/internal/domain/DefsEpoch.kt:65`), `computeDefsEpochForDoc` (123), `DefsEpochAccumulator` (135) | `ProjectGeometry.invoke` (142) | `nodes` | Recomputed per projection call | `DefinitionEditProjectionTest`, `DataCacheTest`, `IncrementalProjectionTest`, `PatternPaintSitesTest` | Internal only: `computeDefsEpochForDoc` | Delegate back to `computeDefsEpochForDoc` | **C-07, Resolved**: covers clipPath, mask, linear/radial gradient, pattern, filter, solidColor, marker, and the targets of textPath, tref and feImage. Compared by value, with the hash computed once |
| J4 | Culling uses a bucket that is a superset of the viewport; a different bucket recomputes | `ViewportCulling.bucketFor`/`isCulled` (`projection/internal/domain/ViewportCulling.kt:67,89-95`) | `ProjectGeometry.invoke` (159), `projectUncached` (229-249) | None | Different bucket = different key | `ViewportCulledProjectionTest`, `CtmEditProjectionTest` | Internal only | Delegate back to `ViewportBucket.None` (no culling, `ProjectionCache.kt:252-254`) | **C-06, Resolved** by `8684351a`: `isCulled` tests `parentCtm.apply(localBound)`, and under a viewport the parent CTM is now part of `ProjectionKey`, so an unchanged child is recomputed after an ancestor's transform changes. `CtmEditProjectionTest` moves a child into and out of a bucket this way (Q10) |
| J5 | Reference resolution is cycle-guarded by the visited-id set; clip children bypass memo, cull and effect wraps | `ProjectionScope.lower` (`projection/internal/domain/ProjectionScope.kt:26,106`), `ProjectionMode` | clip, mask, filter, marker projections | `visited` per call | n/a | `ClipResolutionTest`, `ClipResolutionUnitTest` | Internal only | Delegate back to `ProjectionScope.lower` | |
| J6 | `display:none` prunes the subtree before projection | `projectNode` (`ProjectGeometry.kt:256`, check 268-270) | `renderTree` | None | n/a | `DisplayNoneProjectionTest`, `DisplayNoneExpandUsesTest` | Internal only | Delegate back to `projectNode` | |
| J7 | Every leaf reads a fully resolved style, falling back to initial values | `InheritingCascadeStyle` (`style/internal/domain/CascadeStyle.kt:136`), `ResolvedStyle` | `renderTree`, leaf projections | None | n/a | `CascadeStyleTest`, `PresentationPropertyCascadeTest`, `ResolvedStyleTest` | Public: `ResolvedStyle`. Internal: `CascadeStyle` (65) | Delegate back to `InheritingCascadeStyle` | |
| J8 | Hit testing decides point-in-shape by fill rule and clip, in node-local space | `projection/HitTest.kt:20,43`, `projection/internal/domain/HitTesting.kt`, `projection/internal/domain/PointInPath.kt` | compose input | None | n/a | `HitTestTest`, `HitTestCoverageTest`, `PointInPathTest` | Public: `List<Renderable>.hitTest`, `hitTestAll` | Delegate back to `hitTest`/`hitTestAll` | Target verb HitTest (`HitTestPointer`) |
| F1 | Filter `in`/`result` names resolve against earlier results, last definition wins; `in2` uses the same rules | `buildGraph` (`projection/internal/domain/FilterGraphBuilder.kt:36`) | `FilterProjection.kt:136,154` | None | n/a | `FilterGraphResolutionTest` | Public: `FilterGraphSpec` (`projection/FilterSpec.kt:36`) as output only | Delegate back to `buildGraph` | Added row: area 4 names `FilterGraphBuilder` |

### 3.4 Slot splice

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| S1 | A replacement slot turns its element into an envelope with the marker inside | `spliceSlots` (`projection/SlotSplice.kt:115`), `MarkerInsertion` (174), `rewriteTarget` (246), `envelope` (326-383) | `SlotHostState.update` | Pass accumulators | Per call | `SlotSpliceTest`, `SlotsReferenceSpreadTest`, `SlotGeometryTest` | Public: `spliceSlots`, `SplicedTree`, `SlotMarker`, `SpliceAnchor` | Delegate back to `spliceSlots` (stays the replacement entry point) | **C-10**: path envelopes keep ctm, opacity, clip, blendMode (344-356); image and text envelopes keep ctm, opacity and clip only (no blend field, 358-378); mask and filter are kept by same-id wrapper recursion (332-334). A slot whose anchor lies inside a replaced element is not inserted and is reported in `consumedAnchors` (261-283) |
| S2 | The replacement box is `pathTightBounds(path) ?: node.bounds`; `elementBoxes` stores that box per marker | `envelope` (`SlotSplice.kt:326-383`), `elementMarkers` (313), `geometryBox` (608) | `SlotHost` measurement | None | n/a | `SlotSpliceTest` (`replace_uses_geometry_box_without_stroke`, `replace_group_uses_children_geometry_box_without_stroke`) | Public: `SplicedTree.elementBoxes` | Delegate back to `spliceSlots` | Stroke not added |
| S3 | Group geometry is the union of child local rectangles mapped by each child's CTM; the group transform is not applied twice | `geometryBox` (`SlotSplice.kt:608`) | `MarkerInsertion` | None | n/a | `SlotSpliceTest`, `SlotsReferenceSpreadTest` | Internal only | Delegate back to `geometryBox ?: node.bounds` | |
| S4 | Marker paint order, frames and clip chains come from one paint walk | `PaintWalk` (`SlotSplice.kt:543-605`) | `spliceSlots` | `frames`, `paintIndex`, `clipChains`, `chain` | Per call | `SlotPaintOrderTest`, `SlotClipTest` | Public: `SplicedTree` (65) fields | Delegate back to `spliceSlots` | |
| S5 | Unclipped slots lift ancestor clips unless a filter blocks it; masks, opacity, blend never lift | `ClipLifter` (`SlotSplice.kt:397`) | `spliceSlots` | `unliftable` | Per call | `SlotSpliceTest`, `SlotClipTest` | Public: `SplicedTree.unliftableClips` | Delegate back to `spliceSlots` | |

### 3.5 Assets and images

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| A1 | Loading walks the document in order, reads each unresolved reference once (resolver, then decoder; a repeated href is read again), and leaves failures unresolved with one warning each | `loadAssets` (`core/Images.kt:263`) over `LoadAssets` (`core/internal/domain/LoadAssets.kt:52-71`) | `rasterize` (`VektorRasterizer.kt:202`), `prepareSvg` (470) | None | Per call | `LoadAssetsTest`, `ImageAssetsTest`, `ImageLoadExceptionTest`, `PatternImageTileRenderTest`, `ImageRenderTest` | Public: `loadAssets`, `AssetResolver`, `ImageDecoder`, `DecodedImage` (219) | Delegate back to `loadAssets` | Sequential: one `resolve` then one `decode` per reference (`LoadAssets.kt:142-154`); tiles and feImage written back by lens (179, 201). A resolver or decoder that throws is a failure like any other, and the warning says why (`LoadImage.kt:29-57`); a cancelled caller ends cancelled, and an `Error` passes through |
| A2 | Nested SVG-in-image is limited to depth 4, and records whether it rasterized an SVG, or tried to | `SvgAwareImageDecoder` (`render/internal/inbound/SvgImageDecoding.kt:38-73`) over `ResolveNestedSvg` (`render/internal/domain/ResolveNestedSvg.kt:35`) | `rasterize`, `prepareSvg`, `imageDecoder` | `depth` per chain; `decodedSvg` `@Volatile` (52-54); `nestedRasterizer` (56) | New decoder per level with `depth + 1` (`ResolveNestedSvg.kt:68`) | `SvgImageDecodingTest`, `ResolveNestedSvgTest` | Public: `ImageDecoder`, `DefaultImageDecoder` (`render/ImageDecoding.kt:15`). Internal: `SvgAwareImageDecoder`, `ResolveNestedSvg` | Delegate back to `DefaultImageDecoder` plus the baseline `SvgAwareImageDecoder` | **C-11**: platform decode first (63); guard at `ResolveNestedSvg.kt:50` (`MAX_SVG_IMAGE_DEPTH`, 124); parse failure swallowed by `catch (_: Exception)` (`render/internal/outbound/NestedSvgBindings.kt:31`). Of a nested document's issues only the errors and the warnings for images whose loading threw reach the caller (`NestedSvgBindings.kt:66-70`). Each nested document is new, so it misses R1 and took an LRU slot; `NoProjectionCache` now stands in for the cache there |
| A3 | An `<image>` is `Unresolved` until loaded; renderers draw only keys they recognize | `ImageRef` (`Images.kt:22`), `ComposeCanvasRenderer.drawImage` (`render/internal/outbound/ComposeCanvasRenderer.kt:157`) | projection, renderer | None | Loaded doc is a new value | `ImageRenderTest`, `ImageAssetsTest` | Public: `ImageRef` | Delegate back to `ComposeCanvasRenderer.drawImage` | Unknown `CustomKey` paints nothing |
| A4 | `AssetResolver` returns nullable bytes from a suspending call; chaining is first non-null | `AssetResolver` (`Images.kt:81-96`), `DataUriAssetResolver` (143) | render, compose callers | None | n/a | `ImageAssetsTest` | Public: `AssetResolver`, `chain`, `DataUriAssetResolver` | Delegate back to `AssetResolver.chain` | The port `AssetSource` (Flow) adapts to this: `ResolverAssetSource` (`core/internal/outbound/AssetBindings.kt:23`) calls `resolve` once per collection |
| E1 | Bitmap encoding is a platform actual behind one expect | `encodeImage` (`render/internal/outbound/EncodeImage.kt:26`), `ImageBitmap.encode` (`VektorRasterizer.kt:707`) | `rasterizeToPng`, public callers | None | n/a | `EncodeImageTest` (render jvmTest) | Public: `ImageBitmap.encode`, `ImageFormat` | Delegate back to `encodeImage` actuals | Added row: area 6 names `EncodeImage` |

### 3.6 Rasterization and text

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| R1 | The whole-document projection cache is keyed by document identity, resolver token, viewport and element limit, with a per-entry font check and an LRU bounded by number and by bytes; the tree of a load in which a call threw is not stored | Port `DocumentProjectionCache` (`render/internal/domain/DocumentProjectionContracts.kt:22`), key 106; `InMemoryDocumentProjectionCache` (`render/internal/outbound/DocumentProjectionBindings.kt:43`) | `rasterize` (`VektorRasterizer.kt:184-215`) through `ReuseProjection` and `ProjectDocument` | `map`, `lock`, `missCount` | Key mismatch, font-resolver mismatch on font-dependent entries, LRU; a drawing over the limit in bytes is not stored | `DocumentProjectionCacheTest`, `ImageLoadExceptionTest`, `DocumentProjectionCachePortTest`, `InMemoryDocumentProjectionCacheTest` | Internal only: `get` (28), `put` (38), `KeptProjection`, `DocProjectionKey` | Delegate back to the miss path (`loadAssets` + `renderTree`), i.e. capacity 0 | **C-08**: `viewport` is always `null` at baseline; the caller's `imageDecoder` is not keyed, so a hit can reuse a tree loaded with another decoder; a hit skipped the load and pipeline issue reports (only the dropped-effect report ran on both paths) — **Resolved** for the issues: the entry keeps them (`KeptProjection`) and a hit reports them again; with a custom decoder `dependsOnFonts` is always false (`VektorRasterizer.kt:210`). Defaults: 64 entries, 64 MB by `drawingSizeInBytes` |
| R2 | Path translation is confined to one draw pass, LRU-bounded; cached `Path`s are shared, never mutated | `PathTranslator` (`render/internal/outbound/PathTranslator.kt:42-65`), one per `ComposeCanvasRenderer.draw` (`render/internal/outbound/ComposeCanvasRenderer.kt:88`), held by its `CanvasDrawSession` (752-757) | draw helpers | `cache` | Per draw | `PathTranslatorTest`, `PathTranslatorCacheTest`, `PathTranslatorConcurrencyTest`, `RendererPerDrawCacheTest` | Internal only | Delegate back to a fresh uncached translation per path | |
| R3 | The headless measurer is platform-specific: Skiko shares one lazy measurer, Android returns null and skips text with a warning | `platformTextMeasurer` (`render/internal/outbound/TextMeasure.kt:37`; skiko 29; Android 12) | `rasterize`, `draw` | Skiko `sharedMeasurer` | Process lifetime | `TextRenderTest`, `TextLayoutTest`, `HeadlessJvmRasterizeTest` | Public: `PreparedSvg.drawCanvasTree(TextMeasurer)`. Internal: `platformTextMeasurer` | Delegate back to `platformTextMeasurer` | Compose passes `rememberTextMeasurer()` |
| R4 | Font matching walks the family list: resolver hit, generic, default; all-miss named runs warn once | `matchFontFamily` (`render/internal/outbound/FontMatching.kt:75`), `parseFontFamilyList` (57), `reportUnresolvedFonts` (`render/FontMatching.kt:19`) | text layout | `FamilyList` scratch | Per call | `FontMatchingTest`, `FontResolverRenderTest`, `FontResolverCompositionTest` | Public: `FontResolver` (`FontResolver.kt:14`), `fontResolverOf` (27), `reportUnresolvedFonts` | Delegate back to `matchFontFamily` | |
| R5 | In `rasterizeSvg`, parse issues are replayed before render issues, never twice | `rasterizeSvg` (`VektorRasterizer.kt:349-379`) | public callers | None | n/a | `RasterizeSvgTest` | Public: `rasterizeSvg`, `rasterizeSvgTo` (395) | Delegate back to `rasterizeSvg` | Parse issues go straight to `onIssue` (346) |
| R6 | A `Renderable`'s `ctm` is node-local; nesting composes; text bounds are glyph-less estimates | `ComposeCanvasRenderer.draw` (`render/internal/outbound/ComposeCanvasRenderer.kt:88-104`), `projectText` (`ProjectGeometry.kt:458-496`) | render, compose | None | n/a | `RenderableBoundsTest`, `TextRenderTest` | Public: `TreeRenderer` (`TreeRenderer.kt:19`), `Renderable` | Delegate back to `ComposeCanvasRenderer` | |
| R7 | Output geometry is size × density minus padding; excessive padding warns and draws nothing | `computeOutputGeometry` (`VektorRasterizer.kt:571`), `rasterize` (157, 172-181) | rasterize entries | None | n/a | `DensityPaddingRasterizeTest` | Public: `rasterize`, `rasterizeTo` (237), `rasterizeToPng` (274) | Delegate back to `computeOutputGeometry` | |

### 3.7 Compose display, slots and input

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| C1 | The splice is reused only when tree identity, fit, request and layers all match | `SlotHostState.update` (`compose/internal/inbound/SlotHost.kt:114-138`) | `SlotHost` (163) | `published`, `declared`, `lastTree`, `lastRequest`, `last` | Any input changes | `SlotRecompositionTest`, `SlotGeometryTest`, `SlotAnimationTest`, `SlotLifecycleTest` | Public: `Vektor` slot overloads (`compose/Vektor.kt:186, 617`). Internal: `SlotHost`, `publishedFrame` (225) | Delegate back to `spliceSlots` on every frame (memo off) | Dispose resets `declared` (177-179) |
| C2 | Slot hit shapes are memoized per marker, rebuilt on clip-chain or box change, retained only for declared markers | `SlotHitShapes` (`compose/internal/inbound/SlotInput.kt:65-103`) | `SlotHost` layout | `shapes` | `shapeFor` mismatch (74-97), `retain` (100) | `SlotInputTest`, `SlotClipTest`, `SlotDispatchTest` | Internal only | Delegate back to rebuilding the shape in `shapeFor` each call | |
| C3 | Slot pose prefers explicit geometry, needs a published frame, maps box space to screen | `slotPose` (`compose/internal/inbound/SlotHost.kt:521`), `slotTransform`/`slotBounds` (`compose/VektorViewState.kt:61, 67`) | view-state queries, layout | None | Frame or fit change | `SlotGeometryTest`, `SlotsReferenceSpreadTest` | Public: `VektorViewState.slotBounds`, `slotTransform`, `rememberVektorViewState` (79) | Delegate back to `slotPose` | Box placement is in the domain (`overlayPlacement`); `slotPose` stays inbound because it reads `SlotEntry` |
| C4 | Pointer capture is per pointer id; the child painted on top receives a change first | `PointerCapture` (`compose/internal/domain/PointerCapture.kt:12-75`), `hitZIndex` (`compose/internal/inbound/SlotInput.kt:134`) | `svgPointerInput` (`compose/internal/inbound/SvgPointer.kt:84`), slot and tap boxes | `capturedNodes` | Down/up/cancel | `PointerCaptureTest`, `PointerDispatchTest`, `PointerConsumptionTest`, `SlotInputTest` | Public: `SvgPointerEvent` (`compose/SvgPointer.kt:46`), `SvgPointerKind` (10). Internal: `svgPointerInput`, `hitZIndex` | Delegate back to `PointerCapture` + `hitTest` (J8) | Capture is in the domain; the hit order reads `SlotFrame` and stays inbound |
| C5 | The issue sink is snapshot-backed, so reading it in composition subscribes | `SvgIssues` (`SvgIssues.kt:44-62`), `rememberSvgIssues` (75) | `Vektor(onIssue = issues::report)` | `backing` | Appends, `clear` | `SvgIssuesTest`, `RememberSvgIssuesTest` | Public: `SvgIssues`, `rememberSvgIssues` | Delegate back to `SvgIssues` | |
| C6 | The prepared document is a state remembered per document: first a projection with the pictures the last load decoded for the same references, then the loaded one; the font resolver joins the keys only after a load depended on it | `producePreparedSvg` (`compose/internal/inbound/PreparedSvgState.kt:109-138`), `PictureLoad` (`compose/internal/inbound/LoadedPictures.kt:58`) | `compose/Vektor.kt:242`, `compose/SvgPainter.kt:125` | `lastLoad` (115), `state` (123) | Document, resolver, conditional font key | `RememberSvgPainterTest`, `RememberSvgPainterCompositionTest`, `PreparedSvgTest`, `PreparedSvgReplacementTest`, `PreparedSvgCancellationTest`, `DocumentChangeTest` | Public: `Vektor`, `rememberSvgPainter` (`compose/SvgPainter.kt:110`), `PreparedSvg` (`PreparedSvg.kt:30`). Internal: `producePreparedSvg` | Delegate back to `loadAssets` / `VektorRasterizer.prepareSvgUnloaded` | **C-09** **Resolved**: a cancelled load no longer assigns (Q2), the state never holds another document, and an unchanged document is not projected again when the caller recomposes |

### 3.8 DI containers

| ID | Invariant | Owner | Callers | State | Invalidation | Tests | Allowed symbols | Fallback delegation | Notes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| K1 | Each processing module owns one isolated Koin container; no Koin lookup crosses modules; Koin never public | `CoreKoin` (`core/internal/di/CoreKoin.kt:83`), `ParserKoin` (`parser/internal/di/ParserKoin.kt:28`), `RenderKoin` (`render/internal/di/RenderKoin.kt:88`) | `VektorPipeline.Default` (`VektorPipeline.kt:136-141`), `VektorParser.Default` (`VektorParser.kt:66`), `VektorRasterizer.Default` (`VektorRasterizer.kt:515-520`) | Koin singletons incl. both caches | Process lifetime | `CoreModuleGraphTest`, `ParserModuleGraphTest`, `ParserBindingTest`, `RenderModuleGraphTest` | Public: the three `Default` instances only | Delegate back to the current module declarations (`CoreKoin.kt:31-72`, `ParserKoin.kt:15-18`, `RenderKoin.kt:44-77`) | **C-12**: `RenderKoin.kt:46-47` binds `VektorParser.Default` and `VektorPipeline.Default`, so the `CoreKoin` `ProjectionCache` (40) is shared with render through an instance |

## 4. Mutable state

Every production field-level `var`, mutable collection, lock or cache outside a function body. Category (Q6): **shared** = survives one operation and can be seen by more than one caller; **held** = caller- or composition-held state; **scratch** = confined to one operation, never escapes.

### vektor-core

| Owner (file:line) | Members (file:line) | Kind | Category | Lifetime |
| --- | --- | --- | --- | --- |
| node id counter (`model/NodeId.kt:9`) | `nodeIdCounter: AtomicLong` | atomic counter | shared | Process-wide |
| `ProjectionCache` (`projection/internal/domain/ProjectionCache.kt:55`) | `map` (73), `lock` (80), `missCount` (83), `keptBytes` (86) | cache + lock + counters | shared | `CoreKoin` single (`CoreKoin.kt:40`), also reached from render (K1) |
| `FirstRead` (`core/internal/domain/LoadImage.kt:106`) | `read` (107), `abort` (109) | vars | scratch | Per asset read |
| `SharedFields` (`paint/internal/domain/GradientResolution.kt:260`) | 261-264 | vars | scratch | Per gradient chain |
| `GradientChainAccumulator` (`paint/internal/domain/GradientResolution.kt:295`) | 297-313 | vars | scratch | Per gradient |
| `PatternChainAccumulator` (`paint/internal/domain/PatternResolution.kt:146`) | 147-154 | vars | scratch | Per pattern |
| `MarkerWalkAccumulator` (`path/MarkerVertices.kt:170`) | 171-191 | list + vars | scratch | Per marker walk |
| `BoundsAccumulator` (`path/internal/domain/PathBounds.kt:407`) | 408-412 | vars | scratch | Per bounds walk |
| `FlattenedPath` (`path/internal/domain/PathFlattening.kt:54`) | 55-58 | list + vars | scratch | Per length computation |
| `MiterAccumulator` (`path/internal/domain/ShapeGeometry.kt:205`) | 208-211 | vars | scratch | Per miter bounds |
| `JoinWalker` (`path/internal/domain/ShapeGeometry.kt:240`) | 241-249 | vars | scratch | Per join walk |
| `DefsEpoch` (`projection/internal/domain/DefsEpoch.kt:65`) | `nodes` (72), `unequal` (76) | vars | shared | Per cache key; `nodes` is only ever replaced by an equal list, `unequal` is the last list with the same hash that was not equal |
| `DefsEpochAccumulator` (`projection/internal/domain/DefsEpoch.kt:135`) | `nodes` (138), `targetIds` (139) | list + set | scratch | Per epoch |
| `Expansion` (`projection/internal/domain/UseExpansionLimits.kt:68`) | 73-78 | vars | scratch | Per `ExpandUses` run |
| `TextPaints` (`projection/internal/domain/TextPaints.kt:30`) | `box` (37, lazy), `referring` (40) | lazy + cache | scratch | Per `<text>` projection |
| `PenCarry` (`projection/internal/domain/TextFlattening.kt:214`), `CharPositioning` (228) | 215-218; `consumed` (235) | vars | scratch | Per text run |
| `MarkerInsertion` (`projection/SlotSplice.kt:174`) | 178-190 | collections | scratch | Per splice |
| `ClipLifter` (`projection/SlotSplice.kt:397`) | `unliftable` (400) | set | scratch | Per splice |
| `PaintWalk` (`projection/SlotSplice.kt:543`) | 547-551 | maps + list | scratch | Per splice |
| `StyleAccumulator` (`style/internal/domain/PresentationProps.kt:683`) | 51 vars (684-734) | vars | scratch | Per merge / fold |
| `WriteScope` (`writer/internal/inbound/Xml.kt:36`) | `issues` (40) | list | scratch | Per `writeSvg` (C-14) |

### vektor-build, vektor-parser

| Owner (file:line) | Members | Category | Lifetime |
| --- | --- | --- | --- |
| `DocumentScope`, `ContainerScope`, `TextScope`, `GradientScope` (`build/BuildDsl.kt:39,92,132,179`); `PathScope` (`build/PathBuild.kt:33`); `TransformScope` (`build/TransformBuild.kt:11`); `StyleScope` (`build/StyleBuild.kt:24`) | one var or list each | scratch | One DSL block |
| `CharCursor` (`parser/internal/inbound/svg/xml/CharCursor.kt:18`), `SpecificityAccumulator` (`CssCascade.kt:52`), `StyleCascadeFolder` (`CssCascade.kt:315`), `SelectorScanner` (`CssStyleSheet.kt:397`), `StopStyleAccumulator` (`GradientPatternHandlers.kt:282`), `SolidColorStyleAccumulator` (`GradientPatternHandlers.kt:356`) | vars | scratch | Per parse / selector / element |
| `ParseContext` (`parser/internal/inbound/svg/handlers/ParseContext.kt:121`) | 137, 145, 148, 149, 161, 162, 163, 173, 192, 203, 204, 205 | scratch | One per `SvgParser` (per document) |
| `ElementContext` (`parser/internal/inbound/svg/css/CssSelectorModel.kt:245`) | `fontSize`, found on demand | scratch | One per element of a parse |
| `XmlPull` (`parser/internal/inbound/svg/xml/XmlPull.kt:59`) | 62-108 | scratch | Per parse |

### vektor-render

| Owner (file:line) | Members (file:line) | Kind | Category | Lifetime |
| --- | --- | --- | --- | --- |
| `InMemoryDocumentProjectionCache` (`render/internal/outbound/DocumentProjectionBindings.kt:43`) | `map` (46), `lock` (47), `missCount` (48), `keptBytes` (49) | cache + lock + counters | shared | `RenderKoin` single (`RenderKoin.kt:49`) |
| Skiko measurer (`skikoMain/.../internal/outbound/TextMeasure.skiko.kt:10`) | `sharedMeasurer` (lazy) | lazy singleton | shared | Process-wide on Skiko |
| `ComposeCanvasRenderer` (`render/internal/outbound/ComposeCanvasRenderer.kt:87`) | `textLock` (68, file-level) | lock | shared | Process-wide |
| `SvgAwareImageDecoder` (`render/internal/inbound/SvgImageDecoding.kt:38`) | `decodedSvg` (52-54, `@Volatile`), `nestedRasterizer` (56) | vars | scratch (Q7) | One outer load |
| `PathTranslator` (`render/internal/outbound/PathTranslator.kt:42`) | `cache` (43) | cache | scratch | One draw pass |
| `LetterPainter` (`render/internal/outbound/LetterPainter.kt:37`) | `box` (57, lazy) | lazy | scratch | One text in one draw pass |
| `LineMeasurer` (`render/internal/outbound/TextMeasure.kt:89`) | `kept` (92), `halfLineGaps` (93) | cache | scratch | One draw pass |
| In `render/internal/outbound/`: `FamilyList` (`FontMatching.kt:21`), `GroupExtent` (`TextLayoutHorizontal.kt:138`), `PenAccumulator` (`TextLayoutHorizontal.kt:229`), `VerticalPenAccumulator` (`TextLayoutVertical.kt:85`), `GlyphWalker` (`TextPathLayout.kt:161`) | pens, cursors, lists | vars + lists | scratch | Per layout |
| `IssueCollector` (`VektorRasterizer.kt:680`) | `collected` (683) | list | scratch | Per `rasterize` |
| `LoadFailures` (`render/internal/outbound/LoadFailures.kt:16`) | `noted` (17), `reported` (18) | vars | scratch | One load; for a nested SVG the document cache keeps it as part of the key's resolver |

### vektor-compose (field-level and `remember`-held, Q1)

| Owner (file:line) | Members (file:line) | Category | Lifetime |
| --- | --- | --- | --- |
| `SlotHostState` (`compose/internal/inbound/SlotHost.kt:95`) | `published` (97), `declared` (101), `hitShapes` (104), `lastTree` (106), `lastRequest` (107), `last` (108) | held | Per `VektorViewState` / `Vektor` |
| `SlotIssueReporter` (`compose/internal/inbound/SlotHost.kt:244`) | `reported` (247) | held | Per composition |
| `SlotHitShapes` (`compose/internal/inbound/SlotInput.kt:65`) | `shapes` (66) | held | Per `SlotHostState` |
| `SvgIssues` (`SvgIssues.kt:44`) | `backing` (45) | held | `rememberSvgIssues` |
| `VektorViewState` (`compose/VektorViewState.kt:28`) | `viewTransform` (34), `fit` (37), `slotHost` (40) | held | `rememberVektorViewState` |
| `PointerCapture` (`compose/internal/domain/PointerCapture.kt:12`) | `capturedNodes` (13) | held | Per pointer-input node |
| `VektorInstrumentation` (`compose/internal/inbound/VektorInstrumentation.kt:12`) | `templateDraws` (14), `projections` (18), `splices` (22) | held | Per composition-local instance |
| `producePreparedSvg` (`compose/internal/inbound/PreparedSvgState.kt:115,123`) | `lastLoad`, with the pictures it decoded; `state` | held | Per call site; `state` per document |
| `Vektor` (`compose/Vektor.kt:251, 291-293`) | `rememberTextMeasurer()`; `flashStarts`, `prevSnapshot`, `nowNanosState` | held | Per call site |

### Samples, test-support, build-ksp

| Owner (file:line) | Members | Category | Lifetime |
| --- | --- | --- | --- |
| `Counter`, `FrameStats` (`samples/slots/SlotProbes.kt:24,45`) | `value` (25), `fps` (46) | held | Demo only |
| `IssueRecorder` (`testsupport/IssueRecorder.kt:27`) | `collected` (28) | scratch | Test only |
| `BuildTwinsProcessor` (`buildksp/BuildTwinsProcessor.kt:64`) | `done` (68), `fileLines` (69) | scratch | One KSP round set |

## 5. Open questions

| # | Question | Status | Answer / evidence that would settle it |
| --- | --- | --- | --- |
| 1 | Count `remember`-held Compose state as owned state? | Settled | Yes. It is listed in §4 as **held** and owned by the Compose interaction owner (O8) |
| 2 | Can a cancelled `producePreparedSvg` load still assign? | **Resolved** by `7ed9e393` | No longer; `PreparedSvgReplacementTest` and `PreparedSvgCancellationTest` pin it. See below |
| 3 | Is the Koin container an owner? | Settled | The container owns bindings only (assembly, O9). Each cache's state is owned by its class under the memory owner (O5) |
| 4 | Is `webApp/src/webMain` compiled? | Settled | Yes. Kotlin is 2.4.21 (`gradle/libs.versions.toml:23`), and since 2.2.20 the default hierarchy template (applied implicitly, since `webApp/build.gradle.kts` names no template) has a `web` group over js + wasmJs. The host's only entry point is in `webMain`, and both distributions built from it start in a browser (`checkpoints/p5-2-design.md`) |
| 5 | Is `skikoMain` a main source set? | Settled | Yes. It is the intermediate group "skiko" over jvm, js, wasmJs and iOS, from `applyDefaultHierarchyTemplate` (`vektor-render/build.gradle.kts:34-44`) |
| 6 | Separate scratch accumulators? | Settled | Done: §4 Category column |
| 7 | Is `@Volatile decodedSvg` enough? | Settled | Yes at baseline. `loadAssets` decodes sequentially in the caller's coroutine (`LoadAssets.kt:142-154`); `decodedSvg` is written by that outer decoder and read after `loadAssets` returns (`VektorRasterizer.kt:210,472`); each nested level uses its own instance (`ResolveNestedSvg.kt:68`). `LoadAssets` kept the sequential loop. The flag becomes insufficient only if it ever decodes in parallel; then use an atomic flag or a returned value |
| 8 | Keep samples and test-support? | Ruling | Keep, marked non-shipped. Both are Konsist-scanned (`vektor-konsist/build.gradle.kts:20-22`), and test-support carries edge 25 |
| 9 | Conformance and Konsist only in §1? | Ruling | Kept as tooling; conformance's `src/main` package is now listed in §2 |
| 10 | Can a child hit a null culled under its ancestor's old CTM (J4)? | **Resolved** by `8684351a` | It could. The parent CTM is now a key axis whenever a viewport is active or the document uses a non-scaling stroke, and the root viewBox is always one. `CtmEditProjectionTest` compares the cached re-projection with an uncached one for a child moved into and out of the bucket |
| 11 | Does a `DocumentProjectionCache` hit with a different `imageDecoder` serve the wrong tree (R1)? | Open | Needs a unit test: rasterize the same document twice with two decoders that decode differently, and assert the second result. The issue list on a hit is asserted by `CachedDrawingIssuesTest` |

### Q2: `producePreparedSvg` stale assignment

The code at the time: `produceState(initialValue = prepareSvgUnloaded(...), document, assetResolver, fontKey) { ...; val loaded = VektorRasterizer.prepareSvg(...); value = loaded; stamp.value = LoadStamp(...) }` (`compose/internal/inbound/PreparedSvgState.kt:62-75`). From the runtime bytecode, `produceState` is one unkeyed `remember { mutableStateOf(initialValue) }` plus `LaunchedEffect(k1, k2, k3)`, and `ProduceStateScopeImpl.setValue` writes straight to that `MutableState` without checking `isActive`.

**Resolved** by `7ed9e393`: every resolver call in `loadAssets` is followed by a cancellation check, now in `ResolverAssetSource` (`core/internal/outbound/AssetBindings.kt:49`), so a cancelled load throws before `value = loaded` (73). The load takes no decoder from the caller, so the resolver is the only caller code it suspends in. The table and the paragraph after it describe the code before that commit.

| Case | Can the cancelled load assign? | Why |
| --- | --- | --- |
| Built-in `DataUriAssetResolver` + `DefaultImageDecoder` | No | Nothing suspends, so the producer runs on the composition thread with no point at which the key change can interleave |
| Custom resolver/decoder whose suspensions are all cancellable (`suspendCancellableCoroutine`, `withContext`, `delay`, `Deferred.await`) | No | Prompt cancellation: the resumption throws `CancellationException`, so `value = loaded` (73) is never reached |
| Custom resolver/decoder that resumes from a non-cancellable suspension after the cancel (`suspendCoroutine` callback bridge, `withContext(NonCancellable)`) and then returns normally | **Yes** | `prepareSvg` returns; lines 73-74 run unguarded on the shared state |

Effect before the fix: with A → B, if stale A finished after B, A was shown under key B and `stamp` recorded A, until the next key change.
Separately and deterministically, after a key change the previous *loaded* document stayed visible until the new load assigned. **Resolved** (C-09): the state is remembered per document, so it never holds another one.

**Tests**, both in `vektor-compose/src/commonTest` with `runComposeUiTest`:
1. `PreparedSvgReplacementTest`: document A waits on a gated resolver, document B has no image. The key goes from A to B, then the gate opens. B stays shown, with a cancellable gate (`CompletableDeferred.await()`) and with a non-cancellable one (`withContext(NonCancellable)`).
2. The same class covers A → B → A while A's first load waits: A is loaded again (two resolver calls); it is shown without its picture until the gate opens, and with it after.
3. `PreparedSvgCancellationTest`: records every composition after the switch and asserts that A never appears under key B.

## 6. Owners per area

One accountable owner per area, in the refactor's area order. Packages follow ADR-0035 (`<area>.internal.{domain,inbound,outbound,di}`) and are the ones that exist on 2026-12-24; where a name proposed at the review was not used, the row says so. Each §3 row maps to exactly one owner.

| # | Area (baseline types) | Accountable owner (module · package · ADR-0035 role) | Keeps | Moves | Owned rows |
| --- | --- | --- | --- | --- | --- |
| O1 | Core model: `SvgDocument`, `NodeId`, `SvgIdIndex`, `Length` | vektor-core · `core.model.internal.domain` (`DocumentAttributeEdits`, `DocumentEdits`, `DocumentRebuild`, `SvgIdIndex`) · domain | Public `SvgDocument`/`SvgNode` surface; the friend symbols of §1.3.1 as the only cross-module edit surface | Done: the edit kernels and `SvgIdIndex` left `SvgDocument.kt`. They stayed functions and one index class in the `model` area; no `core.document` package was made | D1, D2, D3, D4 |
| O2 | Build: `Build`, `SvgEdits`, `SvgReorder`, `BuildTwinsProcessor` | vektor-build · `com.parsleyj.vektor` and `com.parsleyj.vektor.build` (public API), `build.internal.inbound` (`DslTwin`) · public API and inbound | Public DSL, lenses, reorder; KSP processor | Nothing more: the lenses call the O1 kernels directly. The proposed `CreateDocument` and `EditDocument` were not made, and there is no `build.internal.domain` | D5, D6 |
| O3 | Parser and writer: `VektorParser`, `SvgParser`, `XmlPull`, `CssCascade`, `ParseResult`, `SvgWriter` | vektor-parser · `parser.internal.inbound.svg` (XML pull, handlers, coercion, CSS text and matching, the pipeline) with `parser.internal.domain` (conditional pruning, cascade and data-attribute application); vektor-core · `core.writer.internal.inbound` (writer) · inbound | `VektorParser`, `ParseResult`, `writeSvg` | Model-only passes (conditional pruning, cascade and data-attribute application) into `parser.internal.domain` | P1, P2, P3, P4, P5, W1 |
| O4 | Scene: `VektorPipeline`, `CascadeStyle`, `FilterGraphBuilder`, `Renderable`, hit test, `SlotSplice` | vektor-core · `core.projection.internal.domain` with `core.style.internal.domain`, `core.path.internal.domain`, `core.paint.internal.domain` and `core.geometry.internal.domain` · domain | `renderTree`, `hitTest`, `spliceSlots` as entry points; the splice stays in `core.projection` | Done: projection, epoch, culling and hit semantics moved within their areas, under the stage names (`ExpandUses`, `CascadeStyle`, `ProjectGeometry`, `ToCanvas`). No `core.scene` package, `ProjectScene` or `HitTestPointer` was made | J1, J3, J4, J5, J6, J7, J8, F1, S1, S2, S3, S4, S5 |
| O5 | Caches: `ProjectionCache`, `DocumentProjectionCache` | vektor-core `core.projection.internal.domain` (`ProjectionCache`, a concrete class) · domain; vektor-render `render.internal.outbound` (`InMemoryDocumentProjectionCache` behind the `render.internal.domain` port `DocumentProjectionCache`) · outbound. One owner, two cache classes | Cache contracts and capacities | Done for render's cache. Core's has no port: `ProjectGeometry`, its only caller, is in the same package | J2, R1 |
| O6 | Assets: `AssetResolver`, `ImageDecoder`, `loadAssets`, `DefaultImageDecoder`, `SvgAwareImageDecoder`, `EncodeImage` | vektor-core · `core.internal.domain` (`LoadAssets`, `AssetSource`, `ImageCodec` ports) with `core.internal.outbound` (their adapters); vektor-render · `render.internal.domain` (`ResolveNestedSvg`, nested-SVG ports) with `render.internal.outbound` (nested-SVG adapters) and `render.internal.inbound` (`SvgAwareImageDecoder`) · domain | Public `AssetResolver`, `ImageDecoder`, `loadAssets`, `ImageRef`, `encode` | Loading and nested resolution away from byte access and codecs | A1, A2, A3, A4, E1 |
| O7 | Raster and text: `VektorRasterizer`, `PreparedSvg`, `TreeRenderer`, `ComposeCanvasRenderer`, `FontResolver`, text layout, masks, effects | vektor-render · `render.internal.domain` (preparation: `ReuseProjection`, `ProjectDocument`, `EffectTriage`) with `render.internal.outbound` (graphics) · domain | `VektorRasterizer` entry points, `PreparedSvg`, `TreeRenderer`, `FontResolver` | Preparation split from drawing; native text merged into one graphics implementation | R2, R3, R4, R5, R6, R7 |
| O8 | Interaction: `Vektor`, `rememberSvgPainter`, `VektorViewState`, `SlotHost`, `SlotInput`, `SvgPointer`, `producePreparedSvg`, `VektorInstrumentation`, `SvgIssues` | vektor-compose · `compose.internal.inbound` (interaction adapter) with `compose.internal.domain` (pointer capture, pointer mapping, overlay placement, view zoom) · inbound | All public composables and state holders, in `compose`; container-free (ADR-0002) | Nothing more: `slotPose` and the hit order read `SlotEntry` and `SlotFrame`, so they stay inbound | C1, C2, C3, C4, C5, C6 |
| O9 | Assembly: `CoreKoin`, `ParserKoin`, `RenderKoin` | each processing module · `<module>.internal.di` · di | Containers, `Default` instances | Nothing in; any non-wiring logic out | K1 |
| O10 | Test support and tooling: `svgDoc`, `IssueRecorder`, `SuiteHarness` (`vektor-render/src/jvmTest/.../suite/SuiteHarness.kt`), `PerfProbe` (`.../perf/PerfProbe.kt`), `loadCatalog`, `CoverageScanner`, `TalkativeCodeTest` | vektor-test-support, vektor-conformance, vektor-konsist, `verification/consumers` · tooling | All | Adds replay and edge checks | none |
| O11 | Hosts: Catalog, `App`, `MainActivity`, desktop and web `main`, `MainViewController`, Swift `ContentView` | vektor-samples and the four hosts · inbound hosts | All; public API only | Nothing | none |

**Orphan invariants: none.** All 45 rows (42 draft + W1, F1, E1) map to exactly one owner.
Code with no area and no invariant row: a11y accessors (`core/A11y.kt:18,32`), pages (`model/SvgPages.kt:47,59`), `VektorInstrumentation` (counters only), and the process-wide `nodeIdCounter` (`NodeId.kt:9`). Proposed: a11y, pages and the counter go to O1; instrumentation is in O8.

## 7. Reconciliation with the area table

| Direction | Item | Resolution |
| --- | --- | --- |
| Area table → draft | `SvgWriter` | Added W1 |
| Area table → draft | `FilterGraphBuilder` | Added F1 |
| Area table → draft | `EncodeImage` | Added E1 |
| Area table → draft | `SuiteHarness`, `PerfProbe`, `loadCatalog`, `CoverageScanner`, `TalkativeCodeTest`, replay | Test tooling; no product invariant. O10, no rows |
| Area table → draft | Catalog, hosts, Swift `ContentView` | O11, no rows; §2 hosts line |
| Area table → draft | Masks, effects, native text merge | Covered only through R3, R4, R6; no row pins mask or effect degradation. Candidate row for the text slice: `reportDroppedEffectPrimitives` (`render/internal/outbound/EffectDegradation.kt:29`, run on both cache paths) |
| Draft → area table | a11y accessors, pages, node-id counter | Not named by the area table; proposed under O1 |
| Draft → area table | `VektorInstrumentation`, `SvgIssues` | `SvgIssues` is in area 8; instrumentation is in O8 |
| Draft → area table | `ToCanvas` / `RootFitToCanvas` (bound at `CoreKoin.kt:58-61`) | Not named; falls under O4 via `VektorPipeline.toCanvas` (J1) |
| Draft → area table | `verification/consumers` composite build (§1.5) | Not named; O10 |
| Draft → area table | `vektor-test-support` `api(kotlin.test)` (edge 25) | Not named; O10, see §8 (B5) |

## 8. Inputs and blockers for the edge manifest and Konsist role-package checks

| # | Item | Blocks? | Why / what is needed |
| --- | --- | --- | --- |
| B1 | Friend grant is whole-module at compiler level (§1.3) | **Resolved**, by name | `config/konsist/edges.tsv` lists the seven grants and the symbols of §1.3.1. K-20 compares them with the build scripts and the sources, matching imports and names, and has a fixture with a hidden grant. Constructor calls and same-name members stay outside what it can tell apart. The need, as written at the review: Konsist sees imports, not resolved call targets, so member and extension calls such as `doc.setAttrInternal(...)` need resolved-symbol checking (Analysis API, as the per-module detekt tasks already use) or an import-plus-name heuristic. Proving that a hidden friend grant fails needs a canary use of an unlisted core internal |
| B2 | KSP string edge to `DslTwin` (§1.4) | **Resolved** | It is invisible to import scans. K-20 now finds string literals that spell another module's declaration and compares them with the manifest, where this edge has a `string` row |
| B3 | No role packages existed at the review (§2) | **Resolved** | They exist in all five library modules, and K-19 checks their imports with fixtures that fail on a sibling adapter, a platform type and Koin outside `di` |
| B4 | Konsist did not scan `verification/consumers` (§1.5) | Resolved | `jvm-kotlin`, `replay` and `perf` are in `scannedModules` (`vektor-konsist/build.gradle.kts`). `jvm-java` has no Kotlin source |
| B5 | `vektor-test-support` exports `kotlin.test` from commonMain (edge 25) | No | Intended: only test source sets consume the module. The manifest has no rows for external libraries, so §1.1 row 25 is this edge's only record |
| B6 | `RenderKoin` binds other modules' `Default` instances (K1) | No | They are public instances, so no manifest row is needed and K-19 does not flag them: it looks at `org.koin` and `di` packages only |
| B7 | Mokkery and Compose compiler plugins (§1.2) | No | The manifest records module, friend, internal and string edges, not plugins; §1.2 is their record |
