package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.FontResolver
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A resolver or a decoder that throws does not end the composition: the rest of
 * the drawing appears, `onIssue` gets one warning, and a new resolver or
 * document asks for the picture again.
 */
@OptIn(ExperimentalTestApi::class)
class ImageLoadExceptionCompositionTest {
    @Test
    fun `Vektor draws the rest and shows the picture once a new resolver works`() =
        runComposeUiTest {
            assertRecovers { document, resolver, onIssue ->
                Vektor(
                    document = document,
                    modifier = Modifier.size(size = 100.dp),
                    assetResolver = resolver,
                    onIssue = onIssue,
                )
            }
        }

    @Test
    fun `rememberSvgPainter draws the rest and shows the picture once a new resolver works`() =
        runComposeUiTest {
            assertRecovers { document, resolver, onIssue ->
                Image(
                    painter = rememberSvgPainter(document = document, assetResolver = resolver, onIssue = onIssue),
                    contentDescription = null,
                    modifier = Modifier.size(size = 100.dp),
                )
            }
        }

    @Test
    fun `a new document asks a resolver that threw before again`() =
        runComposeUiTest {
            val resolver = FirstCallFails()
            val document = mutableStateOf(value = TestVektorParser.parse(xml = PICTURE_AND_RECT).doc)
            setContent {
                Box(modifier = Modifier.testTag(tag = "canvas")) {
                    Vektor(document = document.value, modifier = Modifier.size(size = 100.dp), assetResolver = resolver)
                }
            }
            waitForIdle()
            assertDrawn(picture = null)
            document.value = TestVektorParser.parse(xml = PICTURE_AND_RECT).doc
            waitForIdle()
            assertDrawn(picture = Color.Red)
        }

    @Test
    fun `a failed picture inside an SVG picture gives one warning`() =
        runComposeUiTest {
            val document = TestVektorParser.parse(xml = PICTURE_AND_RECT).doc
            val resolver =
                AssetResolver { href ->
                    check(value = href == "logo.png") { "offline" }
                    SVG_WITH_PICTURE.encodeToByteArray()
                }
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(modifier = Modifier.testTag(tag = "canvas")) {
                    Vektor(
                        document = document,
                        modifier = Modifier.size(size = 100.dp),
                        assetResolver = resolver,
                        onIssue = issues::add,
                    )
                }
            }
            waitForIdle()
            assertDrawn(picture = Color.Red)
            assertEquals(
                expected = listOf(element = "image href 'inner.png' did not resolve (offline); leaving unresolved"),
                actual = issues.map { it.message },
            )
        }

    @Test
    fun `an SVG picture whose font resolver throws appears once a new one works`() =
        runComposeUiTest {
            val document = TestVektorParser.parse(xml = PICTURE_AND_RECT).doc
            val resolver = AssetResolver { SVG_WITH_TEXT.encodeToByteArray() }
            val fonts = mutableStateOf(value = FontResolver { _, _, _ -> error(message = "no font") })
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(modifier = Modifier.testTag(tag = "canvas")) {
                    Vektor(
                        document = document,
                        modifier = Modifier.size(size = 100.dp),
                        assetResolver = resolver,
                        fontResolver = fonts.value,
                        onIssue = issues::add,
                    )
                }
            }
            waitForIdle()
            assertDrawn(picture = null)
            assertEquals(
                expected =
                    listOf(
                        element = "image href 'logo.png' resolved but did not decode (no font); leaving unresolved",
                    ),
                actual = issues.map { it.message }.filter { "did not decode" in it },
            )
            fonts.value = FontResolver { _, _, _ -> FontFamily.Default }
            waitForIdle()
            assertDrawn(picture = Color.Red)
        }

    private suspend fun ComposeUiTest.assertRecovers(
        content: @Composable (SvgDocument, AssetResolver, (SvgIssue) -> Unit) -> Unit,
    ) {
        val document = TestVektorParser.parse(xml = PICTURE_AND_RECT).doc
        val resolver = mutableStateOf(value = AssetResolver { error(message = "offline") })
        val issues = mutableListOf<SvgIssue>()
        setContent {
            Box(modifier = Modifier.testTag(tag = "canvas")) { content(document, resolver.value, issues::add) }
        }
        waitForIdle()
        assertDrawn(picture = null)
        assertEquals(
            expected = listOf(element = "image href 'logo.png' did not resolve (offline); leaving unresolved"),
            actual = issues.map { it.message }.filter { "did not resolve" in it },
        )
        resolver.value = AssetResolver { Base64.decode(source = RED_PNG) }
        waitForIdle()
        assertDrawn(picture = Color.Red)
    }

    /** The rectangle on the right is drawn, and the left half shows [picture], or nothing when `null`. */
    private fun ComposeUiTest.assertDrawn(picture: Color?) {
        val pixels = pixels(tag = "canvas")
        assertEquals(expected = Color.Green, actual = pixels[pixels.width * 3 / 4, pixels.height / 2])
        assertEquals(expected = picture == Color.Red, actual = pixels[pixels.width / 4, pixels.height / 2] == Color.Red)
    }
}

/** A picture on the left half, a green rectangle on the right half. */
private const val PICTURE_AND_RECT =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">""" +
        """<image href="logo.png" width="32" height="64" preserveAspectRatio="none"/>""" +
        """<rect x="32" width="32" height="64" fill="lime"/></svg>"""

/** Red all over, beneath a picture of its own. */
private const val SVG_WITH_PICTURE =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8" width="8" height="8">""" +
        """<rect width="8" height="8" fill="red"/><image href="inner.png" width="8" height="8"/></svg>"""

/** Red all over; its text makes the font resolver run. */
private const val SVG_WITH_TEXT =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8" width="8" height="8">""" +
        """<rect width="8" height="8" fill="red"/><text y="8" font-size="2" font-family="Brand" fill="red">a</text></svg>"""

/** Solid red 8×8 PNG. */
private const val RED_PNG =
    "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

private class FirstCallFails : AssetResolver {
    private var calls = 0

    override suspend fun resolve(href: String): ByteArray {
        calls++
        check(value = calls > 1) { "offline" }
        return Base64.decode(source = RED_PNG)
    }
}
