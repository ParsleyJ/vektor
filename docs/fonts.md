# Fonts — app-supplied font families

Text renders in a named `font-family` only if the app supplies that family.
Pass a `FontResolver` to `Vektor()` / `rememberSvgPainter`, or to the headless
`VektorRasterizer.rasterize` / `rasterizeToPng` (the parameter sits right after
`assetResolver`). `fontResolverOf(mapOf("Brand Sans" to family))` covers the
common case — a map from family name to a Compose `FontFamily`, matched
trimmed and case-insensitively:

```kotlin
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.fontResolverOf
import java.nio.file.Files

// Headless JVM/Skiko: load bundled font bytes once, one identity per file.
val brand = FontFamily(Font(identity = "BrandSans.ttf", data = Files.readAllBytes(path)))
val png: ByteArray = VektorRasterizer.rasterizeToPng(doc, size, fontResolver = fontResolverOf(mapOf("Brand Sans" to brand)))
```

At draw time the declared `font-family` list is walked **in order**, each entry
tried against the resolver first and then, for a generic keyword (`serif`,
`sans-serif`, `monospace`, `cursive` — an app can even pin `sans-serif` to a
bundled face), against the matching Compose generic. The first hit wins, so a
generic ends the walk; if nothing matches the platform default is used. When a
named family does not resolve and the run ends up on a generic or the default
face, VeKTor reports one prepare-time `Warning` per declaration through
`onIssue`. Without a `fontResolver` the list is still walked: named families
are skipped until the first generic keyword, and no issues are reported. Use
blocking fonts only (bytes, files, resources) — downloadable/web fonts are not
awaited. There is no system-font lookup by name and no `@font-face` support.
