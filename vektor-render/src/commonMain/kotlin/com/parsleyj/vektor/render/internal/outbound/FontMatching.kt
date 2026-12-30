package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver

/** Pattern for a run of whitespace, collapsed to one space in family names. */
private const val WHITESPACE_RUN_PATTERN: String = "\\s+"

/** Generic family keywords and their platform fallbacks. */
private const val GENERIC_SERIF: String = "serif"
private const val GENERIC_SANS_SERIF: String = "sans-serif"
private const val GENERIC_MONOSPACE: String = "monospace"
private const val GENERIC_CURSIVE: String = "cursive"
private const val GENERIC_FANTASY: String = "fantasy"
private const val GENERIC_SYSTEM_UI: String = "system-ui"

private val whitespace = Regex(WHITESPACE_RUN_PATTERN)

private class FamilyList(
    private val raw: String,
) {
    private var quote: Char? = null
    private var start = 0
    private val names = mutableListOf<String>()

    internal fun parse(): List<String> {
        raw.forEachIndexed { index, c ->
            when {
                c == quote -> quote = null
                quote != null -> Unit
                c == '\'' || c == '"' -> quote = c
                c == ',' -> finish(index)
            }
        }
        finish(raw.length)
        return names
    }

    private fun finish(end: Int) {
        val token = raw.substring(start, end).trim()
        val first = token.firstOrNull()
        val name =
            if (token.length >= 2 && first == token.last() && (first == '"' || first == '\'')) {
                token.removeSurrounding("\"").removeSurrounding("'").trim()
            } else {
                token.replace(whitespace, " ")
            }
        if (name.isNotEmpty()) {
            names += name
        }
        start = end + 1
    }
}

internal fun parseFontFamilyList(raw: String): List<String> = FamilyList(raw).parse()

private fun genericFontFamily(name: String): FontFamily? =
    when (name.trim().lowercase()) {
        GENERIC_SERIF -> FontFamily.Serif
        GENERIC_SANS_SERIF -> FontFamily.SansSerif
        GENERIC_MONOSPACE -> FontFamily.Monospace
        GENERIC_CURSIVE -> FontFamily.Cursive
        GENERIC_FANTASY, GENERIC_SYSTEM_UI -> FontFamily.Default
        else -> null
    }

internal class FontMatch(
    internal val family: FontFamily,
    internal val missed: List<String>,
    internal val stoppedOnNamed: Boolean,
)

internal fun matchFontFamily(
    raw: String?,
    weight: FontWeight,
    style: FontStyle,
    resolver: FontResolver?,
): FontMatch {
    val names = raw?.let(::parseFontFamilyList).orEmpty()
    if (resolver == null) {
        return FontMatch(names.firstNotNullOfOrNull(::genericFontFamily) ?: FontFamily.Default, emptyList(), stoppedOnNamed = false)
    }
    val missed = mutableListOf<String>()
    for (name in names) {
        val supplied = resolver.resolve(name, weight, style)
        val generic = genericFontFamily(name)
        if (supplied != null) {
            return FontMatch(supplied, missed, generic == null)
        }
        if (generic != null) {
            return FontMatch(generic, missed, stoppedOnNamed = false)
        }
        missed += name
    }
    return FontMatch(FontFamily.Default, missed, stoppedOnNamed = false)
}
