package com.parsleyj.vektor.raster.suite

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.chain
import com.parsleyj.vektor.raster.toComposeBitmap
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test

/**
 * Manual debugging aid for the feImage work, not a CI
 * assertion: renders the named fixtures at the expected PNG's size and
 * writes `build/feimage-debug/<name>.png` for visual diffing. Gated on
 * RUN_FEIMAGE_DEBUG=1 like the score probe.
 */
class FeImageDebugProbe {
    @Test
    fun `dump actual renders for feImage fixtures`() {
        if (System.getenv("RUN_FEIMAGE_DEBUG") == null) {
            return
        }
        val suiteRoot: Path = Path.of("test-resources/resvg-suite/tests")
        val outDir: Path = Path.of("build/feimage-debug")
        Files.createDirectories(outDir)
        val fixtures =
            listOf(
                "text/writing-mode/tb.svg",
                "text/writing-mode/japanese-with-tb.svg",
            )
        for (rel in fixtures) {
            val svg = suiteRoot.resolve(rel)
            val png = svg.resolveSibling(svg.fileName.toString().removeSuffix(suffix = ".svg") + ".png")
            val expected = loadPng(path = png)
            val actual =
                runBlocking {
                    VektorRasterizer
                        .rasterize(
                            document = VektorParser.parse(xml = svg.readText()).doc,
                            size = PixelSize(width = expected.width, height = expected.height),
                            assetResolver = DataUriAssetResolver().chain(other = siblingResolver(dir = svg.parent)),
                        ).bitmap
                }
            val data =
                Image
                    .makeFromBitmap(bitmap = actual.toComposeBitmap().asSkiaBitmap())
                    .encodeToData(format = EncodedImageFormat.PNG)
                    ?.bytes
            if (data != null) {
                Files.write(outDir.resolve(svg.fileName.toString().removeSuffix(suffix = ".svg") + ".png"), data)
            }
        }
    }

    private fun siblingResolver(dir: Path) =
        AssetResolver { href ->
            runCatching { Files.readAllBytes(dir.resolve(href)) }.getOrNull()
        }
}
