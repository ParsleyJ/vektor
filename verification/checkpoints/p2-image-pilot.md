# Checkpoint P2 — image loading pilot

Recorded 2026-12-13 on `refactor/internal-architecture` at `c95e65da`, against the
baseline `7ed9e393` (see `../alignment.md`). Main has not moved since the
baseline, so the divergence ledger is empty.

## What changed

Asset loading moved behind the role packages:

| Piece | Location | Role |
|---|---|---|
| `AssetSource`, `AssetRead`, `ImageCodec` | `core.internal.domain` | Ports. A read is `Found`, `Missing` or `Failed`; cancellation is never a read. |
| `ResolverAssetSource`, `DecoderImageCodec` | `core.internal.outbound` | Adapters over the public `AssetResolver` and `ImageDecoder`. The only cancellation boundary in the image path. |
| `LoadAssets` | `core.internal.domain` | Use case holding the former body of `loadAssets`. |
| `loadAssets` | `core` (public, signature unchanged) | Builds the adapters and the use case from its arguments. |

## Evidence

| Gate item | Evidence | Result |
|---|---|---|
| Public ABI | `./gradlew apiCheck` | Unchanged |
| Consumer link check | `consumers/link-check.sh` | Output identical (Kotlin, Java) |
| Behavioural replay (JVM) | `replay.sh compare` against the oracle sealed from the baseline | PASS, 6 cases, including `asset/first-frame` |
| Negative controls | `negative-controls.sh` | Corrupted extent and omitted text box FAIL; unmutated copy PASSes |
| JVM tests | `:vektor-core:jvmTest`, `:vektor-render:jvmTest`, `:vektor-compose:jvmTest`, including `LoadAssetsTest`, `AssetBindingsTest`, `LoadAssetsCallOrderTest`, `ImageLoadingCharacterizationTest`, `PreparedSvgReplacementTest` | Green |
| Edge enforcement | `:vektor-konsist:test` (role packages, edge manifest read from Kotlin syntax, use-case shape) | Green |
| JVM performance | `perf.sh`, 16 workloads, 12 ABBA process pairs | PASS |
| Oracle re-record | Recorded again from the baseline with the current driver | Identical to the previous oracle apart from `recordedAt` |

## Assessment

The image path is easier to follow: `Images.kt` keeps only the public entry
point, the failure cases of a read are named in one sealed type, and the
cancellation handling sits in one adapter with a single, exactly matched K-15
boundary. The use case is tested with plain fakes. `ImageCodec` mirrors
`ImageDecoder` one to one; it stays because codecs are ports (ADR-0035).

## Open

| Item | Status |
|---|---|
| `ResolveNestedSvg` | Not extracted. The nested SVG parse boundary and the raster size type both sit in the render module's decoder; moving them needs a decision on where that boundary lives. |
| Use-case binding | `LoadAssets` is built by the public `loadAssets` from its call arguments rather than bound in `CoreKoin`, because the resolver and decoder are per-call values. |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |

## Decision

Keep the seam. Later slices may start from this checkpoint.
