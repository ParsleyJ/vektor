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
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.style.FontStyle as SvgFontStyle

@OptIn(ExperimentalTestApi::class)
internal class FontResolverCompositionTest {
    @Test
    public fun `Vektor passes family weight and style to the resolver`() =
        runComposeUiTest {
            val rec = RecordingResolver()
            val doc = document("Brand")
            setContent { Vektor(doc, Modifier.size(60.dp), fontResolver = rec) }
            waitForIdle()
            // One lookup diagnoses the declaration; drawing must consult the resolver too.
            assertTrue(rec.calls.count { it == Triple("Brand", FontWeight(700), FontStyle.Italic) } >= 2)
        }

    @Test
    public fun `Vektor reports a miss once`() =
        runComposeUiTest {
            val doc = document("Missing")
            val alternate = mutableStateOf(false)
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(
                    doc,
                    Modifier.size(if (alternate.value) 61.dp else 60.dp),
                    fontResolver = remember { RecordingResolver() },
                    onIssue = issues::add,
                )
            }
            waitForIdle()
            alternate.value = true
            waitForIdle()
            assertTrue("Missing" in issues.fontWarnings().single().message)
        }

    @Test
    public fun `Vektor reports the new document after a swap`() =
        runComposeUiTest {
            val doc = mutableStateOf(document("Missing1"))
            val issues = mutableListOf<SvgIssue>()
            setContent { Vektor(doc.value, Modifier.size(60.dp), fontResolver = remember { RecordingResolver() }, onIssue = issues::add) }
            waitForIdle()
            doc.value = document("Missing2")
            waitForIdle()
            val warnings = issues.fontWarnings()
            assertEquals(2, warnings.size)
            assertTrue("Missing1" in warnings.first().message)
            assertTrue("Missing2" in warnings.last().message)
        }

    @Test
    public fun `no resolver means no font issue`() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val doc = document("Missing")
            setContent { Vektor(doc, Modifier.size(60.dp), onIssue = issues::add) }
            waitForIdle()
            assertTrue(issues.fontWarnings().isEmpty())
        }

    @Test
    public fun `rememberSvgPainter uses the resolver`() =
        runComposeUiTest {
            val rec = RecordingResolver()
            val doc = document("Brand")
            setContent { Image(rememberSvgPainter(doc, fontResolver = rec), null, Modifier.size(60.dp)) }
            waitForIdle()
            assertTrue(rec.calls.size >= 2, "both prepare and draw consult the resolver")
        }

    private fun document(family: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 60f, 60f)) {
                text(x = 2f, y = 25f, style = Style(fontFamily = family, fontWeight = 700, fontStyle = SvgFontStyle.ITALIC)) { +"A" }
            }
        }

    private fun List<SvgIssue>.fontWarnings(): List<SvgIssue> = filter { it.severity == Severity.Warning && "font-family" in it.message }

    private class RecordingResolver : FontResolver {
        internal val calls = mutableListOf<Triple<String, FontWeight, FontStyle>>()

        public override fun resolve(
            family: String,
            weight: FontWeight,
            style: FontStyle,
        ): FontFamily? {
            calls += Triple(family, weight, style)
            return FontFamily.Monospace.takeIf { family == "Brand" }
        }
    }
}
