# VeKTor v1.0.0 release checklist

The agent-executable hardening for v1.0.0 (docs, KDoc gate, POC deletion, resvg
acceptance report + ≥80% gate, perf benchmark + reference run, version/group stamp)
is **done in the PR**. The steps below need physical devices, credentials, a
publishing decision, or a hand on the release tag — they are **human-only** and are
deliberately *not* done in the PR.

> **Guardrail:** the repo is private and nothing has gone public. Do not flip
> visibility, publish, or push the tag until you intend to release.

## 1. Decide the publishing destination

The build stamps `group = com.parsleyj`, `version = 1.0.0`, but **no `maven-publish`
wiring exists yet** (destination was intentionally left open). Pick one and wire it:

- **Maven Central (Sonatype Central Portal)** — public OSS distribution. Needs a
  verified namespace (`com.parsleyj` requires domain verification; `io.github.parsleyj`
  is the zero-friction GitHub-based alternative), a GPG signing key, and Central
  credentials. Add the `maven-publish` + `signing` plugins, a POM (name, description,
  Apache-2.0 license, SCM, developers), and the Central repository.
- **GitHub Packages** — lower-friction auth (`GITHUB_TOKEN`), no GPG; consumers must
  add the registry + authenticate.

## 2. On-device performance

- [ ] Run the perf benchmark on **Pixel 7**, **M1 MacBook**, and **iPhone 13**.
- [ ] Fill the device columns in `docs/v1-perf-baseline.md` (currently _TODO_; only
      the x86_64-JVM reference column is measured). Confirm `SvgRenderer.draw` clears
      the 4 ms target on the ARM baselines (it is marginally over on the older x86_64
      reference part).

## 3. On-device functional validation

- [ ] Run all four demo apps (`androidApp`, `desktopApp`, `iosApp`, `webApp`) on
      their real platforms and exercise every v1 feature (shapes, paths, transforms,
      style cascade, clipPath, gradients, `<use>`, text, images, viewBox, mutation,
      slot dispatch).

## 4. Resvg acceptance on the remaining surfaces

- [ ] The acceptance suite + report (`v1-acceptance-report.html`) currently runs on
      **JVM only** (the harness is `java.nio`/`ImageIO`, jvmTest-only). Desktop and
      headless JVM share that renderer. Run/port the suite on **Android**, **iOS**,
      and **Web** runners and confirm each clears the ≥80% in-scope SSIM ≥ 90 bar
      (±5 for text-heavy). Replace the "pending on-device" rows in the report.

## 5. Cut the release

- [ ] Merge the PR to `main`.
- [ ] Tag the **post-merge** `main` commit:
      `git tag -a v1.0.0 <merge-sha> -m "VeKTor 1.0.0"` then `git push origin v1.0.0`.
      (The PR does not create the tag — it must point at the squashed/merged commit.)
- [ ] Publish: `./gradlew publish` once §1 is wired and credentials are in place.
- [ ] Optionally make the repository public (it has been private throughout v1
      development). Update the README/CHANGELOG "not yet published" banner once live.
