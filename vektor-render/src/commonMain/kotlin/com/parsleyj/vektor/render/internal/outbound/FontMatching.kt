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

private val whitespace = Regex(pattern = WHITESPACE_RUN_PATTERN)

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
                c == ',' -> finish(end = index)
            }
        }
        finish(end = raw.length)
        return names
    }

    private fun finish(end: Int) {
        val token = raw.substring(startIndex = start, endIndex = end).trim()
        val first = token.firstOrNull()
        val name =
            if (token.length >= 2 && first == token.last() && (first == '"' || first == '\'')) {
                token.removeSurrounding(delimiter = "\"").removeSurrounding(delimiter = "'").trim()
            } else {
                token.replace(regex = whitespace, replacement = " ")
            }
        if (name.isNotEmpty()) {
            names += name
        }
        start = end + 1
    }
}

internal fun parseFontFamilyList(raw: String): List<String> = FamilyList(raw = raw).parse()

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
    val names = raw?.let(block = ::parseFontFamilyList).orEmpty()
    if (resolver == null) {
        return FontMatch(
            family = names.firstNotNullOfOrNull(transform = ::genericFontFamily) ?: FontFamily.Default,
            missed = emptyList(),
            stoppedOnNamed = false,
        )
    }
    val missed = mutableListOf<String>()
    for (name in names) {
        val supplied = resolver.resolve(family = name, weight = weight, style = style)
        val generic = genericFontFamily(name = name)
        if (supplied != null) {
            return FontMatch(family = supplied, missed = missed, stoppedOnNamed = generic == null)
        }
        if (generic != null) {
            return FontMatch(family = generic, missed = missed, stoppedOnNamed = false)
        }
        missed += name
    }
    return FontMatch(family = FontFamily.Default, missed = missed, stoppedOnNamed = false)
}
