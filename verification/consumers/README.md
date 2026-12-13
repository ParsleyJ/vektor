# Consumer probes

Standalone Gradle build (not part of the root settings) that uses VeKTor only
through its public JVM API and the `com.parsleyj:vektor-*` coordinates. The
library comes from one worktree, included as a composite build. No Maven
artifacts are published.

- `jvm-kotlin/`: parse, build DSL and edits, `writeSvg`, `VektorPipeline`,
  hit testing, headless rasterization with an `AssetResolver` serving an
  `<image>`, slot splicing and a custom `SlotPainter`. Prints a text summary
  (counts, issues, pixel CRCs). `ProbeTest` compares it with
  `src/test/resources/expected-summary.txt`, recorded from the baseline on
  macOS arm64.
- `jvm-java/`: a smaller subset from Java: companions through their static
  fields, `Build` with every argument spelled out, a suspend call through
  `runBlocking`, Kotlin lambdas.

## Running

`-PvektorRoot` must be an absolute path to a VeKTor worktree. The build prints
that path, its `HEAD` and whether its tree is clean. The library build
configures Android targets, so set `ANDROID_HOME` (or give the worktree a
`local.properties`).

```sh
cd verification/consumers
export ANDROID_HOME=$HOME/Library/Android/sdk
../../gradlew -PvektorRoot=/abs/worktree :jvm-kotlin:run :jvm-java:run
../../gradlew -PvektorRoot=/abs/worktree :jvm-kotlin:test
```

## ABI link check

```sh
verification/consumers/link-check.sh /abs/baseline /abs/candidate
```

Compiles both probes against the baseline, then runs those class files on the
baseline runtime classpath and on the candidate one (resolving it builds the
candidate `jvmJar`s), and diffs stdout. It exits non-zero on a linkage error,
a runtime failure or any output difference. Each run includes exactly one
worktree.

## Not covered yet

Swift (iOS framework) and browser (JS/Wasm) consumers are to be added as
compile-only probes. Runtime evidence for them is blocked: no iOS device and
no browser driver on the recording host.

## Notes

`PreparedSvg.drawCanvasTree` takes a `TextMeasurer`, but `vektor-render` puts
`ui-text` on `implementation`, so a Kotlin caller of that API has to declare
`org.jetbrains.compose.ui:ui-text` itself (as `jvm-kotlin` does).
