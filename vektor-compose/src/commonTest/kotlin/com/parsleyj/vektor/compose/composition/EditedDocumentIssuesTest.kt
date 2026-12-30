package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** An animated document gives its issues once, not on every frame; another document gives all of its own. */
@OptIn(ExperimentalTestApi::class)
internal class EditedDocumentIssuesTest {
    @Test
    fun `an edit gives only the issues that the document did not have before`() =
        runComposeUiTest {
            val document = parse(LOST)
            val moved = listOf(10f, 20f, 30f).runningFold(document) { last, x -> last.set("box", SvgRect.X, x) }
            val broken = moved.last().set("box", Attributes.Style, Style(fill = Paint.Ref("gone", fallback = null)))

            assertEquals(listOf(LOST_WARNING, GONE_WARNING), messagesOver(moved + broken))
        }

    @Test
    fun `an issue that an edit removed and another brings back is given again`() =
        runComposeUiTest {
            val document = parse(LOST)
            val mended = document.set("lost", Attributes.Style, Style())

            assertEquals(listOf(LOST_WARNING, LOST_WARNING), messagesOver(listOf(document, mended, document)))
        }

    @Test
    fun `another document gives all its issues`() =
        runComposeUiTest {
            assertEquals(listOf(LOST_WARNING, LOST_WARNING), messagesOver(listOf(parse(LOST), parse(LOST))))
        }

    @Test
    fun `a font that is not found is given once while the document is edited`() =
        runComposeUiTest {
            val document = parse("""<text y="20" font-family="Nowhere">a</text>""")
            val moved = listOf(10f, 20f).runningFold(document) { last, x -> last.set("box", SvgRect.X, x) }
            val versions = moved + parse("""<text y="20" font-family="Nowhere">b</text>""")
            val issues = mutableListOf<SvgIssue>()
            var shown by mutableStateOf(versions.first())
            setContent {
                Vektor(shown, Modifier.size(100.dp), fontResolver = NO_FONTS, onIssue = { issues += it })
                rememberSvgPainter(shown, fontResolver = NO_FONTS, onIssue = { issues += it })
            }
            showAll(versions) { shown = it }

            // Each of the two gives it for the first document and for the other one.
            assertEquals(4, issues.count { "Nowhere" in it.message })
        }

    @Test
    fun `a document whose only shape is edited gives its issue once`() =
        runComposeUiTest {
            val document = parseWhole("""<rect id="box" width="9" height="9" fill="url(#none)"/>""")

            assertEquals(listOf(LOST_WARNING), messagesOver(document.moved()))
        }

    @Test
    fun `a picture that is not found is given once while the document is edited`() =
        runComposeUiTest {
            val messages = messagesOver(parse("""<image href="gone" width="9" height="9"/>""").moved())

            assertEquals(2, messages.size, messages.toString())
            assertEquals(messages.distinct(), messages)
        }

    @Test
    fun `edits before the load ends do not repeat what the load gave`() =
        runComposeUiTest {
            val pictures = """<image href="gone" width="9" height="9"/><image href="slow" width="9" height="9"/>"""
            val slow = CompletableDeferred<ByteArray?>()
            val resolver =
                AssetResolver { href ->
                    if (href == "slow") {
                        slow.await()
                    } else {
                        null
                    }
                }
            val messages = messagesOver(parse(pictures).moved(), resolver) { slow.complete(null) }

            assertEquals(1, messages.count { "'gone' did not resolve" in it }, messages.toString())
            assertEquals(1, messages.count { "'slow' did not resolve" in it }, messages.toString())
        }

    @Test
    fun `another resolver gives what it does not find`() =
        runComposeUiTest {
            val document = parse("""<image href="gone" width="9" height="9"/>""")
            val issues = mutableListOf<SvgIssue>()
            var resolver by mutableStateOf(AssetResolver { null })
            setContent { Vektor(document, Modifier.size(100.dp), assetResolver = resolver, onIssue = { issues += it }) }
            waitForIdle()
            resolver = AssetResolver { null }
            waitForIdle()

            assertEquals(2, issues.count { "did not resolve" in it.message })
        }
}

/** This document and three edits of its box. */
private fun SvgDocument.moved(): List<SvgDocument> = listOf(10f, 20f, 30f).runningFold(this) { last, x -> last.set("box", SvgRect.X, x) }

/** The issues that one `Vektor` gives while it shows [versions] one after the other, and after [end]. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.messagesOver(
    versions: List<SvgDocument>,
    assetResolver: AssetResolver = AssetResolver { null },
    end: () -> Unit = {},
): List<String> {
    val issues = mutableListOf<SvgIssue>()
    var document by mutableStateOf(versions.first())
    setContent { Vektor(document, Modifier.size(100.dp), assetResolver = assetResolver, onIssue = { issues += it }) }
    showAll(versions) { document = it }
    end()
    waitForIdle()
    return issues.map { it.message }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.showAll(
    versions: List<SvgDocument>,
    show: (SvgDocument) -> Unit,
) {
    for (version in versions) {
        show(version)
        waitForIdle()
    }
}

private suspend fun parse(body: String): SvgDocument = parseWhole("""<rect id="box" width="9" height="9"/>$body""")

private suspend fun parseWhole(body: String): SvgDocument =
    VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>""").doc

private val NO_FONTS = FontResolver { _, _, _ -> null }

private const val LOST = """<rect id="lost" width="9" height="9" fill="url(#none)"/>"""
private const val LOST_WARNING = "unresolved paint reference url(#none); painting nothing"
private const val GONE_WARNING = "unresolved paint reference url(#gone); painting nothing"
