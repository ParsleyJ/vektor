# Refactor alignment record

Recorded 2026-12-13, before any refactor change.

| Item | Value |
|---|---|
| Candidate branch | `refactor/internal-architecture` |
| Baseline commit | `7ed9e3933ef4faa9496ae4f0598db8e368e89652` (main after the asset-cancellation fix; merged into the candidate) |
| Initial baseline | `5217aff3e9d73c4e50f4b3d00abccef82530e36a` (main at branch time; merge base equal) |
| Submodule | `vektor-render/test-resources/resvg-suite` at `d8e064337faf01bc5a9579187a56dbdbe3eacc72` |
| Host | macOS 26.6.1, arm64 |
| JDK | OpenJDK 21.0.11 |
| Gradle | 9.8.2 (wrapper) |
| Kotlin / AGP / Compose MP | 2.4.21 / 9.5.3 / 1.12.2 |
| Koin / Konsist / coroutines | 4.2.1 / 1.0.0-beta.1 / 1.11.0 |
| Xcode | 27.2 |
| Android device | none attached at recording time; device runs use a phone over USB |
| iOS device | none; simulator only |
| Browser driver | none installed |

Baseline builds come from a detached worktree at the baseline commit, included by absolute path; the candidate never resolves the baseline and vice versa.

## Divergence ledger

Main commits that land after the baseline, and when the oracle was re-recorded against them.

| Main commit | Date | Summary | Affects comparison? | Re-recorded at |
|---|---|---|---|---|
