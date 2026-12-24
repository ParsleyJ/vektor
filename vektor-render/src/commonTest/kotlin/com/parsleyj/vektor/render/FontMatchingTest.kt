package com.parsleyj.vektor.render

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.fontResolverOf
import com.parsleyj.vektor.render.internal.outbound.FontMatch
import com.parsleyj.vektor.render.internal.outbound.matchFontFamily
import com.parsleyj.vektor.render.internal.outbound.parseFontFamilyList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class FontMatchingTest {
    @Test
    internal fun `split respects quotes and normalizes unquoted names`() {
        assertEquals(listOf("Londrina Solid", "sans-serif"), parseFontFamilyList("'Londrina Solid', sans-serif"))
        assertEquals(listOf("A, B", "C"), parseFontFamilyList("\"A, B\", C"))
        assertEquals(listOf("Foo Bar", "serif"), parseFontFamilyList("  Foo   Bar ,serif"))
        assertEquals(listOf("A", "B"), parseFontFamilyList("A,,B"))
    }

    @Test
    internal fun `without a resolver the walk skips named entries until a generic`() {
        for (case in listOf(
            "Arial, serif" to FontFamily.Serif,
            "Arial, 'Foo Bar', monospace, serif" to FontFamily.Monospace,
            "serif, Arial" to FontFamily.Serif,
            "sans-serif, monospace" to FontFamily.SansSerif,
            "Arial, SANS-SERIF" to FontFamily.SansSerif,
            "Arial, 'cursive'" to FontFamily.Cursive,
            "Arial, fantasy, serif" to FontFamily.Default,
            "Arial, Helvetica" to FontFamily.Default,
            "" to FontFamily.Default,
            null to FontFamily.Default,
            ", serif" to FontFamily.Serif,
            "' serif '" to FontFamily.Serif,
            "\"'serif'\"" to FontFamily.Serif,
        )) {
            val raw = case.first
            val match = match(raw, null)
            assertSame(case.second, match.family, raw)
            assertTrue(match.missed.isEmpty(), raw)
            assertFalse(match.stoppedOnNamed, raw)
        }
    }

    @Test
    internal fun `next named family resolves with run weight and style`() {
        val rec = RecordingResolver("Brand")
        val result = match("PostScript, Brand", rec)
        assertEquals(listOf("PostScript", "Brand").map { Triple(it, FontWeight(700), FontStyle.Italic) }, rec.calls)
        assertSame(FontFamily.Monospace, result.family)
        assertTrue(result.stoppedOnNamed)
        assertEquals(listOf("PostScript"), result.missed)
    }

    @Test
    internal fun `generic stops the walk whether pinned or not`() {
        for (case in listOf("serif" to FontFamily.Monospace, "Brand" to FontFamily.Serif)) {
            val rec = RecordingResolver(case.first)
            val result = match("Missing, serif, Brand", rec)
            assertEquals(listOf("Missing", "serif"), rec.calls.map { it.first })
            assertSame(case.second, result.family)
            assertFalse(result.stoppedOnNamed)
            assertEquals(listOf("Missing"), result.missed)
        }
    }

    @Test
    internal fun `map resolver matches trimmed keys without case sensitivity`() {
        val resolver = fontResolverOf(mapOf(" Brand " to FontFamily.Cursive))
        for (name in listOf("brand", "BRAND")) {
            assertSame(FontFamily.Cursive, match(name, resolver).family)
        }
    }

    @Test
    internal fun `warnings name misses in first seen order and deduplicate by run style`() =
        runTest {
            val rawLists = listOf("Brand", "Brand, serif", "Brand, sans-serif", "serif", "PSName, Known", "Brand")
            val texts = rawLists.joinToString("") { """<text font-family="$it">A</text>""" }
            val issues =
                warnings(
                    texts + """<text font-family="Brand" font-weight="700">B</text>
                <text font-family="Brand" font-style="italic" font-weight="700">I</text>""",
                )
            val faces = listOf("400, normal", "400, normal", "400, normal", "700, normal", "700, italic")
            assertEquals(faces.size, issues.size)
            for (expected in listOf("Brand", "Brand, serif", "Brand, sans-serif", "Brand", "Brand").withIndex()) {
                val i = expected.index
                val raw = expected.value
                val face = faces[i]
                assertEquals(Severity.Warning, issues[i].severity)
                assertNull(issues[i].source)
                assertEquals(
                    "font-family \"$raw\" (weight $face): no named family resolved by " +
                        "the FontResolver (tried \"Brand\"); text uses a generic or the platform default face",
                    issues[i].message,
                )
            }
        }

    @Test
    internal fun `font warnings bound both the declaration and the list of misses`() =
        runTest {
            val payload = "PRIVATE0".repeat(25_000)
            for (family in listOf("x".repeat(60) + payload, "data:image/png,$payload", "Missing,".repeat(25_000))) {
                val message = warnings("""<text font-family="$family">A</text>""").single().message
                assertTrue(message.length <= 320, "font warning has ${message.length} characters")
                assertFalse("PRIVATE" in message)
            }
        }

    @Test
    internal fun `a long font list keeps its first names and one with a data URI only their number`() =
        runTest {
            val names = """"Alpha Sans", "Bravo Sans", "Charlie Sans", "Delta Sans", "Echo Sans""""
            val tried =
                mapOf(
                    names to "tried ${names.take(60)}… (${names.length} characters)",
                    "'data:font/woff;base64'" to "tried 1 name",
                    "'data:font/woff;base64,AAAA', Alpha" to "tried 2 names",
                )
            for (entry in tried) {
                val message = warnings("""<text font-family='${entry.key.replace("'", "&apos;")}'>A</text>""").single().message
                assertTrue(entry.value in message, message)
            }
        }

    @Test
    internal fun `mask content participates in warnings`() =
        runTest {
            val issues =
                warnings(
                    """<defs><mask id="m"><text font-family="Masked">A</text></mask></defs>
            <rect width="50" height="50" mask="url(#m)"/>""",
                )
            assertTrue("Masked" in issues.single().message)
        }

    @Test
    internal fun `pattern tile content participates in warnings`() =
        runTest {
            val tile = """<text font-family="%s">A</text>"""
            val issues =
                warnings(
                    """<pattern id="p" width="1" height="1">${tile.replace("%s", "Tiled")}</pattern>
            <pattern id="s" width="1" height="1">${tile.replace("%s", "Stroked")}</pattern>
            <rect width="50" height="50" fill="url(#p)" stroke="url(#s)"/>""",
                )
            assertEquals(2, issues.size, issues.toString())
            assertTrue("Tiled" in issues[0].message && "Stroked" in issues[1].message, issues.toString())
        }

    private suspend fun warnings(body: String): List<SvgIssue> {
        val doc = VektorParser.parse("""<svg viewBox="0 0 50 50">$body</svg>""").doc
        val resolver = fontResolverOf(mapOf("Known" to FontFamily.Monospace, "sans-serif" to FontFamily.Serif))
        return buildList { reportUnresolvedFonts(VektorRasterizer.prepareSvgUnloaded(doc).tree, resolver, ::add) }
    }

    private fun match(
        raw: String?,
        resolver: FontResolver?,
    ): FontMatch = matchFontFamily(raw, FontWeight(700), FontStyle.Italic, resolver)

    private class RecordingResolver(
        private val known: String,
    ) : FontResolver {
        internal val calls = mutableListOf<Triple<String, FontWeight, FontStyle>>()

        public override fun resolve(
            family: String,
            weight: FontWeight,
            style: FontStyle,
        ): FontFamily? {
            calls += Triple(family, weight, style)
            return if (family == known) {
                FontFamily.Monospace
            } else {
                null
            }
        }
    }
}
