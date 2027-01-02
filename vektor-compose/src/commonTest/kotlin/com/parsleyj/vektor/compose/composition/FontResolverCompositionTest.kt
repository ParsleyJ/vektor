package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.internal.inbound.PreparedDocument
import com.parsleyj.vektor.compose.internal.inbound.ReportUnresolvedFonts
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.fontResolverOf
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.style.FontStyle as SvgFontStyle
import com.parsleyj.vektor.build.document

@OptIn(ExperimentalTestApi::class)
internal class FontResolverCompositionTest {
    @Test
    public fun `Vektor passes family weight and style to the resolver`() =
        runComposeUiTest {
            val rec = RecordingResolver()
            val doc = document(family = "Brand")
            setContent { Vektor(document = doc, modifier = Modifier.size(size = 60.dp), fontResolver = rec) }
            waitForIdle()
            // One lookup diagnoses the declaration; drawing must consult the resolver too.
            assertTrue(
                actual =
                    rec.calls.count {
                        it ==
                            Triple(first = "Brand", second = FontWeight(weight = 700), third = FontStyle.Italic)
                    } >=
                        2,
            )
        }

    @Test
    public fun `Vektor reports a miss once`() =
        runComposeUiTest {
            val doc = document(family = "Missing")
            val alternate = mutableStateOf(value = false)
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(
                    document = doc,
                    modifier =
                        Modifier.size(
                            size =
                                if (alternate.value) {
                                    61.dp
                                } else {
                                    60.dp
                                },
                        ),
                    fontResolver = remember { RecordingResolver() },
                    onIssue = issues::add,
                )
            }
            waitForIdle()
            alternate.value = true
            waitForIdle()
            assertTrue(actual = "Missing" in issues.fontWarnings().single().message)
        }

    @Test
    public fun `Vektor reports the new document after a swap`() =
        runComposeUiTest {
            val doc = mutableStateOf(value = document(family = "Missing1"))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(
                    document = doc.value,
                    modifier = Modifier.size(size = 60.dp),
                    fontResolver =
                        remember {
                            RecordingResolver()
                        },
                    onIssue = issues::add,
                )
            }
            waitForIdle()
            doc.value = document(family = "Missing2")
            waitForIdle()
            val warnings = issues.fontWarnings()
            assertEquals(expected = 2, actual = warnings.size)
            assertTrue(actual = "Missing1" in warnings.first().message)
            assertTrue(actual = "Missing2" in warnings.last().message)
        }

    @Test
    public fun `no resolver means no font issue`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val doc = document(family = "Missing")
            setContent { Vektor(document = doc, modifier = Modifier.size(size = 60.dp), onIssue = issues::add) }
            waitForIdle()
            assertTrue(actual = issues.fontWarnings().isEmpty())
        }

    @Test
    public fun `font report uses the prepared tree without projecting the source again`() =
        runComposeUiTest {
            val source = document(family = "Missing")
            val prepared = VektorRasterizer().prepareSvgUnloaded(document = document(family = "Brand"))
            val preparation =
                mutableStateOf(
                    value =
                        PreparedDocument(
                            source = source,
                            prepared = prepared,
                            isLoaded = true,
                            issues = emptyList(),
                        ),
                )
            val resolver = RecordingResolver()
            val issues = mutableListOf<SvgIssue>()
            setContent {
                ReportUnresolvedFonts(
                    document = source,
                    preparation = preparation,
                    fontResolver = resolver,
                    maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS,
                    onIssue = issues::add,
                )
            }
            waitForIdle()
            assertTrue(actual = issues.fontWarnings().isEmpty(), message = issues.toString())
        }

    @Test
    public fun `rememberSvgPainter uses the resolver`() =
        runComposeUiTest {
            val rec = RecordingResolver()
            val doc = document(family = "Brand")
            setContent {
                Image(
                    painter = rememberSvgPainter(document = doc, fontResolver = rec),
                    contentDescription = null,
                    modifier = Modifier.size(size = 60.dp),
                )
            }
            waitForIdle()
            assertTrue(actual = rec.calls.size >= 2, message = "both prepare and draw consult the resolver")
        }

    @Test
    public fun `Vektor resolver change re-rasterizes nested svg images`() =
        runComposeUiTest {
            val first = RecordingResolver()
            val second = RecordingResolver()
            val fonts = mutableStateOf(value = first)
            val doc = nestedImageDocument()
            setContent { Vektor(document = doc, modifier = Modifier.size(size = 60.dp), fontResolver = fonts.value) }
            waitForIdle()
            assertTrue(actual = first.calls.any { it.first == "Nested" }, message = first.calls.toString())
            fonts.value = second
            waitForIdle()
            assertTrue(actual = second.calls.any { it.first == "Nested" }, message = second.calls.toString())
        }

    @Test
    public fun `rememberSvgPainter resolver change re-rasterizes nested svg images`() =
        runComposeUiTest {
            val first = RecordingResolver()
            val second = RecordingResolver()
            val fonts = mutableStateOf(value = first)
            val doc = nestedImageDocument()
            setContent {
                Image(
                    painter = rememberSvgPainter(document = doc, fontResolver = fonts.value),
                    contentDescription = null,
                    modifier = Modifier.size(size = 60.dp),
                )
            }
            waitForIdle()
            assertTrue(actual = first.calls.any { it.first == "Nested" }, message = first.calls.toString())
            fonts.value = second
            waitForIdle()
            assertTrue(actual = second.calls.any { it.first == "Nested" }, message = second.calls.toString())
        }

    @Test
    public fun `unstable resolver does not refetch raster images`() =
        runComposeUiTest {
            val assets = CountingAssetResolver()
            val tick = mutableStateOf(value = 0)
            val doc =
                Build.document {
                    svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 60f, height = 60f),
                    ) { image(href = RED_PNG, width = 60f, height = 60f) }
                }
            setContent {
                Vektor(
                    document = doc,
                    modifier = Modifier.size(size = (60 + tick.value % 2).dp),
                    assetResolver = assets,
                    fontResolver = fontResolverOf(families = emptyMap()),
                )
            }
            waitForIdle()
            repeat(times = 5) {
                tick.value++
                waitForIdle()
            }
            assertEquals(
                expected = 1,
                actual = assets.fetches,
                message = "a new resolver instance per recomposition must not re-fetch raster images",
            )
        }

    @Test
    public fun `stable resolver loads a nested svg document once`() =
        runComposeUiTest {
            val assets = CountingAssetResolver()
            val doc = nestedImageDocument()
            setContent {
                Vektor(
                    document = doc,
                    modifier =
                        Modifier.size(
                            size = 60.dp,
                        ),
                    assetResolver = assets,
                    fontResolver =
                        remember {
                            RecordingResolver()
                        },
                )
            }
            waitForIdle()
            assertEquals(
                expected = 1,
                actual = assets.fetches,
                message = "turning the font key on after the first load must not load again",
            )
        }

    private class CountingAssetResolver : AssetResolver {
        private val inner = DataUriAssetResolver()
        internal var fetches = 0

        public override suspend fun resolve(href: String): ByteArray? {
            fetches++
            return inner.resolve(href = href)
        }
    }

    private fun nestedImageDocument(): SvgDocument {
        val inner =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"60\" height=\"60\" viewBox=\"0 0 60 60\">" +
                "<text x=\"2\" y=\"25\" font-family=\"Nested\" font-size=\"20\">A</text></svg>"
        val href = "data:image/svg+xml;base64," + Base64.encode(source = inner.encodeToByteArray())
        return Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 60f, height = 60f)) {
                image(href = href, width = 60f, height = 60f)
            }
        }
    }

    private fun document(family: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 60f, height = 60f)) {
                text(
                    x = 2f,
                    y = 25f,
                    style = Style(fontFamily = family, fontWeight = 700, fontStyle = SvgFontStyle.ITALIC),
                ) { +"A" }
            }
        }

    private fun List<SvgIssue>.fontWarnings(): List<SvgIssue> =
        filter {
            it.severity == Severity.Warning &&
                "font-family" in it.message
        }

    private companion object {
        /** Solid-red 8×8 PNG. */
        const val RED_PNG: String =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"
    }

    private class RecordingResolver : FontResolver {
        internal val calls = mutableListOf<Triple<String, FontWeight, FontStyle>>()

        public override fun resolve(
            family: String,
            weight: FontWeight,
            style: FontStyle,
        ): FontFamily? {
            calls += Triple(first = family, second = weight, third = style)
            return if (family == "Brand") {
                FontFamily.Monospace
            } else {
                null
            }
        }
    }
}
