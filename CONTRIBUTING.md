# Contributing to VeKTor

Thanks for your interest in VeKTor. This document covers the essentials.

> **Status:** VeKTor is pre-release and **private** while v1.0.0 is finalized.
> External contributions are not yet being accepted; these guidelines describe
> the workflow that will apply once the project is public.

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
- **Public-API documentation** is enforced by a focused
  [detekt](https://detekt.dev/) gate: every public symbol in the library and
  samples modules must have KDoc. Run `./gradlew detekt` to check.
- A few project-specific rules (see `CLAUDE.md`): never use `!!`; model closed
  sums as `sealed interface` with exhaustive `when` (no `else`); no local
  functions (hoist to file-level `private fun`).

## Verifying a change

```bash
./gradlew check        # spotless + detekt + all unit/UI tests across targets
```

`check` runs the formatting and KDoc gates plus the test suites. The
`:vektor-render` resvg acceptance suite needs the test-suite submodule:

```bash
git submodule update --init --recursive
```

## Tests

VeKTor is built test-first (red → green → refactor). New behavior lands with a
failing test first. Rendering correctness is measured against the vendored
resvg test suite via SSIM; see `vektor-render/test-resources/expected.toml`.

## Commit messages

Keep them descriptive and scoped to one logical change. Reference the relevant
issue under `.scratch/<feature>/issues/` where applicable.
