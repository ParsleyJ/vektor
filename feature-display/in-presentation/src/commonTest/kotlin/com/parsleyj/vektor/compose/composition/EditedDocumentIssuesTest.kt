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
import com.parsleyj.vektor.compose.FontResolver
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** An animated document gives its issues once, not on every frame; another document gives all of its own. */
@OptIn(ExperimentalTestApi::class)
internal class EditedDocumentIssuesTest {
    @Test
    fun `an edit gives only the issues that the document did not have before`() =
        runComposeUiTest {
            val document = parse(body = LOST)
            val moved =
                listOf(
                    10f,
                    20f,
                    30f,
                ).runningFold(initial = document) { last, x -> last.set(svgId = "box", attr = SvgRect.X, value = x) }
            val broken =
                moved.last().set(
                    svgId = "box",
                    attr = Attributes.Style,
                    value = Style(fill = Paint.Ref(id = "gone", fallback = null)),
                )

            assertEquals(
                expected = listOf(LOST_WARNING, GONE_WARNING),
                actual = messagesOver(versions = moved + broken),
            )
        }

    @Test
    fun `an issue that an edit removed and another brings back is given again`() =
        runComposeUiTest {
            val document = parse(body = LOST)
            val mended = document.set(svgId = "lost", attr = Attributes.Style, value = Style())

            assertEquals(
                expected = listOf(LOST_WARNING, LOST_WARNING),
                actual = messagesOver(versions = listOf(document, mended, document)),
            )
        }

    @Test
    fun `another document gives all its issues`() =
        runComposeUiTest {
            assertEquals(
                expected = listOf(LOST_WARNING, LOST_WARNING),
                actual = messagesOver(versions = listOf(parse(body = LOST), parse(body = LOST))),
            )
        }

    @Test
    fun `a font that is not found is given once while the document is edited`() =
        runComposeUiTest {
            val document = parse(body = """<text y="20" font-family="Nowhere">a</text>""")
            val moved =
                listOf(
                    10f,
                    20f,
                ).runningFold(initial = document) { last, x -> last.set(svgId = "box", attr = SvgRect.X, value = x) }
            val versions = moved + parse(body = """<text y="20" font-family="Nowhere">b</text>""")
            val issues = mutableListOf<SvgIssue>()
            var shown by mutableStateOf(value = versions.first())
            setContent {
                Vektor(document = shown, modifier = Modifier.size(size = 100.dp), fontResolver = NO_FONTS, onIssue = {
                    issues +=
                        it
                })
                rememberSvgPainter(document = shown, fontResolver = NO_FONTS, onIssue = { issues += it })
            }
            showAll(versions = versions) { shown = it }

            // Each of the two gives it for the first document and for the other one.
            assertEquals(expected = 4, actual = issues.count { "Nowhere" in it.message })
        }

    @Test
    fun `a document whose only shape is edited gives its issue once`() =
        runComposeUiTest {
            val document = parseWhole(body = """<rect id="box" width="9" height="9" fill="url(#none)"/>""")

            assertEquals(expected = listOf(element = LOST_WARNING), actual = messagesOver(versions = document.moved()))
        }

    @Test
    fun `a picture that is not found is given once while the document is edited`() =
        runComposeUiTest {
            val messages =
                messagesOver(versions = parse(body = """<image href="gone" width="9" height="9"/>""").moved())

            assertEquals(expected = 2, actual = messages.size, message = messages.toString())
            assertEquals(expected = messages.distinct(), actual = messages)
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
            val messages =
                messagesOver(
                    versions = parse(body = pictures).moved(),
                    assetResolver = resolver,
                ) { slow.complete(value = null) }

            assertEquals(
                expected = 1,
                actual = messages.count { "'gone' did not resolve" in it },
                message = messages.toString(),
            )
            assertEquals(
                expected = 1,
                actual = messages.count { "'slow' did not resolve" in it },
                message = messages.toString(),
            )
        }

    @Test
    fun `another resolver gives what it does not find`() =
        runComposeUiTest {
            val document = parse(body = """<image href="gone" width="9" height="9"/>""")
            val issues = mutableListOf<SvgIssue>()
            var resolver by mutableStateOf(value = AssetResolver { null })
            setContent {
                Vektor(
                    document = document,
                    modifier =
                        Modifier.size(
                            size = 100.dp,
                        ),
                    assetResolver = resolver,
                    onIssue = {
                        issues +=
                            it
                    },
                )
            }
            waitForIdle()
            resolver = AssetResolver { null }
            waitForIdle()

            assertEquals(expected = 2, actual = issues.count { "did not resolve" in it.message })
        }
}

/** This document and three edits of its box. */
private fun SvgDocument.moved(): List<SvgDocument> =
    listOf(
        10f,
        20f,
        30f,
    ).runningFold(initial = this) { last, x -> last.set(svgId = "box", attr = SvgRect.X, value = x) }

/** The issues that one `Vektor` gives while it shows [versions] one after the other, and after [end]. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.messagesOver(
    versions: List<SvgDocument>,
    assetResolver: AssetResolver = AssetResolver { null },
    end: () -> Unit = {},
): List<String> {
    val issues = mutableListOf<SvgIssue>()
    var document by mutableStateOf(value = versions.first())
    setContent {
        Vektor(document = document, modifier = Modifier.size(size = 100.dp), assetResolver = assetResolver, onIssue = {
            issues +=
                it
        })
    }
    showAll(versions = versions) { document = it }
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

private suspend fun parse(body: String): SvgDocument =
    parseWhole(body = """<rect id="box" width="9" height="9"/>$body""")

private suspend fun parseWhole(body: String): SvgDocument =
    TestVektorParser.parse(xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">$body</svg>""").doc

private val NO_FONTS = FontResolver { _, _, _ -> null }

private const val LOST = """<rect id="lost" width="9" height="9" fill="url(#none)"/>"""
private const val LOST_WARNING = "unresolved paint reference url(#none); painting nothing"
private const val GONE_WARNING = "unresolved paint reference url(#gone); painting nothing"
