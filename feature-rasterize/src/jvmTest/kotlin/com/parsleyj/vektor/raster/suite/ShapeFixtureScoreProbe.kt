package com.parsleyj.vektor.raster.suite

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.chain
import com.parsleyj.vektor.raster.ssim.ssim
import com.parsleyj.vektor.raster.toComposeBitmap
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.streams.asSequence
import kotlin.test.Test

/**
 * Manual graduation tool, not a CI assertion: rasterizes every
 * fixture under the probed resvg-suite directories and writes the
 * SSIM scores (sorted, worst first) to
 * `build/shape-fixture-scores.txt`, so an implementer can decide
 * which fixtures graduate to numeric floors in `expected.toml`.
 *
 * Run explicitly with:
 * `RUN_SCORE_PROBE=1 ./gradlew :feature-rasterize:jvmTest --tests "*ShapeFixtureScoreProbe*"`
 * (the forked test JVM inherits the environment; without the variable
 * the probe exits immediately so normal suite runs don't pay the cost).
 */
class ShapeFixtureScoreProbe {
    private data class ScoreRow(
        val fixture: String,
        val score: Float?,
        val note: String?,
    )

    @Test
    fun `write SSIM scores for the probed fixture directories`() {
        if (System.getProperty("runScoreProbe") == null && System.getenv("RUN_SCORE_PROBE") == null) {
            return
        }
        val suiteRoot: Path = Path.of("test-resources/resvg-suite/tests")
        val out = StringBuilder()
        for (dir in PROBED_DIRS) {
            val root = suiteRoot.resolve(dir)
            if (!Files.isDirectory(root)) {
                out.appendLine(value = "$dir: MISSING")
                continue
            }
            val rows =
                Files.walk(root).use { stream ->
                    stream
                        .asSequence()
                        .filter { it.isRegularFile() && it.extension.equals(other = "svg", ignoreCase = true) }
                        .sortedBy { it.toString() }
                        .map { svg -> scoreRow(svg = svg, suiteRoot = suiteRoot) }
                        .toList()
                }
            rows.sortedBy { it.score ?: -1f }.forEach { row ->
                val score = row.score?.let { "%6.2f".format(it) } ?: "  ----"
                out.appendLine(value = "$score  ${row.fixture}${row.note?.let { "  ($it)" } ?: ""}")
            }
        }
        val target: Path = Path.of("build/shape-fixture-scores.txt")
        Files.createDirectories(target.parent)
        Files.writeString(target, out.toString())
        println(message = out.toString())
    }

    private fun scoreRow(
        svg: Path,
        suiteRoot: Path,
    ): ScoreRow {
        val rel = svg.relativeTo(base = suiteRoot).toString()
        val png: Path = svg.resolveSibling("${svg.nameWithoutExtension}.png")
        if (!Files.exists(png)) {
            return ScoreRow(fixture = rel, score = null, note = "no expected png")
        }
        return try {
            val expected = loadPng(path = png)
            val actual =
                runBlocking {
                    VektorRasterizer
                        .rasterize(
                            document = VektorParser.parse(xml = svg.readText()).doc,
                            size = PixelSize(width = expected.width, height = expected.height),
                            assetResolver = DataUriAssetResolver().chain(other = siblingFileResolver(dir = svg.parent)),
                        ).bitmap
                }
            ScoreRow(fixture = rel, score = ssim(a = actual.toComposeBitmap(), b = expected), note = null)
        } catch (e: IOException) {
            ScoreRow(fixture = rel, score = null, note = "${e::class.simpleName}: ${e.message?.take(n = 80)}")
        }
    }

    /**
     * Resolves relative file hrefs against the fixture's own
     * directory, the way resvg's harness does for the
     * `structure/image` file-href fixtures.
     */
    private fun siblingFileResolver(dir: Path) =
        AssetResolver { href ->
            runCatching { Files.readAllBytes(dir.resolve(href)) }.getOrNull()
        }

    companion object {
        private val PROBED_DIRS =
            listOf(
                "shapes/circle",
                "shapes/ellipse",
                "shapes/line",
                "shapes/polygon",
                "shapes/polyline",
                "shapes/rect",
                // resvg painting tranche: directories that exist under
                // test-resources/resvg-suite/tests/painting/ as of 2026-06-12.
                // `style` was requested but is absent from the submodule — omitted.
                "painting/fill",
                "painting/stroke",
                "painting/stroke-width",
                "painting/stroke-linecap",
                "painting/stroke-linejoin",
                "painting/stroke-dasharray",
                "painting/stroke-dashoffset",
                "painting/stroke-opacity",
                "painting/fill-opacity",
                "painting/opacity",
                "painting/stroke-miterlimit",
                "painting/fill-rule",
                "painting/paint-order",
                "painting/color",
                // transform mini-language + <g> CTM nesting.
                "structure/transform",
                "structure/g",
                // <path> with all commands + arc-to-cubic.
                "shapes/path",
                // clipPath rendering + clip-rule.
                "masking/clipPath",
                "masking/clip-rule",
                // <use> expansion + <symbol> + <defs>.
                "structure/use",
                "structure/symbol",
                "structure/defs",
                // linear + radial gradients (pattern not currently supported).
                "paint-servers/linearGradient",
                "paint-servers/radialGradient",
                "paint-servers/stop",
                "paint-servers/stop-color",
                "paint-servers/stop-opacity",
                // <image> + data URIs + file hrefs.
                "structure/image",
                // <text> + <tspan> + text-anchor + font props.
                // Expect heavy variance: the suite renders with its own
                // bundled fonts; we measure with system fonts.
                "text/text",
                "text/tspan",
                "text/text-anchor",
                "text/font-family",
                "text/font-size",
                "text/font-weight",
                "text/font-style",
                // enable-background (wontfix per ADR-0017: deprecated, removed
                // from Filter Effects L1) — probed so the explicit skips in
                // expected.toml carry live scores.
                "filters/enable-background",
                // Multi-primitive filter chains (in/result graph):
                // baseline scores for the graph work.
                "filters/filter",
                // context-fill / context-stroke.
                "painting/context",
                // Two/N-input filter primitives.
                "filters/feBlend",
                "filters/feComposite",
                "filters/feMerge",
                "filters/feDisplacementMap",
                // Filter regions/subregions + feTile.
                "filters/feTile",
                "filters/feFlood",
                "filters/feOffset",
                "filters/feMorphology",
                "filters/feGaussianBlur",
                "filters/feDropShadow",
                // textLength/lengthAdjust + baselines.
                "text/textLength",
                "text/lengthAdjust",
                "text/dominant-baseline",
                "text/alignment-baseline",
                // Nested <svg> viewports.
                "structure/svg",
                // Mask luminance.
                "masking/mask",
                "masking/mask-type",
                // Vertical writing-mode.
                "text/writing-mode",
                "text/direction",
                // Heavy filter leaves.
                "filters/feDiffuseLighting",
                "filters/feSpecularLighting",
                "filters/feDistantLight",
                "filters/fePointLight",
                "filters/feSpotLight",
                "filters/feTurbulence",
                "filters/feImage",
                // Residual dispositions of the Android filter gaps.
                "filters/feComponentTransfer",
                "filters/feConvolveMatrix",
            )
    }
}
