package com.parsleyj.vektor.render

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.fontResolverOf
import com.parsleyj.vektor.infra.draw.assembly.FontMatch
import com.parsleyj.vektor.render.internal.outbound.asFontLookup
import com.parsleyj.vektor.infra.draw.assembly.matchFontFamily
import com.parsleyj.vektor.infra.draw.assembly.parseFontFamilyList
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
        assertEquals(
            expected = listOf("Londrina Solid", "sans-serif"),
            actual = parseFontFamilyList(raw = "'Londrina Solid', sans-serif"),
        )
        assertEquals(expected = listOf("A, B", "C"), actual = parseFontFamilyList(raw = "\"A, B\", C"))
        assertEquals(expected = listOf("Foo Bar", "serif"), actual = parseFontFamilyList(raw = "  Foo   Bar ,serif"))
        assertEquals(expected = listOf("A", "B"), actual = parseFontFamilyList(raw = "A,,B"))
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
            val match = match(raw = raw, resolver = null)
            assertSame(expected = case.second, actual = match.family, message = raw)
            assertTrue(actual = match.missed.isEmpty(), message = raw)
            assertFalse(actual = match.stoppedOnNamed, message = raw)
        }
    }

    @Test
    internal fun `next named family resolves with run weight and style`() {
        val rec = RecordingResolver(known = "Brand")
        val result = match(raw = "PostScript, Brand", resolver = rec)
        assertEquals(
            expected =
                listOf("PostScript", "Brand").map {
                    Triple(first = it, second = FontWeight(weight = 700), third = FontStyle.Italic)
                },
            actual = rec.calls,
        )
        assertSame(expected = FontFamily.Monospace, actual = result.family)
        assertTrue(actual = result.stoppedOnNamed)
        assertEquals(expected = listOf(element = "PostScript"), actual = result.missed)
    }

    @Test
    internal fun `generic stops the walk whether pinned or not`() {
        for (case in listOf("serif" to FontFamily.Monospace, "Brand" to FontFamily.Serif)) {
            val rec = RecordingResolver(known = case.first)
            val result = match(raw = "Missing, serif, Brand", resolver = rec)
            assertEquals(expected = listOf("Missing", "serif"), actual = rec.calls.map { it.first })
            assertSame(expected = case.second, actual = result.family)
            assertFalse(actual = result.stoppedOnNamed)
            assertEquals(expected = listOf(element = "Missing"), actual = result.missed)
        }
    }

    @Test
    internal fun `map resolver matches trimmed keys without case sensitivity`() {
        val resolver = fontResolverOf(families = mapOf(pair = " Brand " to FontFamily.Cursive))
        for (name in listOf("brand", "BRAND")) {
            assertSame(expected = FontFamily.Cursive, actual = match(raw = name, resolver = resolver).family)
        }
    }

    @Test
    internal fun `warnings name misses in first seen order and deduplicate by run style`() =
        runTest {
            val rawLists = listOf("Brand", "Brand, serif", "Brand, sans-serif", "serif", "PSName, Known", "Brand")
            val texts = rawLists.joinToString(separator = "") { """<text font-family="$it">A</text>""" }
            val issues =
                warnings(
                    body =
                        texts + """<text font-family="Brand" font-weight="700">B</text>
                <text font-family="Brand" font-style="italic" font-weight="700">I</text>""",
                )
            val faces = listOf("400, normal", "400, normal", "400, normal", "700, normal", "700, italic")
            assertEquals(expected = faces.size, actual = issues.size)
            for (expected in listOf("Brand", "Brand, serif", "Brand, sans-serif", "Brand", "Brand").withIndex()) {
                val i = expected.index
                val raw = expected.value
                val face = faces[i]
                assertEquals(expected = Severity.Warning, actual = issues[i].severity)
                assertNull(actual = issues[i].source)
                assertEquals(
                    expected =
                        "font-family \"$raw\" (weight $face): no named family resolved by " +
                            "the FontResolver (tried \"Brand\"); text uses a generic or the platform default face",
                    actual = issues[i].message,
                )
            }
        }

    @Test
    internal fun `font warnings bound both the declaration and the list of misses`() =
        runTest {
            val payload = "PRIVATE0".repeat(n = 25_000)
            for (family in listOf(
                "x".repeat(n = 60) + payload,
                "data:image/png,$payload",
                "Missing,".repeat(n = 25_000),
            )) {
                val message = warnings(body = """<text font-family="$family">A</text>""").single().message
                assertTrue(actual = message.length <= 320, message = "font warning has ${message.length} characters")
                assertFalse(actual = "PRIVATE" in message)
            }
        }

    @Test
    internal fun `a long font list keeps its first names and one with a data URI only their number`() =
        runTest {
            val names = """"Alpha Sans", "Bravo Sans", "Charlie Sans", "Delta Sans", "Echo Sans""""
            val tried =
                mapOf(
                    names to "tried ${names.take(n = 60)}… (${names.length} characters)",
                    "'data:font/woff;base64'" to "tried 1 name",
                    "'data:font/woff;base64,AAAA', Alpha" to "tried 2 names",
                )
            for (entry in tried) {
                val message =
                    warnings(
                        body = """<text font-family='${entry.key.replace(
                            oldValue = "'",
                            newValue = "&apos;",
                        )}'>A</text>""",
                    ).single().message
                assertTrue(actual = entry.value in message, message = message)
            }
        }

    @Test
    internal fun `mask content participates in warnings`() =
        runTest {
            val issues =
                warnings(
                    body = """<defs><mask id="m"><text font-family="Masked">A</text></mask></defs>
            <rect width="50" height="50" mask="url(#m)"/>""",
                )
            assertTrue(actual = "Masked" in issues.single().message)
        }

    @Test
    internal fun `pattern tile content participates in warnings`() =
        runTest {
            val tile = """<text font-family="%s">A</text>"""
            val issues =
                warnings(
                    body = """<pattern id="p" width="1" height="1">${tile.replace(
                        oldValue = "%s",
                        newValue = "Tiled",
                    )}</pattern>
            <pattern id="s" width="1" height="1">${tile.replace(oldValue = "%s", newValue = "Stroked")}</pattern>
            <rect width="50" height="50" fill="url(#p)" stroke="url(#s)"/>""",
                )
            assertEquals(expected = 2, actual = issues.size, message = issues.toString())
            assertTrue(
                actual = "Tiled" in issues[0].message && "Stroked" in issues[1].message,
                message = issues.toString(),
            )
        }

    private suspend fun warnings(body: String): List<SvgIssue> {
        val doc = VektorParser.parse(xml = """<svg viewBox="0 0 50 50">$body</svg>""").doc
        val resolver =
            fontResolverOf(families = mapOf("Known" to FontFamily.Monospace, "sans-serif" to FontFamily.Serif))
        return buildList {
            reportUnresolvedFonts(
                tree = VektorRasterizer.prepareSvgUnloaded(document = doc).tree,
                fontResolver = resolver,
                onIssue = ::add,
            )
        }
    }

    private fun match(
        raw: String?,
        resolver: FontResolver?,
    ): FontMatch =
        matchFontFamily(raw = raw, weight = FontWeight(weight = 700), style = FontStyle.Italic, resolver = resolver?.asFontLookup())

    private class RecordingResolver(
        private val known: String,
    ) : FontResolver {
        internal val calls = mutableListOf<Triple<String, FontWeight, FontStyle>>()

        public override fun resolve(
            family: String,
            weight: FontWeight,
            style: FontStyle,
        ): FontFamily? {
            calls += Triple(first = family, second = weight, third = style)
            return if (family == known) {
                FontFamily.Monospace
            } else {
                null
            }
        }
    }
}
