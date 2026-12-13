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
| `loadAssets` | `core` (public, signature unchanged) | Looks `LoadAssets` up from `CoreKoin`, passing its resolver and decoder as parameters. |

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
| `ResolveNestedSvg` | Done after this checkpoint: the use case sits in `render.internal.domain` behind a nested-parse port (the adapter holds the one broad catch) and a raster port taking a pixel size; `RenderKoin` binds it; `SvgAwareImageDecoder` moved to `render.internal.inbound`. Replay PASS. |
| Use-case binding | Done after this checkpoint: every use case is bound in its module's Koin container, with per-call values passed as Koin parameters. |
| Role-package layout | `:vektor-konsist:finalGateTest` checks that main code under `internal` lives only in `domain`, `inbound` or `outbound`. It fails until the remaining packages move and must pass at the final gate. |
| Non-JVM replay, device and browser runs | Final-gate items, as at P0–P1 |

## Decision

Keep the seam. Later slices may start from this checkpoint.
