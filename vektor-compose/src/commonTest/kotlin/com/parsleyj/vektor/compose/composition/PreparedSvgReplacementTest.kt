package com.parsleyj.vektor.compose.composition

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.compose.internal.inbound.PreparedDocument
import com.parsleyj.vektor.compose.internal.inbound.producePreparedSvg
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
            val document = mutableStateOf(DOCUMENT_A)
            val holder = StateHolder()
            setContent { holder.state = producePreparedSvg(document.value, resolver, null, DEFAULT_MAX_CREATED_ELEMENTS, {}) }
            waitForIdle()
            assertEquals("A unloaded", holder.label())

            document.value = DOCUMENT_B
            waitForIdle()
            assertEquals("B", holder.label())

            resolver.gate.complete(Unit)
            waitForIdle()
            assertEquals("B", holder.label())
            assertEquals(listOf(GATED_HREF), resolver.calls)
            assertEquals(0, resolver.returned, "the cancelled resolver call never returns")
        }

    @Test
    fun `a cancellable load A to B to A loads A again and shows it once the gate opens`() =
        runComposeUiTest {
            val resolver = GatedResolver(isCancellable = true)
            val document = mutableStateOf(DOCUMENT_A)
            val holder = StateHolder()
            setContent { holder.state = producePreparedSvg(document.value, resolver, null, DEFAULT_MAX_CREATED_ELEMENTS, {}) }
            waitForIdle()

            document.value = DOCUMENT_B
            waitForIdle()
            document.value = DOCUMENT_A
            waitForIdle()
            assertEquals("A unloaded", holder.label())

            resolver.gate.complete(Unit)
            waitUntil { resolver.returned == 1 }
            waitForIdle()
            assertEquals("A loaded", holder.label())
            assertEquals(listOf(GATED_HREF, GATED_HREF), resolver.calls)
        }

    @Test
    fun `a non-cancellable load of A switched to B never shows A under B`() =
        runComposeUiTest {
            val resolver = GatedResolver(isCancellable = false)
            val document = mutableStateOf(DOCUMENT_A)
            val holder = StateHolder()
            setContent { holder.state = producePreparedSvg(document.value, resolver, null, DEFAULT_MAX_CREATED_ELEMENTS, {}) }
            waitForIdle()

            document.value = DOCUMENT_B
            waitForIdle()
            assertEquals("B", holder.label())

            resolver.gate.complete(Unit)
            waitUntil { resolver.returned == 1 }
            waitForIdle()
            // The resolver returns after its load was cancelled; loading stops
            // there, so A is never published while the key is B.
            assertEquals("B", holder.label())
            assertEquals(DOCUMENT_B, document.value)
            assertEquals(listOf(GATED_HREF), resolver.calls)
        }

    @Test
    fun `a raised element limit draws the document again`() =
        runComposeUiTest {
            val limit = mutableStateOf(1)
            val issues = mutableListOf<SvgIssue>()
            val holder = StateHolder()
            val resolver = DataUriAssetResolver()
            setContent { holder.state = producePreparedSvg(COPIES, resolver, null, limit.value, issues::add) }
            waitForIdle()
            assertEquals(2, holder.shapes())
            assertTrue(issues.isNotEmpty() && issues.all { it.severity == Severity.Error }, "$issues")

            issues.clear()
            limit.value = 2
            waitForIdle()
            assertEquals(3, holder.shapes())
            assertEquals(emptyList(), issues)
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
                    holders[index].state = producePreparedSvg(COPIES_WITH_PICTURE, COPIES_RESOLVER, null, limit, issues[index]::add)
                }
            }
            waitForIdle()

            assertEquals(listOf(1, 2, 3), holders.map { it.shapes() })
            assertEquals(listOf(1, 1, 0), issues.map { it.size })
        }

    @Test
    fun `a document over the element limit reports it once although it is projected again with its picture`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val holder = StateHolder()
            val resolver = AssetResolver { DataUriAssetResolver().resolve(RED_PNG) }
            setContent { holder.state = producePreparedSvg(COPIES_WITH_PICTURE, resolver, null, 1, issues::add) }
            waitForIdle()

            assertEquals(2, holder.shapes())
            assertEquals(1, issues.size)
        }
}

/** Receives the prepared state from composition so the test can read it. */
private class StateHolder {
    var state: State<PreparedDocument>? = null

    fun label(): String = label(prepared())

    fun shapes(): Int = shapes(prepared().prepared.tree)

    private fun prepared(): PreparedDocument = requireNotNull(state) { "content not composed" }.value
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
            withContext(NonCancellable) { gate.await() }
        }
        returned++
        return DataUriAssetResolver().resolve(RED_PNG)
    }
}

private fun label(preparation: PreparedDocument): String =
    when (preparation.prepared.viewBox?.width) {
        A_WIDTH -> "A " + imageState(preparation)
        B_WIDTH -> "B"
        else -> "unknown viewBox ${preparation.prepared.viewBox}"
    }

private fun imageState(preparation: PreparedDocument): String {
    if (!preparation.isLoaded) {
        return "unloaded"
    }
    return when (images(preparation.prepared.tree).single().source) {
        is ImageRef.Resolved -> "loaded"
        is ImageRef.Unresolved -> "unresolved"
    }
}

private fun images(nodes: List<Renderable>): List<ImageLike> =
    nodes.filterIsInstance<ImageLike>() + nodes.filterIsInstance<Container>().flatMap { images(it.children) }

private fun shapes(tree: List<Renderable>): Int =
    tree.filterIsInstance<PathLike>().size + tree.filterIsInstance<Container>().sumOf { shapes(it.children) }

private const val GATED_HREF = "gate://a"

private const val A_WIDTH = 10f

private const val B_WIDTH = 20f

/** Solid-red 8×8 PNG. */
private const val RED_PNG: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

private val DOCUMENT_A: SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, A_WIDTH, A_WIDTH)) {
            image(href = GATED_HREF, width = A_WIDTH, height = A_WIDTH)
        }
    }

private val DOCUMENT_B: SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, B_WIDTH, B_WIDTH)) {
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
        svg(viewBox = Rect(0f, 0f, A_WIDTH, A_WIDTH)) {
            rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH, id = "r")
            image(href = COPIES_HREF, width = A_WIDTH, height = A_WIDTH)
            repeat(2) { use(href = "#r") }
        }
    }

private val COPIES: SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, A_WIDTH, A_WIDTH)) {
            rect(x = 0f, y = 0f, width = A_WIDTH, height = A_WIDTH, id = "r")
            repeat(2) { use(href = "#r") }
        }
    }
