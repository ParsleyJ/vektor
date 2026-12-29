package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.render.DefaultImageDecoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ImagePixelLimitCompositionTest {
    @Test
    fun `Vektor reports refusal and loads nested svg`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val reads = mutableListOf<String>()
            val document = VektorParser.parse(OUTER).doc
            val resolver = resolver(reads)
            setContent {
                Vektor(
                    document,
                    Modifier.size(100.dp).testTag("drawing"),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                    onIssue = issues::add,
                ) {}
            }
            waitForIdle()
            assertEquals(1, issues.count { it.message.contains("decoder limit") })
            assertTrue(reads.contains("inside"))
            pixels("drawing").assertColorAt(75f, 50f, Color.Green, 0.1f, "nested svg")
        }

    @Test
    fun `Vektor svg text accepts decoder and trailing slots`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val reads = mutableListOf<String>()
            val resolver = resolver(reads)
            setContent {
                Vektor(
                    OUTER,
                    Modifier.size(100.dp).testTag("drawing"),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                    onIssue = issues::add,
                ) {}
            }
            waitForIdle()
            assertEquals(1, issues.count { it.message.contains("decoder limit") })
            pixels("drawing").assertColorAt(75f, 50f, Color.Green, 0.1f, "nested svg")
        }

    @Test
    fun `painter reports refusal and loads nested svg`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val reads = mutableListOf<String>()
            val document = VektorParser.parse(OUTER).doc
            val resolver = resolver(reads)
            setContent {
                val painter =
                    rememberSvgPainter(
                        document,
                        assetResolver = resolver,
                        imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                    ) { issues += it }
                Image(painter, contentDescription = null, modifier = Modifier.size(100.dp).testTag("drawing"))
            }
            waitForIdle()
            assertEquals(1, issues.count { it.message.contains("decoder limit") })
            assertTrue(reads.contains("inside"))
            pixels("drawing").assertColorAt(75f, 50f, Color.Green, 0.1f, "nested svg")
        }
}

private const val OUTER: String =
    """<svg viewBox="0 0 2 1"><image width="1" height="1" href="large"/><image x="1" width="1" height="1" href="svg"/></svg>"""
private const val INNER: String =
    """<svg width="1" height="1"><rect width="1" height="1" fill="lime"/><image width="1" height="1" href="inside"/></svg>"""
private const val LARGE_PNG: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAMAAAABCAYAAAAb4BS0AAAAC0lEQVR4nGNgQAIAAA0AATBGj/4AAAAASUVORK5CYII="
private const val SMALL_PNG: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR4nGNgAAIAAAUAAXpeqz8AAAAASUVORK5CYII="

private fun resolver(reads: MutableList<String>): AssetResolver =
    AssetResolver { href ->
        reads.add(href)
        if (href == "svg") {
            INNER.encodeToByteArray()
        } else {
            val data =
                if (href == "large") {
                    LARGE_PNG
                } else {
                    SMALL_PNG
                }
            DataUriAssetResolver().resolve(data)
        }
    }
