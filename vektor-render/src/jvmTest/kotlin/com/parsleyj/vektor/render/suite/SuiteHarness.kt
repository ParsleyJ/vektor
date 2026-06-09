package com.parsleyj.vektor.render.suite

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.render.Vektor
import com.parsleyj.vektor.render.ssim.ssim
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension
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
) {
    val passed: Boolean get() = failures.isEmpty()
}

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
fun runSuite(suiteRoot: Path, manifest: Manifest, target: String = "jvm"): SuiteResult {
    require(suiteRoot.exists() && suiteRoot.isDirectory()) {
        "suite root $suiteRoot does not exist or is not a directory; " +
            "did you run `git submodule update --init --recursive`?"
    }

    val svgFiles = Files.walk(suiteRoot).use { stream ->
        stream.asSequence()
            .filter { it.isRegularFile() && it.extension.equals("svg", ignoreCase = true) }
            .toList()
    }
    require(svgFiles.isNotEmpty()) {
        "no .svg fixtures under $suiteRoot; " +
            "did you run `git submodule update --init --recursive`?"
    }

    val failures = mutableListOf<String>()
    var asserted = 0

    for (svgPath in svgFiles) {
        val relPath = svgPath.relativeTo(suiteRoot).toString()
        val pngPath = svgPath.resolveSibling("${svgPath.nameWithoutExtension}.png")
        if (!pngPath.exists()) continue

        val policy = manifest.policyFor(relPath)
        if (policy is EntryPolicy.Skip) continue

        val expected = loadPng(pngPath)
        val actual = runBlocking {
            Vektor.rasterize(SvgDocument.placeholder(), IntSize(expected.width, expected.height))
        }
        if (actual.width != expected.width || actual.height != expected.height) {
            failures.add("$relPath: rendered ${actual.width}x${actual.height} vs expected ${expected.width}x${expected.height}")
            continue
        }
        if (expected.width < SSIM_MIN_DIMENSION || expected.height < SSIM_MIN_DIMENSION) {
            failures.add("$relPath: ${expected.width}x${expected.height} is below the SSIM window ($SSIM_MIN_DIMENSION)")
            continue
        }

        val score = ssim(actual, expected)
        asserted++
        when (policy) {
            is EntryPolicy.Pass -> {
                val threshold = manifest.thresholdFor(policy, target)
                if (score < threshold) {
                    failures.add("$relPath: SSIM $score < required $threshold (target=$target)")
                }
            }
            is EntryPolicy.Fail -> {
                val threshold = manifest.thresholdFor(policy, target)
                if (score >= threshold) {
                    failures.add(
                        "$relPath: SSIM $score >= $threshold but entry is tagged 'fail'; " +
                            "graduate to a numeric floor",
                    )
                }
            }
            EntryPolicy.Skip -> {} // already filtered above
        }
    }

    return SuiteResult(walked = svgFiles.size, asserted = asserted, failures = failures)
}

private fun loadPng(path: Path): ImageBitmap {
    val image = ImageIO.read(path.toFile())
        ?: error("ImageIO could not decode $path")
    return image.toComposeImageBitmap()
}

private const val SSIM_MIN_DIMENSION = 11
