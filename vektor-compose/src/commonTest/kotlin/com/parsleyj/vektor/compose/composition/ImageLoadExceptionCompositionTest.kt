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
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContains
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
                Vektor(document, Modifier.size(100.dp), assetResolver = resolver, onIssue = onIssue)
            }
        }

    @Test
    fun `rememberSvgPainter draws the rest and shows the picture once a new resolver works`() =
        runComposeUiTest {
            assertRecovers { document, resolver, onIssue ->
                Image(rememberSvgPainter(document, assetResolver = resolver, onIssue = onIssue), null, Modifier.size(100.dp))
            }
        }

    @Test
    fun `a new document asks a resolver that threw before again`() =
        runComposeUiTest {
            val resolver = FirstCallFails()
            val document = mutableStateOf(VektorParser.parse(PICTURE_AND_RECT).doc)
            setContent {
                Box(Modifier.testTag("canvas")) {
                    Vektor(document.value, Modifier.size(100.dp), assetResolver = resolver)
                }
            }
            waitForIdle()
            assertDrawn(picture = null)
            document.value = VektorParser.parse(PICTURE_AND_RECT).doc
            waitForIdle()
            assertDrawn(picture = Color.Red)
        }

    @Test
    fun `an SVG picture whose own drawing throws is left out`() =
        runComposeUiTest {
            val document = VektorParser.parse(PICTURE_AND_RECT).doc
            val resolver = AssetResolver { BROKEN_SVG.encodeToByteArray() }
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(Modifier.testTag("canvas")) {
                    Vektor(document, Modifier.size(100.dp), assetResolver = resolver, onIssue = issues::add)
                }
            }
            waitForIdle()
            assertDrawn(picture = null)
            val warning = issues.map { it.message }.single { "did not decode" in it }
            assertContains(warning, "image href 'logo.png' resolved but did not decode (")
        }

    @Test
    fun `a failed picture inside an SVG picture gives one warning`() =
        runComposeUiTest {
            val document = VektorParser.parse(PICTURE_AND_RECT).doc
            val resolver =
                AssetResolver { href ->
                    check(href == "logo.png") { "offline" }
                    SVG_WITH_PICTURE.encodeToByteArray()
                }
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(Modifier.testTag("canvas")) {
                    Vektor(document, Modifier.size(100.dp), assetResolver = resolver, onIssue = issues::add)
                }
            }
            waitForIdle()
            assertDrawn(picture = Color.Red)
            assertEquals(
                listOf("image href 'inner.png' did not resolve (offline); leaving unresolved"),
                issues.map { it.message },
            )
        }

    @Test
    fun `an SVG picture whose font resolver throws appears once a new one works`() =
        runComposeUiTest {
            val document = VektorParser.parse(PICTURE_AND_RECT).doc
            val resolver = AssetResolver { SVG_WITH_TEXT.encodeToByteArray() }
            val fonts = mutableStateOf(FontResolver { _, _, _ -> error("no font") })
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Box(Modifier.testTag("canvas")) {
                    Vektor(
                        document,
                        Modifier.size(100.dp),
                        assetResolver = resolver,
                        fontResolver = fonts.value,
                        onIssue = issues::add,
                    )
                }
            }
            waitForIdle()
            assertDrawn(picture = null)
            assertEquals(
                listOf("image href 'logo.png' resolved but did not decode (no font); leaving unresolved"),
                issues.map { it.message }.filter { "did not decode" in it },
            )
            fonts.value = FontResolver { _, _, _ -> FontFamily.Default }
            waitForIdle()
            assertDrawn(picture = Color.Red)
        }

    private suspend fun ComposeUiTest.assertRecovers(content: @Composable (SvgDocument, AssetResolver, (SvgIssue) -> Unit) -> Unit) {
        val document = VektorParser.parse(PICTURE_AND_RECT).doc
        val resolver = mutableStateOf(AssetResolver { error("offline") })
        val issues = mutableListOf<SvgIssue>()
        setContent {
            Box(Modifier.testTag("canvas")) { content(document, resolver.value, issues::add) }
        }
        waitForIdle()
        assertDrawn(picture = null)
        assertEquals(
            listOf("image href 'logo.png' did not resolve (offline); leaving unresolved"),
            issues.map { it.message }.filter { "did not resolve" in it },
        )
        resolver.value = AssetResolver { Base64.decode(RED_PNG) }
        waitForIdle()
        assertDrawn(picture = Color.Red)
    }

    /** The rectangle on the right is drawn, and the left half shows [picture], or nothing when `null`. */
    private fun ComposeUiTest.assertDrawn(picture: Color?) {
        val pixels = pixels("canvas")
        assertEquals(Color.Green, pixels[pixels.width * 3 / 4, pixels.height / 2])
        assertEquals(picture == Color.Red, pixels[pixels.width / 4, pixels.height / 2] == Color.Red)
    }
}

/** A picture on the left half, a green rectangle on the right half. */
private const val PICTURE_AND_RECT =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">""" +
        """<image href="logo.png" width="32" height="64" preserveAspectRatio="none"/>""" +
        """<rect x="32" width="32" height="64" fill="lime"/></svg>"""

/** The backend rejects a blur this large with an exception. */
private const val BROKEN_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8" width="8" height="8">""" +
        """<filter id="f"><feGaussianBlur stdDeviation="1e39"/></filter><rect width="8" height="8" filter="url(#f)"/></svg>"""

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
        check(calls > 1) { "offline" }
        return Base64.decode(RED_PNG)
    }
}
