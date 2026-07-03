package com.parsleyj.vektor.render.suite

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.rasterize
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
        if (System.getenv("RUN_FEIMAGE_DEBUG") == null) return
        val suiteRoot = Path.of("test-resources/resvg-suite/tests")
        val outDir = Path.of("build/feimage-debug")
        Files.createDirectories(outDir)
        val fixtures =
            listOf(
                "filters/feImage/simple-case.svg",
                "filters/feImage/with-subregion-3.svg",
                "filters/feImage/with-x-y.svg",
            )
        for (rel in fixtures) {
            val svg = suiteRoot.resolve(rel)
            val png = svg.resolveSibling(svg.fileName.toString().removeSuffix(".svg") + ".png")
            val expected = ImageIO.read(png.toFile()).toComposeImageBitmap()
            val actual =
                runBlocking {
                    rasterize(
                        parse(svg.readText()).doc,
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
