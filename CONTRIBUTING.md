# Contributing to VeKTor

Thanks for your interest in VeKTor. This document covers the essentials.

> **Status:** VeKTor is pre-release while the first release is finalized.
> External contributions are not yet being accepted; these guidelines describe
> the contribution workflow.

## Licensing of contributions

By submitting a contribution (a pull request, patch, or any code/documentation),
you agree that your contribution is licensed under the project's
[Apache License 2.0](LICENSE). Per section 5 of that license, contributions you
intentionally submit for inclusion in the work are provided under its terms,
without any additional conditions. No separate CLA is required.

## Code style

- **Formatting** is enforced by [spotless](https://github.com/diffplug/spotless)
  with [ktlint](https://github.com/pinterest/ktlint) (the official code style).
  Run `./gradlew spotlessApply` before committing.
- **Visibility is explicit.** The library modules compile with
  `explicitApi()` in strict mode, so every declaration in a main source set
  states its visibility (`public` / `internal` / `private`) and every public
  function and property states its return type. Write `public` when you mean
  it and `internal` when the declaration is implementation detail — the
  compiler will not pick for you.
- **The public ABI is committed.** The five library modules keep dumps under
  `<module>/api/`; `./gradlew apiCheck` (part of `check`) fails when the
  compiled surface drifts. If a change intentionally alters the public API,
  run `./gradlew apiDump` and commit the updated `.api` files in the same
  commit.
- **Public-API documentation** is enforced by a focused
  [detekt](https://detekt.dev/) gate. It checks public classes, functions and
  properties in `src/*Main` across the five library modules and `vektor-samples`.
  Overrides inherit documentation. Tests and generated sources are outside
  this gate. Run `./gradlew detekt` to check.
- **Size/complexity ratchet** (same detekt run): oversized units (long
  methods, huge files, deep nesting) fail the build. Pre-existing debt is
  grandfathered in `config/detekt/baseline.xml` — don't add to the baseline;
  shrink the unit instead.
- A few project-specific rules (see `CLAUDE.md`): never use `!!`; model closed
  sums as `sealed interface` with exhaustive `when` (no `else`); no local
  functions (hoist to file-level `private fun`).

## Orientation

New to the codebase? Read [`ARCHITECTURE.md`](ARCHITECTURE.md) (pipeline +
modules), then [`docs/adding-a-feature.md`](docs/adding-a-feature.md) for the
change checklist and [`docs/testing-map.md`](docs/testing-map.md) for which
test suite guards which change.

## Verifying a change

```bash
./gradlew check        # spotless + detekt + apiCheck + all unit/UI tests across targets
```

`check` runs the formatting, KDoc and public-ABI gates plus the test suites. The
`:vektor-render` resvg acceptance suite needs the test-suite submodule:

```bash
git submodule update --init --recursive
```

## Tests

VeKTor is built test-first (red → green → refactor). New behavior lands with a
failing test first. Rendering correctness is measured by SSIM against two pixel
oracles: the vendored resvg test suite (`feature-rasterize/test-resources/expected.toml`)
and Chromium-rendered corpora (`test-resources/corpus/`). The full map is in
[`docs/testing-map.md`](docs/testing-map.md).

## Commit messages

Keep them descriptive and scoped to one logical change. Reference the relevant
GitHub issue where applicable.
