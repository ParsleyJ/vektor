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
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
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
}

/** The issues that one `Vektor` gives while it shows [versions] one after the other. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.messagesOver(versions: List<SvgDocument>): List<String> {
    val issues = mutableListOf<SvgIssue>()
    var document by mutableStateOf(versions.first())
    setContent { Vektor(document, Modifier.size(100.dp), onIssue = { issues += it }) }
    showAll(versions) { document = it }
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
    VektorParser
        .parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect id="box" width="9" height="9"/>$body</svg>""")
        .doc

private val NO_FONTS = FontResolver { _, _, _ -> null }

private const val LOST = """<rect id="lost" width="9" height="9" fill="url(#none)"/>"""
private const val LOST_WARNING = "unresolved paint reference url(#none); painting nothing"
private const val GONE_WARNING = "unresolved paint reference url(#gone); painting nothing"
