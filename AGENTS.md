# Agent Entry Point (Knotary v2.3.0)

Read `CLAUDE.md` first for operational commands and commit rules.

**Never add or raise a counted exception by yourself** (`KnownEntries.kt`, `config/detekt/known.txt`). Ask a person, naming the rule, the place and the reason, and write down who approved it and when, as `GV-01` says. Without a yes, fix the code. A judgment-trigger verdict may be approved by a fresh independent `knotary-arch-decision-judge` subagent through `verdict`. The gate checks the fingerprint, not who judged or independence; the PR reviewer checks every new judge approval `gate.sh` lists.

Start from `generated/rules-card.md`; read a rule file when the card points to it. When a rule, review comment, brief or bug class has no check, write the check in a GV-01 rule PR with a planted offence: make it impossible, use a static check, a generated test, a dynamic test in a lane, and only then a judgment trigger. Don't write prose. A review finding seen twice becomes a check. Briefs cite rule IDs, lanes and the card; they never restate rules.

All normative architecture and code rules live in `.claude/rules/*.md`, which `./gradlew writeRules` writes from the rule registry in `build-logic/` (`GV-02`): Knotary's core, the enabled optional packs, and the project's own rules as `project-*.md`. Edit a rule in the registry, never in the Markdown. Consult `docs/cookbook.md` for adapter recipes and examples.

## Always-On Core Rules (Read Before Changing Any Code)
- `.claude/rules/01-supermodules-dag.md` — 4-tier supermodule taxonomy (`feature` → `shared` → `infra` → `core`), privacy wall, Rules of Change (`SM-*`)
- `.claude/rules/02-layer-placement.md` — strict layer placement (`LP-*`)
- `.claude/rules/03-state-and-cookbook.md` — Generalized State Model & Crash Test (`ST-*`)
- `.claude/rules/04-verification.md` — property tests, harness honesty, license hygiene, rule-change isolation, commit hygiene (`FV-*`, `GV-*`)
- `.claude/rules/05-file-package-shapes.md` — canonical packages, depth ≤ 2, one-concept files, entry-point packages without circles (`FP-*`)

## Scoped Core Rules (Read When Editing Matching Paths)
| Touching | Read |
| :--- | :--- |
| Any Kotlin (`**/*.kt`) | `.claude/rules/kotlin-contracts.md`, `.claude/rules/kotlin-style.md` |
| Domain or Core (`**/domain/**`, `**/core-*/**`) | `.claude/rules/domain-purity.md` |
| Gradle / Build Logic (`**/*.kts`, `**/build-logic/**`) | `.claude/rules/gradle-build.md` |
| Tests / Architecture Tests (`**/*Test/**`, `**/*Test.kt`, `**/architecture-tests/**`) | `.claude/rules/tests.md` |

## Enabled Optional Pack Rules (Reference Starter)
| Pack | Read |
| :--- | :--- |
| Kotlin Multiplatform (`kmp`) | `.claude/rules/pack-kmp.md` |
| Compose UI (`compose-ui`) | `.claude/rules/pack-compose-ui.md` |
| Kotlinx Immutable Collections (`immutable-collections`) | `.claude/rules/pack-immutable-collections.md` |
| Published Library (`library`) | `.claude/rules/pack-library.md` |
