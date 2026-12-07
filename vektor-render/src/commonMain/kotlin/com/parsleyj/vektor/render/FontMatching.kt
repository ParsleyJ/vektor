package com.parsleyj.vektor.render

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.forEachNode
import com.parsleyj.vektor.core.style.FontStyle as SvgFontStyle

/** Pattern for a run of whitespace, collapsed to one space in family names. */
private const val WHITESPACE_RUN_PATTERN: String = "\\s+"

/** Characters that quote a family name in a `font-family` list. */
private const val QUOTE_CHARS: String = "\"'"
private const val DOUBLE_QUOTE: String = "\""
private const val SINGLE_QUOTE: String = "'"
private const val SINGLE_SPACE: String = " "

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
        val name =
            if (token.length >= 2 && token.first() == token.last() && token.first() in QUOTE_CHARS) {
                token.removeSurrounding(DOUBLE_QUOTE).removeSurrounding(SINGLE_QUOTE).trim()
            } else {
                token.replace(whitespace, SINGLE_SPACE)
            }
        if (name.isNotEmpty()) {
            names += name
        }
        start = end + 1
    }
}

internal fun parseFontFamilyList(raw: String): List<String> = FamilyList(raw).parse()

internal fun genericFontFamily(name: String): FontFamily? =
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

/** Report named-family misses that end in generic or default fallback, once per declaration, before drawing. */
public fun reportUnresolvedFonts(
    tree: List<Renderable>,
    fontResolver: FontResolver,
    onIssue: (SvgIssue) -> Unit,
) {
    val declarations = LinkedHashSet<Triple<String?, Int, SvgFontStyle>>()
    tree.forEachNode(descendMaskContent = true) { node ->
        when (node) {
            is TextLike -> {
                node.runs.forEach { run ->
                    val style = run.style
                    declarations += Triple(style.fontFamily, style.fontWeight, style.fontStyle)
                }
            }

            is Container, is ImageLike, is PathLike, is SlotMarker -> {
                Unit
            }
        }
    }
    for (declaration in declarations) {
        val raw = declaration.first
        val weight = declaration.second
        val style = declaration.third
        val match = matchFontFamily(raw, FontWeight(weight), style.toComposeFontStyle(), fontResolver)
        if (match.missed.isNotEmpty() && !match.stoppedOnNamed) {
            val tried = match.missed.joinToString { "\"$it\"" }
            onIssue(
                SvgIssue(
                    Severity.Warning,
                    "font-family \"$raw\" (weight $weight, ${style.name.lowercase()}): no named family resolved by " +
                        "the FontResolver (tried $tried); text uses a generic or the platform default face",
                    null,
                ),
            )
        }
    }
}
