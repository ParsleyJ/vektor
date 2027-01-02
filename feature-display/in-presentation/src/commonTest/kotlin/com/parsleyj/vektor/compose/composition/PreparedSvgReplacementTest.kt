package com.parsleyj.vektor.compose.composition

import com.parsleyj.vektor.compose.rememberTestSession
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.compose.PreparedDocument
import com.parsleyj.vektor.compose.producePreparedSvg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Document replacement in `producePreparedSvg`: what the prepared value
 * shows when the document key changes while a load is still
 * suspended in the asset resolver.
 *
 * Document A holds one `<image>` whose resolver call waits on a gate;
 * document B has no image and loads without suspending. The prepared value is
 * labelled by its viewBox width (A is 10 wide, B is 20) and, for A, by
 * whether its image is resolved.
 */
@OptIn(ExperimentalTestApi::class)
internal class PreparedSvgReplacementTest {
    @Test
    fun `a cancellable load of A switched to B never shows A under B`() =
        runComposeUiTest {
            val resolver = GatedResolver(isCancellable = true)
            val document = mutableStateOf(value = DOCUMENT_A)
            val holder = StateHolder()
            setContent {
                holder.state =
                    producePreparedSvg(session = rememberTestSession(), document = document.value, assetResolver = resolver, fontResolver = null, maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS, onIssue = {
                    })
            }
            waitForIdle()
            assertEquals(expected = "A unloaded", actual = holder.label())

            document.value = DOCUMENT_B
            waitForIdle()
            assertEquals(expected = "B", actual = holder.label())

            resolver.gate.complete(value = Unit)
            waitForIdle()
            assertEquals(expected = "B", actual = holder.label())
            assertEquals(expected = listOf(element = GATED_HREF), actual = resolver.calls)
            assertEquals(
                expected = 0,
                actual = resolver.returned,
                message = "the cancelled resolver call never returns",
            )
        }

    @Test
    fun `a cancellable load A to B to A loads A again and shows it once the gate opens`() =
        runComposeUiTest {
            val resolver = GatedResolver(isCancellable = true)
            val document = mutableStateOf(value = DOCUMENT_A)
            val holder = StateHolder()
            setContent {
                holder.state =
                    producePreparedSvg(session = rememberTestSession(), document = document.value, assetResolver = resolver, fontResolver = null, maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS, onIssue = {
                    })
            }
            waitForIdle()

            document.value = DOCUMENT_B
            waitForIdle()
            document.value = DOCUMENT_A
            waitForIdle()
            assertEquals(expected = "A unloaded", actual = holder.label())

            resolver.gate.complete(value = Unit)
            waitUntil { resolver.returned == 1 }
            waitForIdle()
            assertEquals(expected = "A loaded", actual = holder.label())
            assertEquals(expected = listOf(GATED_HREF, GATED_HREF), actual = resolver.calls)
        }

    @Test
    fun `a non-cancellable load of A switched to B never shows A under B`() =
        runComposeUiTest {
            val resolver = GatedResolver(isCancellable = false)
            val document = mutableStateOf(value = DOCUMENT_A)
            val holder = StateHolder()
            setContent {
                holder.state =
                    producePreparedSvg(session = rememberTestSession(), document = document.value, assetResolver = resolver, fontResolver = null, maxCreatedElements = DEFAULT_MAX_CREATED_ELEMENTS, onIssue = {
                    })
            }
            waitForIdle()

            document.value = DOCUMENT_B
            waitForIdle()
            assertEquals(expected = "B", actual = holder.label())

            resolver.gate.complete(value = Unit)
            waitUntil { resolver.returned == 1 }
            waitForIdle()
            // The resolver returns after its load was cancelled; loading stops
            // there, so A is never published while the key is B.
            assertEquals(expected = "B", actual = holder.label())
            assertEquals(expected = DOCUMENT_B, actual = document.value)
            assertEquals(expected = listOf(element = GATED_HREF), actual = resolver.calls)
        }

    @Test
    fun `a raised element limit draws the document again`() =
        runComposeUiTest {
            val limit = mutableStateOf(value = 1)
            val issues = mutableListOf<SvgIssue>()
            val holder = StateHolder()
            val resolver = DataUriAssetResolver()
            setContent {
                holder.state =
                    producePreparedSvg(session = rememberTestSession(),
                        document = COPIES,
                        assetResolver = resolver,
                        fontResolver = null,
                        maxCreatedElements = limit.value,
                        onIssue = issues::add,
                    )
            }
            waitForIdle()
            assertEquals(expected = 2, actual = holder.shapes())
            assertTrue(
                actual = issues.isNotEmpty() && issues.all { it.severity == Severity.Error },
                message = "$issues",
            )

            issues.clear()
            limit.value = 2
            waitForIdle()
            assertEquals(expected = 3, actual = holder.shapes())
            assertEquals(expected = emptyList(), actual = issues)
        }

    @Test
    fun `a document and the picture in it share the element limit and report it once`() =
        runComposeUiTest {
            // The picture creates two copies and the document two more.
            val limits = listOf(2, 3, 4)
            val holders = limits.map { StateHolder() }
            val issues = limits.map { mutableListOf<SvgIssue>() }
            setContent {
                limits.forEachIndexed { index, limit ->
                    holders[index].state =
                        producePreparedSvg(session = rememberTestSession(),
                            document = COPIES_WITH_PICTURE,
                            assetResolver = COPIES_RESOLVER,
                            fontResolver = null,
                            maxCreatedElements = limit,
                            onIssue = issues[index]::add,
                        )
                }
            }
            waitForIdle()

            assertEquals(expected = listOf(1, 2, 3), actual = holders.map { it.shapes() })
            assertEquals(expected = listOf(1, 1, 0), actual = issues.map { it.size })
        }

    @Test
    fun `a document over the element limit reports it once although it is projected again with its picture`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val holder = StateHolder()
            val resolver = AssetResolver { DataUriAssetResolver().resolve(href = RED_PNG) }
            setContent {
                holder.state =
                    producePreparedSvg(session = rememberTestSession(),
                        document = COPIES_WITH_PICTURE,
                        assetResolver = resolver,
                        fontResolver = null,
                        maxCreatedElements = 1,
                        onIssue = issues::add,
                    )
            }
            waitForIdle()

            assertEquals(expected = 2, actual = holder.shapes())
            assertEquals(expected = 1, actual = issues.size)
        }
}

/** Receives the prepared state from composition so the test can read it. */
private class StateHolder {
    var state: State<PreparedDocument>? = null

    fun label(): String = label(preparation = prepared())

    fun shapes(): Int = shapes(tree = prepared().prepared.tree)

    private fun prepared(): PreparedDocument = requireNotNull(value = state) { "content not composed" }.value
}

/**
 * Resolves [GATED_HREF] to a red PNG after [gate] opens. When [isCancellable]
 * is false the wait ignores cancellation, like a callback bridge that cannot
 * be interrupted.
 */
private class GatedResolver(
    private val isCancellable: Boolean,
) : AssetResolver {
    val gate: CompletableDeferred<Unit> = CompletableDeferred()
    val calls: MutableList<String> = mutableListOf()
    var returned: Int = 0

    override suspend fun resolve(href: String): ByteArray? {
        calls += href
        if (isCancellable) {
            gate.await()
        } else {
            withContext(context = NonCancellable) { gate.await() }
        }
        returned++
        return DataUriAssetResolver().resolve(href = RED_PNG)
    }
}

private fun label(preparation: PreparedDocument): String =
    when (preparation.prepared.viewBox?.width) {
        A_WIDTH -> "A " + imageState(preparation = preparation)
        B_WIDTH -> "B"
        else -> "unknown viewBox ${preparation.prepared.viewBox}"
    }

private fun imageState(preparation: PreparedDocument): String {
    if (!preparation.isLoaded) {
        return "unloaded"
    }
    return when (images(nodes = preparation.prepared.tree).single().source) {
        is ImageRef.Resolved -> "loaded"
        is ImageRef.Unresolved -> "unresolved"
    }
}

private fun images(nodes: List<Renderable>): List<ImageLike> =
    nodes.filterIsInstance<ImageLike>() + nodes.filterIsInstance<Container>().flatMap { images(nodes = it.children) }

private fun shapes(tree: List<Renderable>): Int =
    tree.filterIsInstance<PathLike>().size + tree.filterIsInstance<Container>().sumOf { shapes(tree = it.children) }

private const val GATED_HREF = "gate://a"

private const val A_WIDTH = 10f

private const val B_WIDTH = 20f

/** Solid-red 8×8 PNG. */
private const val RED_PNG: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

private val DOCUMENT_A: SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH)) {
            image(href = GATED_HREF, width = A_WIDTH, height = A_WIDTH)
        }
    }

private val DOCUMENT_B: SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = B_WIDTH, height = B_WIDTH)) {
            rect(x = 0f, y = 0f, width = B_WIDTH, height = B_WIDTH)
        }
    }

/** A shape and two references to it. */
private const val COPIES_HREF = "copies.svg"

private val COPIES_RESOLVER: AssetResolver =
    AssetResolver {
        """<svg xmlns="http://www.w3.org/2000/svg" width="4" height="4"><rect id="r" width="4" height="4"/><use href="#r"/><use href="#r"/></svg>"""
            .encodeToByteArray()
    }

private val COPIES_WITH_PICTURE: SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH)) {
            rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH, id = "r")
            image(href = COPIES_HREF, width = A_WIDTH, height = A_WIDTH)
            repeat(times = 2) { use(href = "#r") }
        }
    }

private val COPIES: SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH)) {
            rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH, id = "r")
            repeat(times = 2) { use(href = "#r") }
        }
    }
