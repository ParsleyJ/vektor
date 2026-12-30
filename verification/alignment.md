# Refactor alignment record

Recorded 2026-12-13, before any refactor change.

| Item | Value |
|---|---|
| Candidate branch | `refactor/internal-architecture` |
| Baseline commit | `aa76c5de8d4ead2c012dad72cab88598a65c22eb` (main after the image-load fix; merged into the candidate) |
| Earlier baselines | `5217aff3e9d73c4e50f4b3d00abccef82530e36a` (main at branch time; merge base equal), then `7ed9e3933ef4faa9496ae4f0598db8e368e89652` |
| Submodule | `vektor-render/test-resources/resvg-suite` at `d8e064337faf01bc5a9579187a56dbdbe3eacc72` |
| Host | macOS 26.6.1, arm64 |
| JDK | OpenJDK 21.0.11 |
| Gradle | 9.8.2 (wrapper) |
| Kotlin / AGP / Compose MP | 2.4.21 / 9.5.3 / 1.12.2 |
| Koin / Konsist / coroutines | 4.2.1 / 1.0.0-beta.1 / 1.11.0 |
| Xcode | 27.3 (27.2 at recording time) |
| Android device | none attached at recording time; device runs use a phone over USB |
| iOS device | iPad mini (6th generation, iPadOS 26.5) over USB: see `verification/ios-ui-check.md` for the demo app's UI test results; no hitches in the timed tests. The `iosApp` host also started on a simulator (iPhone 17 Pro, iOS 26.5; `checkpoints/p5-2-design.md`) |
| Browser | headless Chrome 159, driven by hand from the command line: both `webApp` distributions start and draw (`checkpoints/p5-2-design.md`) |

Baseline builds come from a detached worktree at the baseline commit, included by absolute path; the candidate never resolves the baseline and vice versa.

## Divergence ledger

Main commits that land after the baseline, and when the oracle was re-recorded against them.

| Main commit | Date | Summary | Affects comparison? | Re-recorded at |
|---|---|---|---|---|
| `3348057f` | 2026-12-16 | KDoc contracts, documentation paths and ADR sources | No: comments and documents only | `aa76c5de` |
| `8684351a` | 2026-12-23 | Projection cache keyed on the parent transform and root `viewBox` | Only for one document projected under two transforms or viewBoxes, which the baseline can answer wrongly. No replay case shows it: replay passes with this commit merged | `aa76c5de` |
| `e95f3d43` | 2026-12-23 | A slot whose anchor another slot replaced is reported apart (`SplicedTree.consumedAnchors`) | Only for overlapping slots: the baseline lists the anchor in `missingAnchors`. No replay case shows it: replay passes with this commit merged | `aa76c5de` |
| `4b9327d7` | 2026-12-23 | SVG text is laid out and painted under one lock | Pixels: no. Timing: the text rows of `perf.sh` include taking the lock | `aa76c5de` |
| `aa76c5de` | 2026-12-24 | An image load that throws leaves out that picture, not the drawing | Only for a resolver or decoder that throws, which ends the baseline's call with the exception. The resolver of the replay cases returns `null` instead of throwing | `aa76c5de` |

The oracle was recorded again at `aa76c5de`. Its observations equal those recorded at `7ed9e393`; only the revision data in the manifests differ. The third column compares with the earlier baseline.
