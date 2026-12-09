package com.parsleyj.vektor.render.suite

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.readText
import kotlin.test.Test

/**
 * Manual debugging aid for the F4 feImage work (issue #214), not a CI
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
            val png = svg.resolveSibling(svg.fileName.toString().removeSuffix(".svg") + ".png")
            val expected = ImageIO.read(png.toFile()).toComposeImageBitmap()
            val actual =
                runBlocking {
                    VektorRasterizer
                        .rasterize(
                            VektorParser.parse(svg.readText()).doc,
                            IntSize(expected.width, expected.height),
                            assetResolver = DataUriAssetResolver().chain(siblingResolver(svg.parent)),
                        ).bitmap
                }
            val data =
                Image
                    .makeFromBitmap(actual.asSkiaBitmap())
                    .encodeToData(EncodedImageFormat.PNG)
                    ?.bytes
            if (data != null) {
                Files.write(outDir.resolve(svg.fileName.toString().removeSuffix(".svg") + ".png"), data)
            }
        }
    }

    private fun siblingResolver(dir: Path) =
        AssetResolver { href ->
            runCatching { Files.readAllBytes(dir.resolve(href)) }.getOrNull()
        }
}
