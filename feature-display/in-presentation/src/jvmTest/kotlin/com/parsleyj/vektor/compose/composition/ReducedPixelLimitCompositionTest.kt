package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ReducedPixelLimitCompositionTest {
    @Test
    fun `both surfaces report reduced pictures`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val output = ByteArrayOutputStream()
            ImageIO.write(BufferedImage(4097, 4096, BufferedImage.TYPE_INT_ARGB), "png", output)
            val bytes = output.toByteArray()
            val document =
                TestVektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 1 1"><image width="1" height="1" href="large"/></svg>""",
                    ).doc
            val resolver = AssetResolver { bytes }
            val decoder = DefaultImageDecoder.withMaxPixels(maxPixels = 20_000_000)
            setContent {
                Vektor(document = document, assetResolver = resolver, imageDecoder = decoder, onIssue = issues::add)
                Image(
                    painter =
                        rememberSvgPainter(
                            document = document,
                            assetResolver = resolver,
                            imageDecoder = decoder,
                            onIssue = issues::add,
                        ),
                    contentDescription = null,
                )
            }
            waitForIdle()
            assertEquals(expected = 2, actual = issues.count { it.message.contains(other = "drawn from a copy") })
        }
}
