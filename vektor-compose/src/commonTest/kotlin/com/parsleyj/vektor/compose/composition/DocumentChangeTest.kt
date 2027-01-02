package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.internal.inbound.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.VektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.producePreparedSvg
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.render.DefaultImageDecoder
import com.parsleyj.vektor.set
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What `Vektor` and `rememberSvgPainter` show and report when the document
 * changes while pictures are still loading: the drawing, the ids and the
 * issues always belong to the document given, and an edit keeps the pictures
 * that are already on screen.
 */
@OptIn(ExperimentalTestApi::class)
internal class DocumentChangeTest {
    @Test
    fun `a new document is drawn before its picture arrives`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            var document by mutableStateOf(parse("""<rect width="100" height="100" fill="#ff0000"/>"""))
            val next = parse("""<rect width="100" height="100" fill="#00ff00"/>$PICTURE""")
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = assets) } }
            waitForIdle()
            pixels(CANVAS).assertColorAt(50f, 50f, Color.Red, TOLERANCE, "first document")

            document = next
            waitForIdle()
            pixels(CANVAS).assertColorAt(50f, 50f, Color.Green, TOLERANCE, "new document while its picture loads")
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Green, TOLERANCE, "place of the picture while it loads")

            assets.open()
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "loaded picture")
        }

    @Test
    fun `no composition gets the drawing of another document`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val narrow = VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">$PICTURE</svg>""").doc
            val wide = VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 10">$PICTURE</svg>""").doc
            var document by mutableStateOf(narrow)
            val seen = mutableListOf<Pair<Float?, Float?>>()
            setContent {
                val drawing by producePreparedSvg(document, assets, null, DEFAULT_MAX_CREATED_ELEMENTS, {})
                seen += document.root.viewBox?.width to drawing.prepared.viewBox?.width
            }
            waitForIdle()
            // Changes that come faster than the load, there and back.
            for (next in listOf(wide, narrow, wide, narrow)) {
                document = next
                waitForIdle()
            }
            assets.open()
            waitForIdle()
            document = wide
            waitForIdle()
            assertEquals(setOf<Pair<Float?, Float?>>(10f to 10f, 20f to 20f), seen.toSet())
        }

    @Test
    fun `a change back and forth that is faster than the load shows each document and loads the last`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val red = parse("""<rect y="50" width="100" height="50" fill="#ff0000"/>$PICTURE""")
            val green = parse("""<rect y="50" width="100" height="50" fill="#00ff00"/>""")
            var document by mutableStateOf(red)
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = assets) } }
            waitForIdle()
            repeat(3) {
                document = green
                waitForIdle()
                pixels(CANVAS).assertColorAt(50f, 75f, Color.Green, TOLERANCE, "document without a picture")
                document = red
                waitForIdle()
                pixels(CANVAS).assertColorAt(50f, 75f, Color.Red, TOLERANCE, "document with a picture")
                pixels(CANVAS).assertColorAt(20f, 20f, Color.White, TOLERANCE, "picture that is not loaded")
            }
            assets.open()
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "loaded picture")
        }

    @Test
    fun `an unchanged document is projected once however often the caller recomposes`() =
        runComposeUiTest {
            assertEquals(1, projectionsOver(parse(BOX), GatedAssets(isOpen = true)), "a document without pictures")
        }

    @Test
    fun `recompositions while a picture loads do not project again`() =
        runComposeUiTest {
            assertEquals(1, projectionsOver(parse(BOX + PICTURE), GatedAssets(isOpen = false)), "a document whose picture is loading")
        }

    @Test
    fun `a picture that is about to load gives no issue`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            var document by mutableStateOf(parse(BOX))
            val next = parse(BOX + PICTURE)
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) } }
            waitForIdle()
            document = next
            waitForIdle()
            assertEquals(emptyList(), issues.map { it.message }, "issues while the picture loads")

            assets.open()
            waitForIdle()
            assertEquals(emptyList(), issues.map { it.message }, "issues after the picture loaded")
        }

    @Test
    fun `a picture that does not load gives its issues once`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            var tick by mutableIntStateOf(0)
            val document = parse("""$BOX<image href="pic:none" width="40" height="40"/>""")
            setContent {
                Canvas {
                    Vektor(
                        document,
                        Modifier.fillMaxSize(),
                        contentDescription = "tick $tick",
                        assetResolver = assets,
                        onIssue = { issues += it },
                    )
                }
            }
            waitForIdle()
            assets.open()
            repeat(3) {
                tick++
                waitForIdle()
            }
            assertEquals(
                listOf(
                    "image href 'pic:none' did not resolve; leaving unresolved",
                    "image not loaded; reserving bounds and painting nothing",
                ),
                issues.map { it.message },
            )
        }

    /** The font check draws nothing and reports no other issue, so it must not take one from the load. */
    @Test
    fun `a picture that does not load gives its issues with a font resolver too`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val document = parse("""$BOX<image href="pic:lost" width="30" height="30"/>""")
            setContent {
                Canvas {
                    Vektor(
                        document,
                        Modifier.fillMaxSize(),
                        assetResolver = GatedAssets(isOpen = true),
                        fontResolver = FontResolver { _, _, _ -> null },
                        onIssue = { issues += it },
                    )
                }
            }
            waitForIdle()
            assertEquals(
                listOf(
                    "image href 'pic:lost' did not resolve; leaving unresolved",
                    "image not loaded; reserving bounds and painting nothing",
                ),
                issues.map { it.message },
            )
        }

    @Test
    fun `an issue of the drawing is given once while its picture loads and after`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val document = parse("""<g><rect width="7" height="7" filter="url(#lost)"/>$PICTURE</g>""")
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) } }
            waitForIdle()
            val early = issues.toList()
            assertEquals(1, early.size, "issues while the picture loads: $early")
            assets.open()
            waitForIdle()
            assertEquals(early, issues, "issues after the picture loaded")
        }

    @Test
    fun `an edit keeps a raster picture on screen`() = runComposeUiTest { assertPictureKeptByEdit(PICTURE) }

    @Test
    fun `an edit keeps a nested SVG picture on screen`() =
        runComposeUiTest {
            assertPictureKeptByEdit("""<image href="pic:svg" width="40" height="40"/>""")
        }

    @Test
    fun `an edit keeps a picture of unknown size on screen`() = runComposeUiTest { assertPictureKeptByEdit("""<image href="pic:svg"/>""") }

    @Test
    fun `an edit keeps a picture in a pattern on screen`() =
        runComposeUiTest {
            assertPictureKeptByEdit(
                """<pattern id="tile" width="40" height="40" patternUnits="userSpaceOnUse">$PICTURE</pattern>""" +
                    """<rect width="40" height="40" fill="url(#tile)"/>""",
            )
        }

    @Test
    fun `an edit keeps a picture in a filter on screen`() =
        runComposeUiTest {
            assertPictureKeptByEdit(
                """<filter id="f" x="0" y="0" width="1" height="1"><feImage href="pic:red" preserveAspectRatio="none"/></filter>""" +
                    """<rect width="40" height="40" filter="url(#f)"/>""",
            )
        }

    @Test
    fun `an edit keeps the pictures when each composition creates its resolver`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = true)
            assertPictureKeptByEdit(PICTURE, assets) { newResolver(assets) }
        }

    @Test
    fun `moving the only picture keeps it when each composition creates its resolver`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = true)
            val loaded = parse("""<image id="pic" href="pic:red" width="40" height="40" preserveAspectRatio="none"/>""")
            var document by mutableStateOf(loaded)
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = newResolver(assets)) } }
            waitForIdle()
            assets.close()
            document = loaded.set("pic", SvgImage.X, 50f)
            waitForIdle()
            pixels(CANVAS).assertColorAt(70f, 20f, Color.Red, TOLERANCE, "picture at its new place")
            pixels(CANVAS).assertColorAt(20f, 20f, Color.White, TOLERANCE, "place the picture left")
        }

    @Test
    fun `another document with another resolver does not take a picture of the same name`() =
        runComposeUiTest {
            val firstAssets = GatedAssets(isOpen = true)
            val nextAssets = GatedAssets(isOpen = false)
            val first = parse(BOX + PICTURE)
            val next = parse(BOX + PICTURE)
            val resolvers = mapOf(first to firstAssets, next to nextAssets)
            var document by mutableStateOf(first)
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = resolvers.getValue(document)) } }
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture of the first document")
            document = next
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.White, TOLERANCE, "picture of the next document while it loads")
        }

    @Test
    fun `a new resolver keeps the loaded pictures until its load ends`() =
        runComposeUiTest {
            val nextAssets = GatedAssets(isOpen = false, svg = BLUE_SVG)
            var assets by mutableStateOf(GatedAssets(isOpen = true))
            val document = parse("""<image href="pic:svg" width="40" height="40"/>""")
            setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = assets) } }
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture of the first resolver")

            assets = nextAssets
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture while the new resolver loads")
            nextAssets.open()
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Blue, TOLERANCE, "picture of the new resolver")
        }

    @Test
    fun `a changed decoder keeps the picture until the reload ends and equal decoders do not reload`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = true)
            var reads = 0
            val resolver =
                AssetResolver { href ->
                    reads++
                    assets.resolve(href)
                }
            val document = parse(PICTURE)
            var limit by mutableIntStateOf(64)
            var tick by mutableIntStateOf(0)
            setContent {
                Canvas {
                    Vektor(
                        document,
                        Modifier.fillMaxSize().testTag("drawing-$tick"),
                        assetResolver = resolver,
                        imageDecoder = DefaultImageDecoder.withMaxPixels(limit.toLong()),
                    )
                }
            }
            waitForIdle()
            assertEquals(1, reads)
            tick++
            waitForIdle()
            assertEquals(1, reads)
            assets.close()
            limit = 65
            waitForIdle()
            assertEquals(2, reads)
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture while decoder reloads")
            assets.open()
            waitForIdle()
            assertEquals(2, reads)
            pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture after decoder reloads")
        }

    @Test
    fun `the painter follows a new document at once and keeps its pictures in an edit`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val first = parse("""<rect width="100" height="100" fill="#ff0000"/>""")
            val next =
                VektorParser
                    .parse(
                        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">""" +
                            """<rect id="box" width="200" height="100" fill="#00ff00"/>$PICTURE</svg>""",
                    ).doc
            var document by mutableStateOf(first)
            var intrinsicSize = Size.Unspecified
            setContent {
                Canvas {
                    val painter =
                        rememberSvgPainter(document, ContentScale.FillBounds, assetResolver = assets, onIssue = { issues += it })
                    intrinsicSize = painter.intrinsicSize
                    Image(painter, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
            }
            waitForIdle()
            assertEquals(Size(100f, 100f), intrinsicSize)

            document = next
            waitForIdle()
            assertEquals(Size(200f, 100f), intrinsicSize, "size while the picture loads")
            pixels(CANVAS).assertColorAt(75f, 50f, Color.Green, TOLERANCE, "new document while its picture loads")
            assertEquals(emptyList(), issues.map { it.message }, "issues while the picture loads")

            assets.open()
            waitForIdle()
            pixels(CANVAS).assertColorAt(10f, 20f, Color.Red, TOLERANCE, "loaded picture")

            assets.close()
            document = next.set("box", SvgRect.X, 100f)
            waitForIdle()
            pixels(CANVAS).assertColorAt(40f, 50f, Color.White, TOLERANCE, "place the edited shape left")
            pixels(CANVAS).assertColorAt(10f, 20f, Color.Red, TOLERANCE, "picture after the edit")
        }

    @Test
    fun `a slot stays on its element while a new document loads and gives no false warning`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val target = """<rect id="target" x="70" y="70" width="20" height="20"/>"""
            val other = """<rect width="20" height="20"/>"""
            var document by mutableStateOf(parse(other + target))
            val next = parse(other + other + other + target + PICTURE)
            val hidden = parse("""$other<g display="none">$target</g>""")
            val assets = GatedAssets(isOpen = false)
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element("target")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            pixels(CANVAS).assertColorAt(80f, 80f, SlotBlue, TOLERANCE, "slot in the first document")

            document = next
            waitForIdle()
            pixels(CANVAS).assertColorAt(80f, 80f, SlotBlue, TOLERANCE, "slot while the new document loads")
            assertEquals(emptyList(), issues.map { it.message }, "warnings for a slot whose element is painted")

            document = hidden
            waitForIdle()
            assertEquals(
                listOf("slot 's' names element id 'target', which is not in the painted tree; it places nothing"),
                issues.map { it.message },
                "warnings for a slot whose element is hidden",
            )
        }

    @Test
    fun `a slot on a picture of unknown size gives no warning while the picture loads`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val document = parse("""<image id="target" href="pic:svg"/>""")
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element("target")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            assertEquals(emptyList(), issues.map { it.message }, "warnings while the picture loads")
            assets.open()
            waitForIdle()
            pixels(CANVAS).assertColorAt(20f, 20f, SlotBlue, TOLERANCE, "slot on the loaded picture")
            assertEquals(emptyList(), issues.map { it.message }, "warnings after the picture loaded")
        }

    @Test
    fun `a slot without a geometry is reported while the picture loads`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val document = parse(BOX + PICTURE)
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Above("box")) { Fill(SlotBlue) }
                    }
                }
            }
            val warning = "slot 's' has no geometry and no default box for element id 'box'; it is hidden"
            waitForIdle()
            assertEquals(listOf(warning), issues.map { it.message }, "issues while the picture loads")
            assets.open()
            waitForIdle()
            assertEquals(listOf(warning), issues.map { it.message }, "issues after the picture loaded")
        }

    @Test
    fun `a resolver that times out ends the load like a picture that does not resolve`() =
        runComposeUiTest {
            assertLoadEnds(href = "pic:slow", reason = "Timed out immediately") { withTimeout(0) { awaitCancellation() } }
        }

    @Test
    fun `a resolver that throws its own cancellation ends the load like a picture that does not resolve`() =
        runComposeUiTest {
            assertLoadEnds(href = "pic:refused", reason = "refused") { throw CancellationException("refused") }
        }

    @Test
    fun `a slot on a wrong id is reported while the picture loads`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val document = parse(BOX + PICTURE)
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element("wrong")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            assertEquals(listOf(WRONG_ID_WARNING), issues.map { it.message }, "issues while the picture loads")
            assets.open()
            waitForIdle()
            assertEquals(listOf(WRONG_ID_WARNING), issues.map { it.message }, "issues after the picture loaded")
        }

    @Test
    fun `a slot on a wrong id is reported once over edits that each cancel the load`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val assets = GatedAssets(isOpen = false)
            var document by mutableStateOf(parse(BOX + PICTURE))
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        Slot(key = "s", placement = SlotPlacement.Element("wrong")) { Fill(SlotBlue) }
                    }
                }
            }
            waitForIdle()
            for (x in listOf(55f, 60f, 65f, 70f, 75f)) {
                document = document.set("box", SvgRect.X, x)
                waitForIdle()
            }
            assertEquals(listOf(WRONG_ID_WARNING), issues.map { it.message })
        }

    @Test
    fun `a slot on a wrong id is reported also when it is removed before the load ends`() =
        runComposeUiTest {
            val assets = GatedAssets(isOpen = false)
            val issues = mutableListOf<SvgIssue>()
            val document = parse(BOX + PICTURE)
            var isDeclared by mutableStateOf(value = true)
            setContent {
                Canvas {
                    Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                        if (isDeclared) {
                            Slot(key = "s", placement = SlotPlacement.Element("wrong")) { Fill(SlotBlue) }
                        }
                    }
                }
            }
            waitForIdle()
            isDeclared = false
            waitForIdle()
            assets.open()
            waitForIdle()
            assertEquals(listOf(WRONG_ID_WARNING), issues.map { it.message })
        }
}

/**
 * Loads the picture [href] with [resolve], which gives up by itself for [reason], beside a slot on
 * a wrong id and a slot on a hidden element: the load ends, and each problem is reported once.
 */
@OptIn(ExperimentalTestApi::class)
private suspend fun ComposeUiTest.assertLoadEnds(
    href: String,
    reason: String,
    resolve: suspend () -> ByteArray?,
) {
    val gate = CompletableDeferred<Unit>()
    val assets =
        AssetResolver {
            gate.await()
            resolve()
        }
    val issues = mutableListOf<SvgIssue>()
    val document = parse("""$BOX<rect id="hidden" display="none"/><image href="$href" width="30" height="20"/>""")
    setContent {
        Canvas {
            Vektor(document, Modifier.fillMaxSize(), assetResolver = assets, onIssue = { issues += it }) {
                Slot(key = "s", placement = SlotPlacement.Element("wrong")) { Fill(SlotBlue) }
                Slot(key = "h", placement = SlotPlacement.Element("hidden")) { Fill(SlotBlue) }
            }
        }
    }
    waitForIdle()
    gate.complete(Unit)
    waitForIdle()
    assertEquals(
        listOf(
            WRONG_ID_WARNING,
            "image href '$href' did not resolve ($reason); leaving unresolved",
            "image not loaded; reserving bounds and painting nothing",
            "slot 'h' names element id 'hidden', which is not in the painted tree; it places nothing",
        ),
        issues.map { it.message },
    )
}

/**
 * Loads [picture], which paints red around (20, 20), beside a green box, then moves the box with a
 * load that does not end: the first drawing of the edited document has both the picture and the
 * moved box.
 */
@OptIn(ExperimentalTestApi::class)
private suspend fun ComposeUiTest.assertPictureKeptByEdit(
    picture: String,
    assets: GatedAssets = GatedAssets(isOpen = true),
    resolver: () -> AssetResolver = { assets },
) {
    val loaded = parse(BOX + picture)
    var document by mutableStateOf(loaded)
    setContent { Canvas { Vektor(document, Modifier.fillMaxSize(), assetResolver = resolver()) } }
    waitForIdle()
    pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "loaded picture")
    pixels(CANVAS).assertColorAt(55f, 55f, Color.Green, TOLERANCE, "box before the edit")

    assets.close()
    var edited = loaded
    for (x in listOf(55f, 60f, 65f, 70f)) {
        edited = edited.set("box", SvgRect.X, x)
        document = edited
        waitForIdle()
        pixels(CANVAS).assertColorAt(20f, 20f, Color.Red, TOLERANCE, "picture after the box moved to $x")
        pixels(CANVAS).assertColorAt(x + 5f, 55f, Color.Green, TOLERANCE, "box moved to $x")
        pixels(CANVAS).assertColorAt(x - 2f, 55f, Color.White, TOLERANCE, "place the box left for $x")
    }
}

/** The projections made by a first composition of [document] and three more that change nothing in it. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.projectionsOver(
    document: SvgDocument,
    assets: AssetResolver,
): Int {
    val instrumentation = VektorInstrumentation()
    var tick by mutableIntStateOf(0)
    setContent {
        CompositionLocalProvider(LocalVektorInstrumentation provides instrumentation) {
            Canvas { Vektor(document, Modifier.fillMaxSize(), contentDescription = "tick $tick", assetResolver = assets) }
        }
    }
    waitForIdle()
    repeat(3) {
        tick++
        waitForIdle()
    }
    return instrumentation.projections
}

/** A white 100.dp square tagged [CANVAS] around [content]. */
@Composable
private fun Canvas(content: @Composable () -> Unit) {
    Box(Modifier.size(100.dp).testTag(CANVAS).background(Color.White)) { content() }
}

private suspend fun parse(body: String): SvgDocument =
    VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>""").doc

/** A resolver equal to no other. Compose would remember a lambda written in the composition itself. */
private fun newResolver(assets: GatedAssets): AssetResolver = AssetResolver { href -> assets.resolve(href) }

/** Resolves the `pic:` pictures below while open; while closed, every call waits for [open]. */
private class GatedAssets(
    isOpen: Boolean,
    private val svg: String = RED_SVG,
) : AssetResolver {
    private var gate: CompletableDeferred<Unit> = CompletableDeferred()

    init {
        if (isOpen) {
            open()
        }
    }

    fun open() {
        gate.complete(Unit)
    }

    fun close() {
        gate = CompletableDeferred()
    }

    override suspend fun resolve(href: String): ByteArray? {
        gate.await()
        return when (href) {
            "pic:red" -> DataUriAssetResolver().resolve(RED_PNG)
            "pic:svg" -> svg.encodeToByteArray()
            else -> null
        }
    }
}

private const val CANVAS = "c"

private const val TOLERANCE = 0.05f

private const val WRONG_ID_WARNING = "slot 's' names element id 'wrong', which does not exist; it places nothing"

/** A picture over (0, 0) to (40, 40). */
private const val PICTURE = """<image href="pic:red" width="40" height="40" preserveAspectRatio="none"/>"""

/** A green shape to edit, away from the picture. */
private const val BOX = """<rect id="box" x="50" y="50" width="20" height="20" fill="#00ff00"/>"""

private const val RED_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="#ff0000"/></svg>"""

private const val BLUE_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="#0000ff"/></svg>"""

/** Solid-red 8×8 PNG. */
private const val RED_PNG: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"
