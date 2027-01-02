package com.parsleyj.vektor.raster.suite

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.chain
import com.parsleyj.vektor.raster.ssim.WINDOW_SIZE
import com.parsleyj.vektor.raster.ssim.ssim
import com.parsleyj.vektor.raster.toComposeBitmap
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.streams.asSequence

/**
 * Outcome of running the suite harness against a fixture directory.
 *
 * @property walked total number of `.svg` fixtures discovered under the
 * suite root.
 * @property asserted number of fixtures whose policy contributed to an
 * SSIM assertion (i.e. all non-[EntryPolicy.Skip] entries that had a
 * paired PNG and the right dimensions).
 * @property failures human-readable lines naming each fixture that
 * violated its policy. Empty on success.
 */
data class SuiteResult(
    val walked: Int,
    val asserted: Int,
    val failures: List<String>,
    val scores: List<FixtureScore> = emptyList(),
) {
    val passed: Boolean get() = failures.isEmpty()
}

/**
 * The measured SSIM of one asserted fixture against its target [floor]. Collected
 * for every [FixtureOutcome.Asserted] so callers can report actual scores (e.g. the
 * corpus suites emit these so a CI run can pin real floors) without re-running SSIM.
 */
data class FixtureScore(
    val relPath: String,
    val score: Float,
    val floor: Float,
)

/**
 * Walk the fixture suite at [suiteRoot], compare each non-skipped
 * fixture's stub render against its paired expected PNG via SSIM, and
 * apply the per-entry policy from [manifest].
 *
 * Pairing convention: an `.svg` file at `<suiteRoot>/path/to/foo.svg`
 * pairs with `<suiteRoot>/path/to/foo.png`. Fixtures without an adjacent
 * PNG are silently skipped (treated as out-of-suite).
 *
 * Fails loud (throws [IllegalArgumentException]) when [suiteRoot] is
 * missing, not a directory, or contains zero `.svg` fixtures — that
 * indicates an uninitialized git submodule and would otherwise pass
 * vacuously.
 */
fun runSuite(
    suiteRoot: Path,
    manifest: Manifest,
    target: String = "jvm",
    fontResolver: RasterFontResolver? = null,
): SuiteResult {
    require(value = suiteRoot.exists() && suiteRoot.isDirectory()) {
        "suite root $suiteRoot does not exist or is not a directory; " +
            "did you run `git submodule update --init --recursive`?"
    }

    val svgFiles =
        Files.walk(suiteRoot).use { stream ->
            stream
                .asSequence()
                .filter { it.isRegularFile() && it.extension.equals(other = "svg", ignoreCase = true) }
                .toList()
        }
    require(value = svgFiles.isNotEmpty()) {
        "no .svg fixtures under $suiteRoot; " +
            "did you run `git submodule update --init --recursive`?"
    }

    val failures = mutableListOf<String>()
    val scores = mutableListOf<FixtureScore>()
    var asserted = 0

    for (svgPath in svgFiles) {
        when (
            val outcome =
                evaluateFixture(
                    svgPath = svgPath,
                    suiteRoot = suiteRoot,
                    manifest = manifest,
                    fontResolver = fontResolver,
                )
        ) {
            FixtureOutcome.Skipped -> {}

            is FixtureOutcome.DimensionMismatch -> {
                failures += outcome.message
            }

            is FixtureOutcome.TooSmall -> {
                failures += outcome.message
            }

            is FixtureOutcome.Asserted -> {
                asserted++
                scores +=
                    FixtureScore(
                        relPath = outcome.relPath,
                        score = outcome.score,
                        floor = outcome.policy.thresholdFor(target = target),
                    )
                outcome.checkPolicy(target = target)?.let { failures += it }
            }
        }
    }

    return SuiteResult(walked = svgFiles.size, asserted = asserted, failures = failures, scores = scores)
}

private sealed interface FixtureOutcome {
    data object Skipped : FixtureOutcome

    data class DimensionMismatch(
        val message: String,
    ) : FixtureOutcome

    data class TooSmall(
        val message: String,
    ) : FixtureOutcome

    data class Asserted(
        val relPath: String,
        val score: Float,
        val policy: EntryPolicy.WithThreshold,
    ) : FixtureOutcome
}

private fun evaluateFixture(
    svgPath: Path,
    suiteRoot: Path,
    manifest: Manifest,
    fontResolver: RasterFontResolver?,
): FixtureOutcome {
    val relPath = svgPath.relativeTo(base = suiteRoot).toString()
    val pngPath: Path = svgPath.resolveSibling("${svgPath.nameWithoutExtension}.png")
    if (!pngPath.exists()) {
        return FixtureOutcome.Skipped
    }

    val policy = manifest.policyFor(relativePath = relPath)
    if (policy !is EntryPolicy.WithThreshold) {
        return FixtureOutcome.Skipped
    }

    val expected = loadPng(path = pngPath)
    val actual =
        runBlocking {
            val parsed = VektorParser.parse(xml = svgPath.readText())
            VektorRasterizer
                .rasterize(
                    document = parsed.doc,
                    size = PixelSize(width = expected.width, height = expected.height),
                    // File hrefs in structure/image resolve against the
                    // fixture's own directory, like resvg's harness.
                    assetResolver =
                        DataUriAssetResolver().chain(
                            other =
                                AssetResolver { href ->
                                    runCatching { Files.readAllBytes(svgPath.parent.resolve(href)) }.getOrNull()
                                },
                        ),
                    fontResolver = fontResolver,
                ).bitmap
        }
    if (actual.size.width != expected.width || actual.size.height != expected.height) {
        return FixtureOutcome.DimensionMismatch(
            message = "$relPath: rendered ${actual.size.width}x${actual.size.height} vs expected ${expected.width}x${expected.height}",
        )
    }
    if (expected.width < WINDOW_SIZE || expected.height < WINDOW_SIZE) {
        return FixtureOutcome.TooSmall(
            message = "$relPath: ${expected.width}x${expected.height} is below the SSIM window ($WINDOW_SIZE)",
        )
    }

    val score = ssim(a = actual.toComposeBitmap(), b = expected)
    return FixtureOutcome.Asserted(relPath = relPath, score = score, policy = policy)
}

private fun FixtureOutcome.Asserted.checkPolicy(target: String): String? {
    val threshold = policy.thresholdFor(target = target)
    return when (policy) {
        is EntryPolicy.Pass -> {
            if (score < threshold) {
                "$relPath: SSIM $score < required $threshold (target=$target)"
            } else {
                null
            }
        }

        is EntryPolicy.Fail -> {
            if (score >= threshold) {
                "$relPath: SSIM $score >= $threshold but entry is tagged 'fail'; " +
                    "graduate to a numeric floor"
            } else {
                null
            }
        }
    }
}

/**
 * Decodes the PNG at [path] to the sample values stored in it.
 *
 * The target bitmap has no colour space, so Skia applies no `gAMA`, `sRGB` or
 * `iCCP` chunk, and its alpha is unpremultiplied, so colours under partial
 * alpha are not rounded. `ImageIO` does not do this: it reads grey samples as
 * linear light and returns 187 for a stored 127.
 */
internal fun loadPng(path: Path): ImageBitmap {
    val bitmap = Bitmap()
    Data.makeFromBytes(bytes = Files.readAllBytes(path)).use { data ->
        Codec.makeFromData(data = data).use { codec ->
            val target =
                ImageInfo.makeN32(
                    width = codec.width,
                    height = codec.height,
                    alphaType = ColorAlphaType.UNPREMUL,
                )
            check(value = bitmap.allocPixels(imageInfo = target)) { "no memory for the pixels of $path" }
            codec.readPixels(bitmap = bitmap)
        }
    }
    return bitmap.asComposeImageBitmap()
}
