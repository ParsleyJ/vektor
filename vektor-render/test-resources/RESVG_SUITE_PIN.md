# resvg-test-suite pin

**Upstream:** https://github.com/RazrFalcon/resvg-test-suite
**Pinned commit:** `d8e064337faf01bc5a9579187a56dbdbe3eacc72`

The suite lives under `resvg-suite/` as a git submodule. Per-fixture SVG and
PNG files live in sibling pairs under `resvg-suite/tests/<category>/<name>.{svg,png}`.

## Why pin

Resvg's expected PNGs change as upstream rasterization improves and as new
fixtures land. Pinning prevents `expected.toml` from drifting out of sync with
the bitmaps it scores against.

## How to update

```sh
cd vektor-render/test-resources/resvg-suite
git fetch origin
git checkout <new-sha>
cd -
git add vektor-render/test-resources/resvg-suite
# Update the SHA in this file:
$EDITOR vektor-render/test-resources/RESVG_SUITE_PIN.md
git commit -m "Bump resvg-test-suite pin"
```

After bumping, re-run the suite locally — entries previously passing may
need their SSIM floors adjusted, and new fixtures will appear as implicit
`skip`s in `expected.toml`.

## How to initialize (fresh clone)

The submodule is not auto-fetched. After cloning the VeKTor repo:

```sh
git submodule update --init --recursive
```

CI runs this before `./gradlew :vektor-render:jvmTest`. Local developers must
run it once.
